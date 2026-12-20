package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.response.VoucherDetailResponse;
import com.coffeeshop.promotions.entity.enums.CustomerGroupStatus;
import com.coffeeshop.promotions.entity.enums.VoucherSourceType;
import com.coffeeshop.promotions.export.ExcelSheet;
import com.coffeeshop.promotions.service.VoucherDetailService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@RestController
@RequestMapping("/api/vouchers/voucher-detail")
@RequiredArgsConstructor
public class VoucherDetailController {

    private final VoucherDetailService voucherDetailService;

    @GetMapping
    public ResponseEntity<Page<VoucherDetailResponse>> getIssuedVouchers(
            @RequestParam(required = false) Long voucherId,
            @PageableDefault(size = 10, sort = "issuedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(voucherDetailService.findIssuedVouchers(voucherId, pageable));
    }


    @PostMapping("/{id}/revoke")
    public ResponseEntity<?> revokeVoucherDetail(@PathVariable("id") Long id) {
        voucherDetailService.revokeVoucher(id);
        return ResponseEntity.ok("Thu hồi Voucher thành công!");
    }

    @GetMapping("/export.xlsx")
    public ResponseEntity<byte[]> exportExcel(
            @RequestParam(required = false) Long voucherId,
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) CustomerGroupStatus customerGroupStatus,
            @RequestParam(required = false) Long customerGroupId,
            @RequestParam(required = false) VoucherSourceType voucherSourceType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {

        ExcelSheet excel = new ExcelSheet("Chi tiết voucher")
                .title("DANH SÁCH NGƯỜI DÙNG VOUCHER")
                .header(
                        "ID",
                        "Mã phát hành",
                        "Mã voucher",
                        "ID khách hàng",
                        "Nhóm khách hàng",
                        "Nguồn phát",
                        "Ngày phát hành",
                        "Ngày hết hạn",
                        "Trạng thái"
                )
                .mergeTitle();

        excel.rows(voucherDetailService.exportRows(
                voucherId,
                customerId,
                customerGroupStatus,
                customerGroupId,
                voucherSourceType,
                startDate,
                endDate
        ));
        return excel.download("danh-sach-nguoi-dung-voucher");
    }

}
