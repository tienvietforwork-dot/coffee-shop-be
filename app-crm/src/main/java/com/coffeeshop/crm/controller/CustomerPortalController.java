package com.coffeeshop.crm.controller;

import com.coffeeshop.crm.dto.response.CustomerPortalFeedbackResponse;
import com.coffeeshop.crm.dto.response.CustomerPortalInteractionResponse;
import com.coffeeshop.crm.dto.response.CustomerPortalReadReceiptResponse;
import com.coffeeshop.crm.dto.response.CustomerPortalInteractionReadReceiptResponse;
import com.coffeeshop.crm.dto.request.CustomerFeedbackReplyRequest;
import com.coffeeshop.crm.dto.request.CustomerPortalSurveyRequest;
import com.coffeeshop.crm.dto.request.CrmReferralClaimRequest;
import com.coffeeshop.crm.dto.response.FeedbackResponse;
import com.coffeeshop.crm.dto.response.FeedbackResponseDto;
import com.coffeeshop.crm.security.CrmPrincipal;
import com.coffeeshop.crm.service.CustomerPortalService;
import com.coffeeshop.crm.service.CrmCustomerProgramsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/customer-portal")
@RequiredArgsConstructor
@Tag(name = "Cổng thông tin khách hàng", description = "Khách chỉ xem phản hồi và tương tác thuộc hồ sơ đã liên kết với tài khoản")
public class CustomerPortalController {
    private final CustomerPortalService customerPortalService;
    private final CrmCustomerProgramsService customerProgramsService;

    @GetMapping("/referrals/my-code")
    @Operation(summary = "Lấy mã giới thiệu của khách hàng đang đăng nhập")
    public ResponseEntity<Map<String, Object>> myReferralCode(Authentication authentication) {
        return ResponseEntity.ok(customerProgramsService.myReferralCode(principal(authentication)));
    }

    @PostMapping("/referrals/claim")
    @Operation(summary = "Nhập mã giới thiệu từ bạn bè")
    public ResponseEntity<Map<String, Object>> claimReferral(Authentication authentication,
            @Valid @RequestBody CrmReferralClaimRequest request) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(customerProgramsService.claimReferral(principal(authentication), request.code()));
    }

    @GetMapping("/referrals/mine")
    @Operation(summary = "Xem các lượt giới thiệu của khách hàng")
    public ResponseEntity<List<Map<String, Object>>> myReferrals(Authentication authentication) {
        return ResponseEntity.ok(customerProgramsService.myReferrals(principal(authentication)));
    }

    @GetMapping("/feedbacks")
    @Operation(summary = "Khách xem góp ý của mình và nội dung nhân viên trả lời")
    public ResponseEntity<Page<CustomerPortalFeedbackResponse>> feedbacks(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        validatePage(page, size);
        return ResponseEntity.ok(customerPortalService.feedbacks(principal(authentication), page, size));
    }

    @PostMapping("/feedbacks")
    @Operation(summary = "Khách hàng đã đăng nhập gửi khảo sát trải nghiệm")
    public ResponseEntity<FeedbackResponse> submitSurvey(Authentication authentication,
            @Valid @RequestBody CustomerPortalSurveyRequest request) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(FeedbackResponse.from(customerPortalService.submitSurvey(principal(authentication), request)));
    }

    @GetMapping("/interactions")
    @Operation(summary = "Khách xem các tương tác nhân viên đã cho phép hiển thị")
    public ResponseEntity<Page<CustomerPortalInteractionResponse>> interactions(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        validatePage(page, size);
        return ResponseEntity.ok(customerPortalService.interactions(principal(authentication), page, size));
    }

    @PostMapping("/interactions/{interactionId}/read")
    @Operation(summary = "Khách đánh dấu nội dung chăm sóc đã đọc")
    public ResponseEntity<CustomerPortalInteractionReadReceiptResponse> markInteractionRead(
            Authentication authentication, @PathVariable Long interactionId) {
        return ResponseEntity.ok(customerPortalService.markInteractionRead(principal(authentication), interactionId));
    }

    @PostMapping("/feedbacks/{feedbackId}/responses/{responseId}/read")
    @Operation(summary = "Khách đánh dấu câu trả lời đã đọc; chỉ ghi thời điểm đọc đầu tiên")
    public ResponseEntity<CustomerPortalReadReceiptResponse> markResponseRead(
            Authentication authentication,
            @PathVariable Long feedbackId,
            @PathVariable Long responseId) {
        return ResponseEntity.ok(customerPortalService.markResponseRead(
                principal(authentication), feedbackId, responseId));
    }

    @PostMapping("/feedbacks/{feedbackId}/responses")
    @Operation(summary = "Khách trả lời ngay trong luồng khiếu nại hoặc góp ý của mình")
    public ResponseEntity<FeedbackResponseDto> respondToFeedback(
            Authentication authentication,
            @PathVariable Long feedbackId,
            @Valid @RequestBody CustomerFeedbackReplyRequest request) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED)
                .body(customerPortalService.customerRespond(principal(authentication), feedbackId, request));
    }

    private CrmPrincipal principal(Authentication authentication) {
        return authentication != null && authentication.getPrincipal() instanceof CrmPrincipal p ? p : null;
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page phải >= 0, size phải từ 1 đến 100");
        }
    }
}
