package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.service.CrmCampaignDeliveryGateway;
import com.coffeeshop.crm.service.CrmCampaignService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** eSMS reports delivery results by HTTP GET query parameters. */
@RestController
@RequiredArgsConstructor
public class CrmCampaignProviderCallbackController {
    private final CrmCampaignService service;
    private final CrmCampaignDeliveryGateway gateway;

    @GetMapping("/api/public/campaigns/esms/callback")
    public ResponseEntity<String> callback(
            @RequestParam(required = false) String token,
            @RequestParam(name = "RequestId", required = false) String requestId,
            @RequestParam(name = "SMSID", required = false) String smsId,
            @RequestParam(name = "SendStatus", required = false) Integer sendStatus,
            @RequestParam(name = "SendFailed", required = false, defaultValue = "0") Integer sendFailed,
            @RequestParam(required = false, name = "error_info") String errorInfo) {
        if (!gateway.validCallbackToken(token)) return ResponseEntity.status(403).body("forbidden");
        service.providerCallback(requestId, smsId, sendStatus, sendFailed, errorInfo);
        return ResponseEntity.ok("ok");
    }
}
