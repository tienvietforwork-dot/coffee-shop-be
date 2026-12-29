package com.coffeeshop.promotions.controller;

import com.coffeeshop.promotions.dto.request.PromotionRequest;
import com.coffeeshop.promotions.dto.response.PromotionAnalyticsResponse;
import com.coffeeshop.promotions.dto.response.PromotionResponse;
import com.coffeeshop.promotions.entity.enums.PromotionScope;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.service.PromotionService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/promotions")
@RequiredArgsConstructor
public class PromotionController {

    private static final String[] EXPORT_HEADERS = {
            "ID",
            "Mã",
            "Tên chương trình",
            "Mô tả",
            "Phạm vi áp dụng",
            "Hình thức giảm",
            "Phần trăm giảm",
            "Đơn tối thiểu",
            "Đơn tối đa",
            "Số lượng hiện tại",
            "Số lượng tối đa",
            "Ngày bắt đầu",
            "Ngày kết thúc",
            "Trạng thái",
            "Tự động kích hoạt"
    };

    private final PromotionService promotionService;

    @GetMapping
    public ResponseEntity<List<PromotionResponse>> getAllPromotions() {
        return ResponseEntity.ok(promotionService.findAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<PromotionResponse> getPromotionById(@PathVariable Long id) {
        return ResponseEntity.ok(promotionService.findById(id));
    }

    @PostMapping
    public ResponseEntity<PromotionResponse> createPromotion(@RequestBody PromotionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(promotionService.create(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<PromotionResponse> updatePromotion(
            @PathVariable Long id,
            @RequestBody PromotionRequest request) {
        return ResponseEntity.ok(promotionService.update(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deletePromotion(@PathVariable Long id) {
        promotionService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/active")
    public ResponseEntity<String> activatePromotion(@PathVariable Long id) {
        promotionService.activePromotion(id);
        return ResponseEntity.ok("Kích hoạt chương trình khuyến mãi thành công!");
    }

    @PostMapping("/{id}/pause")
    public ResponseEntity<String> pausePromotion(@PathVariable Long id) {
        promotionService.pausePromotion(id);
        return ResponseEntity.ok("Đã tạm ngừng chương trình khuyến mãi và khôi phục giá gốc!");
    }

    @PostMapping("/{id}/end")
    public ResponseEntity<String> endPromotion(@PathVariable Long id) {
        promotionService.endPromotion(id);
        return ResponseEntity.ok("Đã kết thúc chương trình khuyến mãi!");
    }

    @PostMapping("/{id}/clone")
    public ResponseEntity<PromotionResponse> clonePromotion(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(promotionService.clonePromotion(id));
    }

    @DeleteMapping("/{id}/remove")
    public ResponseEntity<Void> removePromotion(@PathVariable Long id) {
        promotionService.removePromotion(id);
        return ResponseEntity.noContent().build();
    }


    @PatchMapping("/{id}/auto-activation")
    public ResponseEntity<PromotionResponse> updateAutoActivation(
            @PathVariable Long id,
            @RequestParam boolean enabled) {
        return ResponseEntity.ok(promotionService.setAutoActivation(id, enabled));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> exportPromotions(
            @RequestParam(required = false) PromotionScope applyScope,
            @RequestParam(required = false) PromotionType discountType,
            @RequestParam(required = false) PromotionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
            @RequestParam(required = false) String q) throws IOException {

        List<Object[]> rows = promotionService.exportRows(applyScope, discountType, status, startDate, endDate, q);

        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Promotions");

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < EXPORT_HEADERS.length; i++) {
                headerRow.createCell(i).setCellValue(EXPORT_HEADERS[i]);
            }

            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                Object[] values = rows.get(r);
                for (int c = 0; c < EXPORT_HEADERS.length; c++) {
                    Object val = c < values.length ? values[c] : null;
                    setCellValue(row.createCell(c), val);
                }
            }

            workbook.write(out);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
            headers.setContentDispositionFormData("attachment", "promotions.xlsx");

            return ResponseEntity.ok()
                    .headers(headers)
                    .body(out.toByteArray());
        }
    }

    private void setCellValue(Cell cell, Object value) {
        if (value == null) {
            cell.setBlank();
        } else if (value instanceof BigDecimal) {
            cell.setCellValue(((BigDecimal) value).doubleValue());
        } else if (value instanceof Number) {
            cell.setCellValue(((Number) value).doubleValue());
        } else {
            cell.setCellValue(String.valueOf(value));
        }
    }


}
