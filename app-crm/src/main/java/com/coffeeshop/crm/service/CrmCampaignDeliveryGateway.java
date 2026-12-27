package com.coffeeshop.crm.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Optional SMTP/eSMS transport. Manual mode never contacts a provider. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrmCampaignDeliveryGateway {
    private final Props props;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final RestClient http = RestClient.create();

    @Data
    @Component
    @ConfigurationProperties(prefix = "app.crm.delivery")
    public static class Props {
        private String emailMode = "manual";
        private String esmsMode = "manual";
        private String from = "no-reply@coffeeholic.vn";
        private String fromName = "Coffeeholic";
        private String esmsUrl = "https://rest.esms.vn/MainService.svc/json/MultiChannelMessage/";
        private String apiKey = "";
        private String secretKey = "";
        private String brandname = "COFFEEHOLIC";
        private String oaId = "";
        private String callbackUrl = "";
        private String callbackToken = "";
    }

    public String mode() { return "email=" + normalized(props.getEmailMode()) + ", sms/zalo=" + normalized(props.getEsmsMode()); }
    public boolean supports(String channel) {
        if ("EMAIL".equals(channel)) return "smtp".equalsIgnoreCase(props.getEmailMode()) && mailSender.getIfAvailable()!=null;
        boolean esmsReady=("sandbox".equalsIgnoreCase(props.getEsmsMode()) || "production".equalsIgnoreCase(props.getEsmsMode()))
                && props.getApiKey()!=null&&!props.getApiKey().isBlank()&&props.getSecretKey()!=null&&!props.getSecretKey().isBlank();
        if ("SMS".equals(channel)) return esmsReady;
        return "ZALO".equals(channel)&&esmsReady&&props.getOaId()!=null&&!props.getOaId().isBlank();
    }
    public List<String> automaticChannels() {
        List<String> channels = new ArrayList<>();
        if (supports("EMAIL")) channels.add("EMAIL");
        if (supports("SMS")) channels.add("SMS");
        if (supports("ZALO")) channels.add("ZALO");
        return channels;
    }
    public boolean validCallbackToken(String token) {
        return token != null && !token.isBlank() && props.getCallbackToken() != null && !props.getCallbackToken().isBlank() && props.getCallbackToken().equals(token);
    }

    public Result send(String channel,String recipient,String subject,String content,String customerName,String offer,
            String zaloTemplateId,String zaloParamOrder,String requestId) {
        if ("EMAIL".equals(channel)) return sendEmail(recipient,subject,content,requestId);
        if ("SMS".equals(channel)) return callEsms(recipient,content,null,List.of(),requestId,"sms");
        if ("ZALO".equals(channel)) return sendZalo(recipient,content,customerName,offer,zaloTemplateId,zaloParamOrder,requestId);
        return new Result(false,null,"Kênh thông báo trong tài khoản chưa có cổng gửi chiến dịch CRM");
    }

    private Result sendEmail(String to,String subject,String content,String requestId) {
        JavaMailSender sender=mailSender.getIfAvailable();
        if(sender==null) return new Result(false,null,"Chưa cấu hình SMTP (spring.mail.*)");
        try {
            var mail=sender.createMimeMessage();
            MimeMessageHelper helper=new MimeMessageHelper(mail,false,"UTF-8");
            helper.setFrom(props.getFrom(),props.getFromName()); helper.setTo(to);
            helper.setSubject(subject==null||subject.isBlank()?"Thông tin từ Coffeeholic":subject);
            helper.setText(content,false); sender.send(mail);
            return new Result(true,mail.getMessageID()==null?requestId:mail.getMessageID(),null);
        } catch(Exception e) { log.warn("CRM email delivery failed: {}",e.getMessage()); return new Result(false,null,safeError(e)); }
    }

    private Result sendZalo(String phone,String content,String customerName,String offer,String templateId,String paramOrder,String requestId) {
        if(templateId==null||templateId.isBlank()) return new Result(false,null,"Chiến dịch Zalo cần mã mẫu ZNS đã được nhà cung cấp duyệt");
        if(props.getOaId()==null||props.getOaId().isBlank()) return new Result(false,null,"Chưa cấu hình ZALO_OA_ID");
        Map<String,String> values=Map.of("fullName",customerName==null?"":customerName,"brandName","Coffeeholic","offer",offer==null?"":offer);
        if(paramOrder==null||paramOrder.isBlank()) return new Result(false,null,"Nhập thứ tự biến Zalo, ví dụ fullName,offer");
        List<String> params=new ArrayList<>();
        for(String part:paramOrder.split(",")) {
            String key=part.trim(); if(!values.containsKey(key)) return new Result(false,null,"Biến Zalo không hỗ trợ: "+key);
            params.add(values.get(key));
        }
        return callEsms(phone,content,templateId,params,requestId,"zalo");
    }

    private Result callEsms(String phone,String content,String templateId,List<String> params,String requestId,String channel) {
        if(props.getApiKey()==null||props.getApiKey().isBlank()||props.getSecretKey()==null||props.getSecretKey().isBlank()) return new Result(false,null,"Chưa cấu hình ESMS_API_KEY và ESMS_SECRET_KEY");
        Map<String,Object> item=new LinkedHashMap<>();
        item.put("RequestId",requestId);
        item.put("Sandbox","sandbox".equalsIgnoreCase(props.getEsmsMode())?"1":"0");
        if(props.getCallbackUrl()!=null&&!props.getCallbackUrl().isBlank()&&validCallbackToken(props.getCallbackToken()))
            item.put("CallbackUrl",props.getCallbackUrl()+(props.getCallbackUrl().contains("?")?"&":"?")+"token="+props.getCallbackToken());
        if("zalo".equals(channel)) {
            item.put("TempID",templateId); item.put("Params",params); item.put("OAID",props.getOaId());
            item.put("campaignid","CRM campaign"); item.put("SendingMode","1");
        } else {
            item.put("Content",content); item.put("IsUnicode","1"); item.put("SmsType","2"); item.put("Brandname",props.getBrandname());
        }
        Map<String,Object> body=new LinkedHashMap<>(); body.put("ApiKey",props.getApiKey()); body.put("SecretKey",props.getSecretKey());
        body.put("Phone",phone); body.put("Channels",List.of(channel)); body.put("Data",List.of(item)); body.put("Content",content);
        try {
            JsonNode response=http.post().uri(props.getEsmsUrl()).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(JsonNode.class);
            if(response!=null&&"100".equals(response.path("CodeResult").asText())) return new Result(true,response.path("SMSID").asText(requestId),null);
            String code=response==null?"không có phản hồi":response.path("CodeResult").asText("không rõ mã lỗi");
            String reason=response==null?"":response.path("ErrorMessage").asText("");
            return new Result(false,null,"eSMS "+code+(reason.isBlank()?"":": "+reason));
        } catch(Exception e) { log.warn("CRM eSMS delivery failed: {}",e.getMessage()); return new Result(false,null,safeError(e)); }
    }
    private String normalized(String value) { return value==null||value.isBlank()?"manual":value.toLowerCase(); }
    private String safeError(Exception e) { String text=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage(); return text.length()>900?text.substring(0,900):text; }
    public record Result(boolean accepted,String providerRef,String error) { }
}
