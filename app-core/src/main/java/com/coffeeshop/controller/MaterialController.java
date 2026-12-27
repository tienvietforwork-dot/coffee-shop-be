package com.coffeeshop.controller;

import com.coffeeshop.dto.request.ConsumingBatchRequest;
import com.coffeeshop.dto.request.MaterialPackageRequest;
import com.coffeeshop.dto.request.MaterialRequest;
import com.coffeeshop.dto.response.MaterialBatchResponse;
import com.coffeeshop.dto.response.MaterialResponse;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.MaterialBatchService;
import com.coffeeshop.service.MaterialService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/materials")
@RequiredArgsConstructor
public class MaterialController {

    private final MaterialService materialService;
    private final MaterialBatchService batchService;

    /** kèm quy cách, các lô còn hàng và số lô sắp hết hạn / quá hạn */
    @GetMapping
    @PreAuthorize(Perm.CAN_READ_MATERIALS)
    public List<MaterialResponse> materials() {
        return materialService.findAll();
    }

    @PostMapping
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public MaterialResponse create(@Valid @RequestBody MaterialRequest request) {
        return materialService.create(request);
    }

    @PutMapping("/{id}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    public MaterialResponse update(@PathVariable Long id, @Valid @RequestBody MaterialRequest request) {
        return materialService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        materialService.delete(id);
    }

    /** thêm quy cách đóng gói */
    @PostMapping("/{id}/packages")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public MaterialResponse.Package addPackage(@PathVariable Long id, @Valid @RequestBody MaterialPackageRequest request) {
        return materialService.addPackage(id, request);
    }

    @PutMapping("/packages/{packageId}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    public MaterialResponse.Package updatePackage(@PathVariable Long packageId, @Valid @RequestBody MaterialPackageRequest request) {
        return materialService.updatePackage(packageId, request);
    }

    @DeleteMapping("/packages/{packageId}")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePackage(@PathVariable Long packageId) {
        materialService.deletePackage(packageId);
    }

    /** chọn lô dùng để tiêu hao */
    @PutMapping("/{id}/consuming-batch")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    public MaterialBatchResponse setConsumingBatch(@PathVariable Long id, @Valid @RequestBody ConsumingBatchRequest request) {
        return batchService.setConsuming(id, request.batchId());
    }
}
