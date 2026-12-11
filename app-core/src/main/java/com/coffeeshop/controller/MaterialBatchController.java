package com.coffeeshop.controller;

import com.coffeeshop.dto.request.BatchDisposeRequest;
import com.coffeeshop.dto.request.MaterialReceiptRequest;
import com.coffeeshop.dto.response.MaterialBatchMovementResponse;
import com.coffeeshop.dto.response.MaterialBatchResponse;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.MaterialBatchService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Nhập kho theo lô, xuất hủy, lịch sử lô, cảnh báo hạn sử dụng. */
@RestController
@RequiredArgsConstructor
public class MaterialBatchController {

    private final MaterialBatchService batchService;

    /** nhập kho: mỗi dòng thành 1 lô */
    @PostMapping("/api/material-receipts")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    @ResponseStatus(HttpStatus.CREATED)
    public List<MaterialBatchResponse> receive(@Valid @RequestBody MaterialReceiptRequest request) {
        return batchService.receive(request);
    }

    /** lô còn hàng đã quá hạn / sắp hết hạn theo số ngày cảnh báo của từng nguyên liệu */
    @GetMapping("/api/material-batches/expiring")
    @PreAuthorize(Perm.CAN_READ_MATERIALS)
    public List<MaterialBatchResponse> expiring() {
        return batchService.expiring();
    }

    @GetMapping("/api/material-batches/{id}/movements")
    @PreAuthorize(Perm.CAN_READ_MATERIALS)
    public List<MaterialBatchMovementResponse> movements(@PathVariable Long id) {
        return batchService.movements(id);
    }

    @PostMapping("/api/material-batches/{id}/dispose")
    @PreAuthorize(Perm.CAN_MATERIALS_EDIT)
    public MaterialBatchResponse dispose(@PathVariable Long id, @Valid @RequestBody BatchDisposeRequest request) {
        return batchService.dispose(id, request);
    }
}
