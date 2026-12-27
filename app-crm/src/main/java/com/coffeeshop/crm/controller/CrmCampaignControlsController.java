package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.CampaignSendSettingsRequest;
import com.coffeeshop.crm.dto.request.CampaignSuppressionRequest;
import com.coffeeshop.crm.dto.request.CrmMessagePreviewRequest;
import com.coffeeshop.crm.dto.request.CrmMessageTemplateRequest;
import com.coffeeshop.crm.service.CrmCampaignControlsService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/campaigns")
@RequiredArgsConstructor
public class CrmCampaignControlsController {
    private final CrmCampaignControlsService service;

    @GetMapping("/send-settings")
    public Map<String,Object> sendSettings(){return service.sendSettings();}

    @PutMapping("/send-settings")
    public Map<String,Object> saveSendSettings(@Valid @RequestBody CampaignSendSettingsRequest request,Authentication auth){
        return service.saveSendSettings(request,auth.getName());
    }

    @GetMapping("/suppressions")
    public List<Map<String,Object>> suppressions(){return service.suppressions();}

    @PostMapping("/suppressions")
    public ResponseEntity<Map<String,Object>> addSuppression(@Valid @RequestBody CampaignSuppressionRequest request,Authentication auth){
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addSuppression(request,auth.getName()));
    }

    @DeleteMapping("/suppressions/{id}")
    public ResponseEntity<Void> removeSuppression(@PathVariable long id,Authentication auth){
        service.removeSuppression(id,auth.getName());return ResponseEntity.noContent().build();
    }

    @GetMapping("/templates")
    public List<Map<String,Object>> templates(){return service.templates();}

    @PostMapping("/templates")
    public ResponseEntity<Map<String,Object>> createTemplate(@Valid @RequestBody CrmMessageTemplateRequest request,Authentication auth){
        return ResponseEntity.status(HttpStatus.CREATED).body(service.createTemplate(request,auth.getName()));
    }

    @PutMapping("/templates/{id}")
    public Map<String,Object> updateTemplate(@PathVariable long id,@Valid @RequestBody CrmMessageTemplateRequest request,Authentication auth){
        return service.updateTemplate(id,request,auth.getName());
    }

    @DeleteMapping("/templates/{id}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable long id){service.deleteTemplate(id);return ResponseEntity.noContent().build();}

    @PostMapping("/templates/preview")
    public Map<String,String> preview(@Valid @RequestBody CrmMessagePreviewRequest request){return service.preview(request);}
}
