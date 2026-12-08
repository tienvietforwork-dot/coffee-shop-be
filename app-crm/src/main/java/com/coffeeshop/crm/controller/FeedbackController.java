package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.request.FeedbackRequest;
import com.coffeeshop.crm.dto.request.FeedbackCloseRequest;
import com.coffeeshop.crm.dto.request.FeedbackResponseRequest;
import com.coffeeshop.crm.dto.request.FeedbackUpdateRequest;
import com.coffeeshop.crm.dto.request.FeedbackApprovalRequest;
import com.coffeeshop.crm.dto.request.PublicFeedbackRequest;
import com.coffeeshop.crm.dto.request.FeedbackSlaRequest;
import com.coffeeshop.crm.dto.response.FeedbackResponse;
import com.coffeeshop.crm.dto.response.FeedbackResponseDto;
import com.coffeeshop.crm.entity.Customer;
import com.coffeeshop.crm.repository.CustomerRepository;
import com.coffeeshop.crm.service.FeedbackService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/v1/feedbacks")
@RequiredArgsConstructor
@Tag(name = "Phản hồi khách hàng", description = "Tiếp nhận, phân loại, giao xử lý, trả lời và phân tích phản hồi")
public class FeedbackController {
    private final FeedbackService feedbackService;
    private final CustomerRepository customerRepository;

    @PostMapping("/public")
    @Operation(summary = "Khách gửi góp ý công khai")
    public ResponseEntity<FeedbackResponse> createPublic(@Valid @RequestBody PublicFeedbackRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(FeedbackResponse.from(feedbackService.createPublic(request)));
    }

    @GetMapping
    @Operation(summary = "Danh sách phản hồi khách hàng")
    public ResponseEntity<Page<FeedbackResponse>> list(@RequestParam(required = false) Long customerId,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) throw new IllegalArgumentException("page phải >= 0, size phải từ 1 đến 100");
        Page<com.coffeeshop.crm.entity.Feedback> feedbacks = feedbackService.list(customerId, page, size);
        var customerById = customerRepository.findAllById(
                        feedbacks.getContent().stream().map(com.coffeeshop.crm.entity.Feedback::getCustomerId).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(Customer::getId, customer -> customer));
        return ResponseEntity.ok(feedbacks.map(feedback -> FeedbackResponse.from(
                feedback, customerById.get(feedback.getCustomerId()))));
    }

    @PostMapping
    @Operation(summary = "Tiếp nhận phản hồi khách hàng")
    public ResponseEntity<FeedbackResponse> create(@Valid @RequestBody FeedbackRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(FeedbackResponse.from(feedbackService.create(request)));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Chi tiết phản hồi")
    public ResponseEntity<FeedbackResponse> get(@PathVariable Long id) {
        return ResponseEntity.ok(FeedbackResponse.from(feedbackService.get(id)));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Cập nhật và phân công xử lý phản hồi")
    public ResponseEntity<FeedbackResponse> update(@PathVariable Long id, @Valid @RequestBody FeedbackUpdateRequest request) {
        return ResponseEntity.ok(FeedbackResponse.from(feedbackService.update(id, request)));
    }

    @PostMapping("/{id}/escalate")
    @Operation(summary = "Chuyển cấp xử lý phản hồi")
    public ResponseEntity<FeedbackResponse> escalate(@PathVariable Long id, @RequestParam(required = false) Long staffId) {
        return ResponseEntity.ok(FeedbackResponse.from(feedbackService.requestEscalation(id, staffId)));
    }

    @PostMapping("/{id}/approval")
    @Operation(summary = "Quản lý duyệt hoặc từ chối yêu cầu chuyển cấp")
    public ResponseEntity<FeedbackResponse> decideEscalation(@PathVariable Long id,
            @Valid @RequestBody FeedbackApprovalRequest request, Authentication authentication) {
        String actor = authentication == null ? "system" : authentication.getName();
        return ResponseEntity.ok(FeedbackResponse.from(feedbackService.decideEscalation(id, request, actor)));
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Đóng phản hồi và ghi kết quả xử lý")
    public ResponseEntity<FeedbackResponse> close(@PathVariable Long id, @Valid @RequestBody(required = false) FeedbackCloseRequest request) {
        return ResponseEntity.ok(FeedbackResponse.from(feedbackService.close(id, request)));
    }

    @PostMapping("/{id}/responses")
    @Operation(summary = "Lưu nội dung phản hồi trong CRM; endpoint này chưa gửi tin trực tiếp cho khách")
    public ResponseEntity<FeedbackResponseDto> respond(@PathVariable Long id, @Valid @RequestBody FeedbackResponseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(FeedbackResponseDto.from(feedbackService.recordResponse(id, request)));
    }

    @GetMapping("/{id}/responses")
    @Operation(summary = "Lịch sử nội dung đã phản hồi khách")
    public ResponseEntity<java.util.List<FeedbackResponseDto>> responses(@PathVariable Long id) {
        return ResponseEntity.ok(feedbackService.getResponses(id).stream()
                .map(FeedbackResponseDto::from).toList());
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Xóa phản hồi")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        feedbackService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/satisfaction-metrics")
    @Operation(summary = "Tổng hợp CSAT và NPS từ khảo sát khách hàng")
    public ResponseEntity<java.util.Map<String, Object>> satisfactionMetrics() {
        return ResponseEntity.ok(feedbackService.satisfactionMetrics());
    }

    @GetMapping("/{id}/survey")
    @Operation(summary = "Xem câu trả lời khảo sát của một phản hồi")
    public ResponseEntity<java.util.Map<String, Object>> survey(@PathVariable Long id) {
        return ResponseEntity.ok(feedbackService.surveyForFeedback(id));
    }

    @GetMapping("/manager-notifications")
    @Operation(summary = "Danh sách cảnh báo phản hồi tiêu cực cho quản lý")
    public ResponseEntity<java.util.List<java.util.Map<String, Object>>> managerNotifications(
            @RequestParam(defaultValue = "true") boolean unreadOnly) {
        return ResponseEntity.ok(feedbackService.managerNotifications(unreadOnly));
    }

    @GetMapping("/sla-settings")
    @Operation(summary = "Xem thời hạn xử lý chung của phản hồi")
    public ResponseEntity<java.util.Map<String, Object>> feedbackSlaSettings() {
        return ResponseEntity.ok(feedbackService.feedbackSlaSettings());
    }

    @PutMapping("/sla-settings")
    @Operation(summary = "Cấu hình số giờ tối đa xử lý chung của phản hồi")
    public ResponseEntity<Void> saveFeedbackSla(@Valid @RequestBody FeedbackSlaRequest request) {
        feedbackService.saveFeedbackSla(request);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/overdue")
    @Operation(summary = "Danh sách phản hồi quá hạn xử lý theo SLA")
    public ResponseEntity<java.util.List<java.util.Map<String, Object>>> overdueFeedbacks() {
        return ResponseEntity.ok(feedbackService.overdueFeedbacks());
    }

    @GetMapping("/sla-report")
    @Operation(summary = "Báo cáo SLA 30 ngày theo nhân viên và loại phản hồi")
    public ResponseEntity<java.util.List<java.util.Map<String, Object>>> feedbackSlaReport() {
        return ResponseEntity.ok(feedbackService.feedbackSlaReport());
    }

    @PostMapping("/manager-notifications/{id}/read")
    @Operation(summary = "Đánh dấu cảnh báo đã đọc")
    public ResponseEntity<Void> markNotificationRead(@PathVariable Long id) {
        feedbackService.markManagerNotificationRead(id);
        return ResponseEntity.noContent().build();
    }
}
