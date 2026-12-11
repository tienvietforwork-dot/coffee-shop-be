package com.coffeeshop.controller;

import com.coffeeshop.dto.request.*;
import com.coffeeshop.dto.response.IncidentResponse;
import com.coffeeshop.dto.response.OrderResponse;
import com.coffeeshop.dto.response.OrderStatusHistoryResponse;
import com.coffeeshop.dto.response.PaymentResponse;
import com.coffeeshop.dto.response.PriceQuoteResponse;
import com.coffeeshop.entity.enums.OrderChannel;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.security.Perm;
import com.coffeeshop.service.IncidentService;
import com.coffeeshop.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/** Không có phân công: nhân viên nào thao tác thì được ghi nhận vào orders.staff_id. */
@RestController
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final IncidentService incidentService;
    private final com.coffeeshop.service.OnlinePaymentService onlinePaymentService;

    /** Sơ đồ bàn của màn order tại quầy: bàn nào đang có khách, tổng tiền đang mở. */
    @GetMapping("/api/tables/board")
    @PreAuthorize(Perm.CAN_READ_TABLES)
    public List<com.coffeeshop.dto.response.TableBoardResponse> tableBoard() {
        return orderService.tableBoard();
    }

    /** Các đơn đang mở của bàn (đang làm hoặc chưa thu tiền). */
    @GetMapping("/api/tables/{id}/orders")
    @PreAuthorize(Perm.CAN_READ_TABLES)
    public List<OrderResponse> tableOrders(@PathVariable Long id) {
        return orderService.openAtTable(id);
    }

    /** Nhân viên quét QR dán trên bàn: thông tin bàn + đơn đang mở. */
    @GetMapping("/api/tables/qr/{qr}")
    @PreAuthorize(Perm.CAN_READ_TABLES)
    public com.coffeeshop.dto.response.TableBoardResponse tableByQr(@PathVariable String qr) {
        return orderService.tableByQr(qr);
    }

    public record TableStatusRequest(com.coffeeshop.entity.enums.TableStatus status) {
    }

    /** Đổi trạng thái bàn bằng tay: có khách / trống / tạm ngưng. */
    @PostMapping("/api/tables/{id}/status")
    @PreAuthorize(Perm.CAN_READ_TABLES)
    public com.coffeeshop.dto.response.TableBoardResponse setTableStatus(@PathVariable Long id, @RequestBody TableStatusRequest request) {
        return orderService.setTableStatus(id, request.status());
    }

    public record TableCheckoutRequest(com.coffeeshop.entity.enums.PaymentMethod paymentMethod) {
    }

    /** Thanh toán bàn: thu hết khoản còn nợ, hoàn tất các đơn và mở lại bàn. */
    @PostMapping("/api/tables/{id}/checkout")
    @PreAuthorize(Perm.CAN_COLLECT)
    public List<OrderResponse> checkoutTable(@PathVariable Long id, @RequestBody(required = false) TableCheckoutRequest request) {
        return orderService.checkoutTable(id, request == null ? null : request.paymentMethod());
    }

    @GetMapping("/api/orders")
    @PreAuthorize(Perm.CAN_READ_ORDERS)
    public List<OrderResponse> search(@RequestParam(required = false) OrderStatus status,
                                      @RequestParam(required = false) OrderChannel channel,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return orderService.search(status, channel, from, to);
    }

    @GetMapping("/api/orders/{id}")
    @PreAuthorize(Perm.CAN_READ_ORDERS)
    public OrderResponse findById(@PathVariable Long id) {
        return orderService.findById(id);
    }

    @GetMapping("/api/orders/{id}/history")
    @PreAuthorize(Perm.CAN_READ_ORDERS)
    public List<OrderStatusHistoryResponse> history(@PathVariable Long id) {
        return orderService.history(id);
    }

    @PostMapping("/api/orders/quote")
    @PreAuthorize(Perm.CAN_POS)
    public PriceQuoteResponse quote(@Valid @RequestBody PricePreviewRequest request) {
        return orderService.preview(request);
    }

    /** Order tại quầy. */
    @PostMapping("/api/orders")
    @PreAuthorize(Perm.CAN_POS)
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse create(@Valid @RequestBody CounterOrderRequest request) {
        return orderService.createAtCounter(request);
    }

    @PostMapping("/api/orders/{id}/confirm")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse confirm(@PathVariable Long id) {
        return orderService.confirm(id);
    }

    @PostMapping("/api/orders/{id}/reject")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse reject(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return orderService.reject(id, request.reason());
    }

    /** khách bùng: đồ đã pha mà khách không nhận / không trả tiền */
    @PostMapping("/api/orders/{id}/no-show")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse noShow(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return orderService.markNoShow(id, request.reason());
    }

    @PostMapping("/api/orders/{id}/cancel")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse cancel(@PathVariable Long id, @Valid @RequestBody ReasonRequest request) {
        return orderService.cancel(id, request.reason());
    }

    @PostMapping("/api/orders/{id}/prepare")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse prepare(@PathVariable Long id) {
        return orderService.startPreparing(id);
    }

    @PostMapping("/api/orders/{id}/ready")
    @PreAuthorize(Perm.CAN_ORDERS)
    public OrderResponse ready(@PathVariable Long id) {
        return orderService.markReady(id);
    }

    /** {@code shipperId}: người giao (bỏ trống = người đã phân công, chưa có thì người bấm) */
    public record DispatchRequest(Long shipperId) {
    }

    @PostMapping("/api/orders/{id}/dispatch")
    @PreAuthorize("hasAnyAuthority('orders','shipments')")
    public OrderResponse dispatch(@PathVariable Long id, @RequestBody(required = false) DispatchRequest request) {
        return orderService.dispatch(id, request == null ? null : request.shipperId());
    }

    @PostMapping("/api/orders/{id}/complete")
    @PreAuthorize("hasAnyAuthority('orders','shipments')")
    public OrderResponse complete(@PathVariable Long id) {
        return orderService.complete(id);
    }

    @PostMapping("/api/orders/{id}/collect-payment")
    @PreAuthorize(Perm.CAN_COLLECT)
    public OrderResponse collectPayment(@PathVariable Long id) {
        return orderService.collectPayment(id);
    }

    @PostMapping("/api/payments/{paymentId}/refund")
    @PreAuthorize(Perm.CAN_REFUND)
    public PaymentResponse refund(@PathVariable Long paymentId, @Valid @RequestBody RefundRequest request) {
        return orderService.refund(paymentId, request.amount());
    }

    /** khoản đã trả online mà đơn bị từ chối / hủy, cổng không hoàn được — chờ nhân viên chuyển khoản trả khách */
    @GetMapping("/api/payments/refund-pending")
    @PreAuthorize(Perm.CAN_REFUND)
    public List<PaymentResponse> refundPending() {
        return onlinePaymentService.refundPending().stream().map(PaymentResponse::from).toList();
    }

    public record ManualRefundRequest(String reference, String note) {
    }

    /** đã chuyển khoản trả khách: ghi mã giao dịch, khoản thành "đã hoàn" */
    @PostMapping("/api/payments/{paymentId}/manual-refund")
    @PreAuthorize(Perm.CAN_REFUND)
    public PaymentResponse manualRefund(@PathVariable Long paymentId, @RequestBody ManualRefundRequest request) {
        return PaymentResponse.from(onlinePaymentService.markRefundedManually(paymentId, request.reference(), request.note()));
    }

    /** thử hoàn lại qua VNPAY */
    @PostMapping("/api/payments/{paymentId}/retry-refund")
    @PreAuthorize(Perm.CAN_REFUND)
    public PaymentResponse retryRefund(@PathVariable Long paymentId) {
        return PaymentResponse.from(onlinePaymentService.retryRefund(paymentId));
    }

    @GetMapping("/api/orders/{id}/incidents")
    @PreAuthorize(Perm.CAN_INCIDENTS)
    public List<IncidentResponse> incidents(@PathVariable Long id) {
        return incidentService.findByOrder(id);
    }

    @PostMapping("/api/orders/{id}/incidents")
    @PreAuthorize(Perm.CAN_INCIDENTS)
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentResponse reportIncident(@PathVariable Long id, @Valid @RequestBody IncidentRequest request) {
        return incidentService.report(id, request);
    }
}
