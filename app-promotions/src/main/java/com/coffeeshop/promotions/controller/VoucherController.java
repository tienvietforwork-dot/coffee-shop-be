package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.VoucherDetailRequest;
import com.coffeeshop.promotions.dto.request.VoucherIssueRequest;
import com.coffeeshop.promotions.dto.request.VoucherRequest;
import com.coffeeshop.promotions.dto.request.VoucherTemplateRequest;
import com.coffeeshop.promotions.dto.response.*;
import com.coffeeshop.promotions.entity.CustomerGroup;
import com.coffeeshop.promotions.entity.VoucherTemplates;
import com.coffeeshop.promotions.entity.enums.CoffeeScopeType;
import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherScope;
import com.coffeeshop.promotions.export.ExcelSheet;
import com.coffeeshop.promotions.service.VoucherService;
import com.coffeeshop.promotions.service.VoucherTemplateService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/vouchers")
@RequiredArgsConstructor
public class VoucherController {

    private final VoucherService voucherService;
    private final VoucherTemplateService voucherTemplateService;

    @GetMapping
    public ResponseEntity<List<VoucherResponse>> getAll(){
        return ResponseEntity.ok(voucherService.getAll());
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) VoucherScope voucherScope,
            @RequestParam(required = false) PromotionType discountType,
            @RequestParam(required = false) CustomerGroupStatus customerGroupStatus,
            @RequestParam(required = false) Long customerGroupId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {

        ExcelSheet excel = new ExcelSheet("Voucher")
                .title("DANH SÁCH VOUCHER")
                .header(
                        "ID",
                        "Mã voucher",
                        "Tên voucher",
                        "Loại giảm",
                        "Giá trị giảm",
                        "Đơn tối thiểu",
                        "Đơn tối đa",
                        "Đã phát",
                        "Tối đa",
                        "Số ngày hiệu lực",
                        "Nhóm khách hàng",
                        "Phạm vi voucher",
                        "Bắt đầu",
                        "Kết thúc",
                        "Trạng thái",
                        "Tự phát",
                        "Khoảng cách tự phát (giờ)"
                )
                .mergeTitle();

        excel.rows(voucherService.exportRows(
                voucherScope,
                discountType,
                customerGroupStatus,
                customerGroupId,
                startDate,
                endDate
        ));
        return excel.download("danh-sach-voucher" );
    }



    @PostMapping
    public ResponseEntity<VoucherResponse> create(@Valid @RequestBody VoucherRequest request){
        VoucherResponse response = voucherService.create(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/{id}/issue")
    public ResponseEntity<List<VoucherDetailResponse>> issue(
            @PathVariable Long id,
            @Valid @RequestBody VoucherIssueRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(voucherService.issueToCustomers(id, request));
    }

    @PostMapping("/{id}/active")
    public ResponseEntity<String> activate(@PathVariable Long id) {
        voucherService.activate(id);
        return ResponseEntity.ok("Kích hoạt voucher thành công!");
    }

    @PostMapping("/{id}/pause")
    public ResponseEntity<String> pause(@PathVariable Long id) {
        voucherService.pause(id);
        return ResponseEntity.ok("Đã tạm dừng voucher!");
    }

    @PostMapping("/{id}/end")
    public ResponseEntity<String> end(@PathVariable Long id) {
        voucherService.end(id);
        return ResponseEntity.ok("Đã kết thúc voucher!");
    }

    @PutMapping("/{id}/auto-activation")
    public ResponseEntity<VoucherResponse> setAutoActivationStatus(
            @PathVariable Long id,
            @RequestParam(required = false) Boolean enabled) {
        return ResponseEntity.ok(voucherService.setAutoActivation(id, enabled));
    }

    @PutMapping("/{id}/auto-issue")
    public ResponseEntity<VoucherResponse> setAutoIssueStatus(
            @PathVariable Long id,
            @RequestParam(required = false) Boolean enabled,
            @RequestParam(required = false) BigDecimal intervalHours) {
        return ResponseEntity.ok(voucherService.setAutoIssueEnabled(id, enabled, intervalHours));
    }

    @PostMapping("/{id}/clone")
    public ResponseEntity<VoucherResponse> clone(@PathVariable Long id) {
        VoucherResponse response = voucherService.clone(id);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PutMapping("/{id}")
    public ResponseEntity<VoucherResponse> update(@PathVariable Long id, @Valid @RequestBody VoucherRequest request){
        VoucherResponse response = voucherService.update(id, request);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteById(@PathVariable Long id){
        voucherService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/vouchers/{id}/remove")
    public ResponseEntity<Void> delete(@PathVariable Long id){
        voucherService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
