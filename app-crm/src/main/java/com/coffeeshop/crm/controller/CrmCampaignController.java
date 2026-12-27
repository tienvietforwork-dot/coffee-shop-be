package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.CrmCampaignDeliveryRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignEventRequest;
import com.coffeeshop.crm.dto.request.CrmCampaignRequest;
import com.coffeeshop.crm.service.CrmCampaignService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/campaigns")
@RequiredArgsConstructor
public class CrmCampaignController {
    private final CrmCampaignService service;
    @GetMapping("/delivery-mode") public Map<String,Object> deliveryMode(){return service.deliveryMode();}
    @GetMapping public List<Map<String,Object>> list(){return service.list();}
    @PostMapping public ResponseEntity<Map<String,Object>> create(@Valid @RequestBody CrmCampaignRequest request, org.springframework.security.core.Authentication auth){
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request,auth.getName()));
    }
    @PutMapping("/{id}") public Map<String,Object> update(@PathVariable long id,@Valid @RequestBody CrmCampaignRequest request){return service.update(id,request);}
    @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable long id){service.delete(id);return ResponseEntity.noContent().build();}
    @GetMapping("/{id}") public Map<String,Object> get(@PathVariable long id){return service.get(id);}
    @PostMapping("/{id}/launch") public Map<String,Object> launch(@PathVariable long id){return service.launch(id);}
    @PostMapping("/{id}/pause") public Map<String,Object> pause(@PathVariable long id){return service.pause(id,true);}
    @PostMapping("/{id}/resume") public Map<String,Object> resume(@PathVariable long id){return service.pause(id,false);}
    @PostMapping("/journeys/{id}/run") public Map<String,Object> runJourney(@PathVariable long id){
        if(!"JOURNEY".equals(service.get(id).get("campaign_type"))) throw new IllegalArgumentException("Mục này không phải hành trình tự động");
        return service.launch(id);
    }
    @GetMapping("/{id}/deliveries") public List<Map<String,Object>> deliveries(@PathVariable long id){return service.deliveries(id);}
    @PatchMapping("/deliveries/{deliveryId}") public Map<String,Object> updateDelivery(@PathVariable long deliveryId,@Valid @RequestBody CrmCampaignDeliveryRequest request){return service.updateDelivery(deliveryId,request);}
    @PostMapping("/deliveries/{deliveryId}/retry") public Map<String,Object> retry(@PathVariable long deliveryId){return service.retry(deliveryId);}
    @PostMapping("/deliveries/{deliveryId}/events") public Map<String,Object> event(@PathVariable long deliveryId,@Valid @RequestBody CrmCampaignEventRequest request){return service.event(deliveryId,request);}
    @GetMapping("/{id}/report") public Map<String,Object> report(@PathVariable long id){return service.report(id);}
}
