package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.CustomerDataRightsRequest;
import com.coffeeshop.crm.dto.request.CustomerDataRightsReviewRequest;
import com.coffeeshop.crm.dto.request.CustomerDataRightsMessageRequest;
import com.coffeeshop.crm.service.CustomerDataRightsService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CustomerDataRightsController {
    private final CustomerDataRightsService service;
    @GetMapping("/api/v1/customer-portal/data-rights-requests")
    public List<Map<String,Object>> mine(Authentication auth) { return service.mine(auth.getName()); }
    @PostMapping("/api/v1/customer-portal/data-rights-requests")
    public ResponseEntity<Map<String,Object>> submit(Authentication auth,@Valid @RequestBody CustomerDataRightsRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.submit(auth.getName(),request));
    }
    @GetMapping("/api/v1/customer-portal/data-rights-requests/{id}/messages")
    public List<Map<String,Object>> messagesMine(@PathVariable long id,Authentication auth) { return service.messagesMine(id,auth.getName()); }
    @PostMapping("/api/v1/customer-portal/data-rights-requests/{id}/messages/read")
    public ResponseEntity<Void> markMessagesReadByCustomer(@PathVariable long id,Authentication auth) {
        service.markMessagesReadByCustomer(id,auth.getName());
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/api/v1/customer-portal/data-rights-requests/{id}/messages")
    public List<Map<String,Object>> reply(@PathVariable long id,@Valid @RequestBody CustomerDataRightsMessageRequest request,Authentication auth) {
        return service.reply(id,auth.getName(),request.message());
    }
    @GetMapping("/api/v1/privacy/data-rights-requests")
    public List<Map<String,Object>> list(@RequestParam(required=false) String status) { return service.list(status); }
    @PutMapping("/api/v1/privacy/data-rights-requests/{id}")
    public Map<String,Object> review(@PathVariable long id,@Valid @RequestBody CustomerDataRightsReviewRequest request,Authentication auth) {
        return service.review(id,request,auth.getName());
    }
    @GetMapping("/api/v1/privacy/data-rights-requests/{id}/messages")
    public List<Map<String,Object>> messagesForStaff(@PathVariable long id) { return service.messagesForStaff(id); }
    @PostMapping("/api/v1/privacy/data-rights-requests/{id}/messages/read")
    public ResponseEntity<Void> markMessagesReadByStaff(@PathVariable long id,Authentication auth) {
        service.markMessagesReadByStaff(id,auth.getName());
        return ResponseEntity.noContent().build();
    }
    @PostMapping("/api/v1/privacy/data-rights-requests/{id}/messages")
    public List<Map<String,Object>> replyAsStaff(@PathVariable long id,@Valid @RequestBody CustomerDataRightsMessageRequest request,Authentication auth) {
        return service.replyAsStaff(id,auth.getName(),request.message(),request.needsCustomerReply());
    }
    @PostMapping("/api/v1/privacy/data-rights-requests/{id}/anonymize")
    public Map<String,Object> anonymize(@PathVariable long id,Authentication auth) {
        return service.anonymizeDeleteRequest(id,auth.getName());
    }
}
