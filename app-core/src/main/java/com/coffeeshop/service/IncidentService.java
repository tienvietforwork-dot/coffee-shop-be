package com.coffeeshop.service;

import com.coffeeshop.dto.request.IncidentRequest;
import com.coffeeshop.dto.request.IncidentResolveRequest;
import com.coffeeshop.dto.response.IncidentResponse;
import com.coffeeshop.dto.response.VoucherOptionResponse;
import com.coffeeshop.entity.Incident;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.OrderItem;
import com.coffeeshop.entity.enums.IncidentAction;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.entity.Voucher;
import com.coffeeshop.entity.VoucherDetail;
import com.coffeeshop.entity.enums.IncidentStatus;
import com.coffeeshop.entity.enums.VoucherTypeStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.IncidentRepository;
import com.coffeeshop.repository.VoucherDetailRepository;
import com.coffeeshop.repository.VoucherRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.List;

/**
 * Sự cố đơn hàng; khi cần đền bù, phát voucher của một loại đã chọn cho khách (một sự cố có thể có nhiều voucher).
 * Mỗi voucher phát ra giữ 1 lượt của loại đó; không đủ lượt thì không phát.
 * Khi xử lý có thể kèm một hành động ({@link IncidentAction}): làm lại món (đổ / làm sai: trừ thêm nguyên liệu, ghi
 * hao hụt), hoàn tiền một phần (giảm doanh thu), hoặc khách bùng (không tính doanh thu, nguyên liệu ghi hao hụt).
 */
@Service
@RequiredArgsConstructor
public class IncidentService {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final IncidentRepository incidentRepository;
    private final VoucherRepository voucherRepository;
    private final VoucherDetailRepository voucherDetailRepository;
    private final OrderService orderService;
    private final StaffService staffService;
    private final StockService stockService;

    @Transactional(readOnly = true)
    public List<IncidentResponse> findAll() {
        return incidentRepository.findAllByOrderByReportedAtDesc().stream()
                .map(i -> IncidentResponse.from(i, voucherDetailRepository.findByIncidentId(i.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public List<IncidentResponse> findByOrder(Long orderId) {
        return incidentRepository.findByOrderIdOrderByReportedAtDesc(orderId).stream()
                .map(i -> IncidentResponse.from(i, voucherDetailRepository.findByIncidentId(i.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public List<VoucherOptionResponse> voucherOptions() {
        LocalDateTime now = LocalDateTime.now();
        return voucherRepository.findByStatusAndDelFlagFalseOrderByNameAsc(VoucherTypeStatus.ACTIVE).stream()
                .map(v -> new VoucherOptionResponse(v.getId(), v.getName(), v.getDiscountValue(), v.getDiscountType(), v.getMinOrderValue(),
                        v.slots(), v.getValidDays(), remaining(v, now)))
                .toList();
    }

    @Transactional
    public IncidentResponse report(Long orderId, IncidentRequest request) {
        Order order = orderService.get(orderId);
        Incident incident = incidentRepository.save(Incident.builder()
                .order(order).type(request.type()).severity(request.severity())
                .reason(request.reason()).description(request.description())
                .build());
        return IncidentResponse.from(incident, List.of());
    }

    @Transactional
    public IncidentResponse resolve(Long id, IncidentResolveRequest request) {
        Incident incident = incidentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sự cố: " + id));
        LocalDateTime now = LocalDateTime.now();
        if (incident.getStatus() == IncidentStatus.RESOLVED) {
            // đã xử lý nhưng chưa đền bù: chỉ phát thêm voucher, giữ nguyên phương án xử lý
            if (request.voucherId() == null || !voucherDetailRepository.findByIncidentId(id).isEmpty()) {
                throw new BadRequestException("Sự cố đã được xử lý");
            }
        } else {
            incident.setHandledBy(staffService.current());
            incident.setResolution(request.resolution().trim());
            incident.setStatus(IncidentStatus.RESOLVED);
            incident.setResolvedAt(now);
            act(incident, request);
        }

        List<VoucherDetail> vouchers = new ArrayList<>();
        if (request.voucherId() != null) {
            if (incident.getOrder().getCustomer() == null) {
                throw new BadRequestException("Đơn không có thông tin khách hàng để phát voucher");
            }
            Voucher voucher = voucherRepository.lockById(request.voucherId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy voucher: " + request.voucherId()));
            if (voucher.getStatus() != VoucherTypeStatus.ACTIVE) throw new BadRequestException("Voucher đã ngừng phát");
            int count = request.voucherCount() == null ? 1 : request.voucherCount();
            long left = remaining(voucher, now);
            if (left < count) {
                throw new BadRequestException("Voucher \"" + voucher.getName() + "\" chỉ còn " + left + " lượt");
            }
            Integer days = voucher.getValidDays(); // hạn theo cài đặt loại voucher, tính từ lúc phát
            for (int i = 0; i < count; i++) {
                vouchers.add(voucherDetailRepository.save(VoucherDetail.builder()
                        .voucher(voucher)
                        .code(newCode())
                        .customer(incident.getOrder().getCustomer())
                        .incident(incident)
                        .issuedAt(now)
                        .expiresAt(days == null ? null : now.plusDays(days))
                        .build()));
            }
        }
        return IncidentResponse.from(incident, vouchers.isEmpty() ? voucherDetailRepository.findByIncidentId(id) : vouchers);
    }

    /** hành động kèm khi xử lý sự cố lần đầu */
    private void act(Incident incident, IncidentResolveRequest request) {
        IncidentAction action = request.action() == null ? IncidentAction.NONE : request.action();
        incident.setAction(action);
        Order order = incident.getOrder();
        String tag = "Sự cố #" + incident.getId();
        switch (action) {
            case NONE -> { }
            case REMAKE -> {
                if (!MADE.contains(order.getStatus())) throw new BadRequestException("Đơn chưa pha — không cần làm lại món");
                if (request.remakeItems() == null || request.remakeItems().isEmpty()) {
                    throw new BadRequestException("Chọn món và số ly cần làm lại");
                }
                Map<Long, OrderItem> items = new HashMap<>();
                order.getItems().forEach(i -> items.put(i.getId(), i));
                List<OrderItem> lines = new ArrayList<>();
                List<String> names = new ArrayList<>();
                for (var r : request.remakeItems()) {
                    OrderItem item = items.get(r.orderItemId());
                    if (item == null) throw new BadRequestException("Món không thuộc đơn " + order.getOrderCode());
                    int qty = r.quantity() == null ? 1 : r.quantity();
                    if (qty > item.getQuantity()) {
                        throw new BadRequestException("%s chỉ có %d ly trong đơn".formatted(item.getCoffee().getName(), item.getQuantity()));
                    }
                    lines.add(OrderItem.builder().coffee(item.getCoffee()).quantity(qty).build());
                    names.add(qty + " × " + item.getCoffee().getName());
                }
                String summary = String.join(", ", names);
                stockService.remake(order, lines, tag + ": làm lại " + summary);
                incident.setRemakeNote(summary);
                orderService.note(order, "Làm lại " + summary + " (" + tag + ")");
            }
            case REFUND -> {
                orderService.refundOrder(order, request.refundAmount());
                incident.setRefundAmount(request.refundAmount());
                orderService.note(order, "Hoàn " + request.refundAmount().stripTrailingZeros().toPlainString() + "đ (" + tag + ")");
            }
            case NO_SHOW -> orderService.markNoShow(order.getId(), tag + ": " + request.resolution().trim());
        }
    }

    /** đơn đã pha (có đồ để làm lại) */
    private static final Set<OrderStatus> MADE = EnumSet.of(OrderStatus.PREPARING, OrderStatus.READY,
            OrderStatus.DELIVERING, OrderStatus.COMPLETED);

    private long remaining(Voucher voucher, LocalDateTime now) {
        return Math.max(0, voucher.slots() - voucherDetailRepository.countTakenSlots(voucher.getId(), now));
    }

    private String newCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder("DB");
            for (int i = 0; i < 6; i++) sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            code = sb.toString();
        } while (voucherDetailRepository.existsByCode(code));
        return code;
    }
}
