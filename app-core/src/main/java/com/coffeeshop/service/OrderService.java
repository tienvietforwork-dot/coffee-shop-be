package com.coffeeshop.service;

import com.coffeeshop.dto.request.*;
import com.coffeeshop.dto.response.OrderResponse;
import com.coffeeshop.dto.response.OrderStatusHistoryResponse;
import com.coffeeshop.dto.response.PaymentResponse;
import com.coffeeshop.dto.response.PriceQuoteResponse;
import com.coffeeshop.dto.response.TableBoardResponse;
import com.coffeeshop.entity.*;
import com.coffeeshop.entity.enums.*;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.*;
import com.coffeeshop.security.CurrentUser;
import com.coffeeshop.websocket.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Order lifecycle (BPMN-01 / BPMN-02):
 * <pre>
 * PENDING ─confirm→ CONFIRMED ─prepare→ PREPARING ─ready→ READY ─complete→ COMPLETED
 *    │                                                         └─dispatch→ DELIVERING ─complete→ COMPLETED
 *    └─reject→ REJECTED / cancel→ CANCELLED
 * </pre>
 * CONFIRMED = chờ pha chế: đơn hẹn giờ nằm ở cột "Hẹn giao" của bảng điều phối cho tới giờ phải bắt đầu pha
 * (giờ hẹn − pha − chạy xe), rồi sang "Chờ pha chế". Bắt đầu pha mới trừ nguyên liệu. Counter orders start PREPARING;
 * subscription orders are confirmed when created. Loyalty points are added on COMPLETED.
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final Set<OrderStatus> ACTIVE = EnumSet.of(OrderStatus.PENDING, OrderStatus.CONFIRMED,
            OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.DELIVERING);
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final ShipmentRepository shipmentRepository;
    private final VoucherDetailRepository voucherDetailRepository;
    private final LoyaltyPointHistoryRepository loyaltyRepository;
    private final OrderStatusHistoryRepository statusHistoryRepository;
    private final CartService cartService;
    private final CoffeeService coffeeService;
    private final CustomerService customerService;
    private final DiningTableService tableService;
    private final StaffService staffService;
    private final PricingService pricingService;
    private final BundleCartService bundleCartService;
    private final NotificationService notificationService;
    private final OnlinePaymentService onlinePaymentService;
    private final DeliveryFeeService deliveryFeeService;
    private final ShipmentEventRepository shipmentEventRepository;
    private final InvoiceService invoiceService;
    private final CustomerNotificationService customerNotificationService;
    private final CashShiftService cashShiftService;
    private final RecipeRepository recipeRepository;
    private final StockService stockService;
    private final OrderNumberService orderNumberService;
    private final DeliverySubscriptionRepository subscriptionRepository;
    private final DeliveryScheduleService deliveryScheduleService;
    private final RecommendationOrderAttributionService recommendationAttributionService;
    private final ProductPlacementOrderAttributionService placementAttributionService;

    /** Loyalty: 1 point per this many VND paid. */
    @Value("${app.loyalty.vnd-per-point:10000}")
    private BigDecimal vndPerPoint;

    // ---- queries ---------------------------------------------------------

    @Transactional(readOnly = true)
    public List<OrderResponse> search(OrderStatus status, OrderChannel channel, LocalDate from, LocalDate to) {
        LocalDateTime start = (from == null ? LocalDate.now().minusDays(30) : from).atStartOfDay();
        LocalDateTime end = (to == null ? LocalDate.now() : to).plusDays(1).atStartOfDay();
        List<Order> orders = orderRepository.search(status, channel, start, end);
        Map<Long, LocalDateTime> brewAt = deliveryScheduleService.brewStartTimes(orders.stream()
                .filter(o -> ACTIVE.contains(o.getStatus())).toList());
        return orders.stream().map(o -> OrderResponse.from(o).withBrewStartAt(brewAt.get(o.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse findById(Long id) {
        return OrderResponse.from(get(id));
    }

    /** Every status change of the order, oldest first. */
    @Transactional(readOnly = true)
    public List<OrderStatusHistoryResponse> history(Long id) {
        get(id);
        return statusHistoryRepository.findByOrder(id).stream().map(OrderStatusHistoryResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public OrderResponse findByCode(String code) {
        return OrderResponse.from(getByCode(code));
    }

    // ---- pricing preview -------------------------------------------------

    @Transactional(readOnly = true)
    public PriceQuoteResponse previewCart(String sessionCode, OrderType orderType, String customerPhone,
                                          String voucherCode, String deliveryAddress,
                                          LocalDateTime deliveryTime, Double deliveryLat, Double deliveryLng) {
        Cart cart = cartService.getOpen(sessionCode);
        java.util.List<PricingService.InputLine> lines = new java.util.ArrayList<>(cart.getItems().stream()
                .map(i -> new PricingService.InputLine(i.getCoffee(), i.getQuantity(), i.getNote())).toList());
        lines.addAll(bundleCartService.lines(cart));
        var rule = feeRule(orderType, deliveryAddress, phoneOfCurrentCustomer(customerPhone), deliveryLat, deliveryLng);
        return withDelivery(pricingService.quote(lines, orderType, phoneOfCurrentCustomer(customerPhone), voucherCode,
                LocalDateTime.now(), rule == null ? null : rule.fee()).toResponse(), rule).withPrepMinutes(prepMinutes(lines));
    }

    @Transactional(readOnly = true)
    public PriceQuoteResponse preview(PricePreviewRequest request) {
        var rule = feeRule(request.orderType(), request.deliveryAddress(), request.customerPhone(), null, null);
        var purchases = counterBundles(request.bundles());
        var lines = withBundles(toLines(request.items()), purchases);
        return withDelivery(pricingService.quote(lines, request.orderType(), request.customerPhone(),
                request.voucherCode(), LocalDateTime.now(), rule == null ? null : rule.fee()).toResponse(), rule).withPrepMinutes(prepMinutes(lines));
    }

    /** tổng "Thời gian pha" ở công thức đang dùng của từng món × số lượng; món chưa nhập thời gian pha tính 0 */
    private int prepMinutes(List<PricingService.InputLine> lines) {
        Map<Long, Integer> minutes = new HashMap<>();
        recipeRepository.findAllActive().forEach(r -> {
            if (r.getBrewTimeMin() != null) minutes.putIfAbsent(r.getCoffee().getId(), r.getBrewTimeMin());
        });
        return lines.stream().mapToInt(l -> minutes.getOrDefault(l.coffee().getId(), 0) * l.quantity()).sum();
    }

    /** phí ship theo khu vực của địa chỉ giao; khách (theo SĐT) thuộc nhóm VIP / thân thiết thì miễn phí. Chưa có địa chỉ: null */
    private DeliveryFeeService.Rule feeRule(OrderType type, String address, String phone, Double lat, Double lng) {
        if (type != OrderType.DELIVERY) return null;
        Long customerId = phone == null || phone.isBlank() ? null : customerService.idByPhone(phone);
        return deliveryFeeService.rule(address, customerId, lat, lng);
    }

    private static PriceQuoteResponse withDelivery(PriceQuoteResponse q, DeliveryFeeService.Rule rule) {
        return rule == null ? q : q.withDelivery(rule.distanceKm(), rule.zone(), rule.note(), rule.deliveryMinutes());
    }

    // ---- creation --------------------------------------------------------

    /** Customer checkout from a QR (table) or online cart. */
    @Transactional
    public OrderResponse checkout(CheckoutRequest request) {
        Cart cart = cartService.getOpen(request.sessionCode());
        if (cart.getItems().isEmpty() && bundleCartService.purchases(cart).isEmpty()) throw new BadRequestException("Giỏ hàng đang trống");
        if (request.orderType() == OrderType.DINE_IN && cart.getTable() == null) {
            throw new BadRequestException("Đơn tại bàn cần quét mã QR trên bàn");
        }
        java.util.List<PricingService.InputLine> lines = new java.util.ArrayList<>(cart.getItems().stream()
                .map(i -> new PricingService.InputLine(i.getCoffee(), i.getQuantity(), i.getNote())).toList());
        lines.addAll(bundleCartService.lines(cart));
        stockService.validateAvailable(lines);
        Draft draft = new Draft(lines, request.orderType(), cart.getTable() != null ? OrderChannel.QR : OrderChannel.ONLINE,
                request.orderType() == OrderType.DINE_IN ? cart.getTable() : null, cart, request.customerPhone(),
                request.customerName(), request.addressId(), request.delivery(), request.pickupTime(),
                request.paymentMethod(), false, request.voucherCode(), request.note(), List.of());
        Order order = place(draft);
        // Attribution writes use JDBC, so flush the JPA-created order lines before querying them.
        orderRepository.flush();
        recommendationAttributionService.record(order, request.recommendationAttributions(), request.recommendationVisitorId());
        placementAttributionService.record(order, request.placementAttributions());
        // email khách nhập lúc đặt: lưu vào hồ sơ để nhận thông báo đơn qua email
        if (order.getCustomer() != null && request.customerEmail() != null && !request.customerEmail().isBlank()) {
            order.getCustomer().setEmail(request.customerEmail().trim());
        }
        cart.setStatus(CartStatus.ORDERED);
        return OrderResponse.from(order);
    }

    /** Staff takes an order at the counter: made straight away. */
    @Transactional
    public OrderResponse createAtCounter(CounterOrderRequest request) {
        DiningTable table = request.tableId() == null || request.orderType() != OrderType.DINE_IN
                ? null : tableService.get(request.tableId());
        if (request.orderType() == OrderType.DINE_IN && table == null) {
            throw new BadRequestException("Đơn tại bàn cần chọn bàn");
        }
        if (table != null && table.getStatus() == TableStatus.INACTIVE) {
            throw new BadRequestException("Bàn " + table.getTableNo() + " đang ngưng phục vụ");
        }
        var purchases = counterBundles(request.bundles());
        var lines = withBundles(toLines(request.items()), purchases);
        Draft draft = new Draft(lines, request.orderType(), OrderChannel.COUNTER, table, null,
                request.customerPhone(), request.customerName(), null, request.delivery(), null,
                request.paymentMethod(), Boolean.TRUE.equals(request.paidNow()), request.voucherCode(), request.note(),
                purchases);
        Order order = place(draft);
        stockService.deduct(order);
        moveTo(order, OrderStatus.PREPARING, null);
        return publish(order);
    }

    /**
     * Đơn tự tạo cho một lần giao của gói định kỳ: giao tới địa chỉ của gói lúc {@code deliverAt}, khách trả tiền mặt khi
     * nhận. Giá / khuyến mãi / phí ship tính lúc tạo đơn. Đơn ở trạng thái chờ xác nhận như đơn online.
     * Giao dịch riêng: lỗi (hết món, ngoài khu vực…) không làm hỏng việc ghi lỗi vào gói.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public OrderResponse placeForSubscription(Long subscriptionId, LocalDateTime deliverAt) {
        DeliverySubscription sub = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy gói: " + subscriptionId));
        List<PricingService.InputLine> lines = sub.getItems().stream()
                .map(i -> new PricingService.InputLine(i.getCoffee(), i.getQuantity(), i.getNote())).toList();
        Draft draft = new Draft(lines, OrderType.DELIVERY, OrderChannel.ONLINE, null, null, sub.getCustomer().getPhone(),
                sub.getCustomer().getFullName(), sub.getAddress().getId(), null, deliverAt, PaymentMethod.CASH, false, null,
                "Gói định kỳ " + sub.getCode() + (sub.getNote() == null || sub.getNote().isBlank() ? "" : " · " + sub.getNote()), List.of());
        Order order = place(draft);
        order.setSubscriptionId(sub.getId());
        // khách đã đăng ký gói: không cần xác nhận lại, vào thẳng "Hẹn giao"
        moveTo(order, OrderStatus.CONFIRMED, "Gói định kỳ " + sub.getCode() + " · hẹn giao " + deliverAt);
        return publish(order);
    }

    private record Draft(List<PricingService.InputLine> lines, OrderType type, OrderChannel channel, DiningTable table,
                         Cart cart, String customerPhone, String customerName, Long addressId,
                         DeliveryAddressRequest delivery, LocalDateTime pickupTime,
                         PaymentMethod paymentMethod, boolean paidNow, String voucherCode, String note,
                         /** combos of a counter order (a cart's combos are read from the cart) */
                         List<BundleCartService.Purchase> purchases) {
    }

    private Order place(Draft d) {
        LocalDateTime now = LocalDateTime.now();
        if (d.pickupTime() != null && d.pickupTime().isBefore(now.minusMinutes(1))) {
            throw new BadRequestException("Thời gian nhận hàng phải ở tương lai");
        }
        // khách tự đặt (QR / online): trong giờ mở cửa, hoặc hẹn giờ nhận trong giờ mở cửa
        if (d.channel() != OrderChannel.COUNTER) deliveryFeeService.checkOpen(d.pickupTime());
        // a logged-in customer orders as themselves; guests are identified by the phone they type
        Customer customer = CurrentUser.customerId() != null
                ? customerService.byId(CurrentUser.customerId())
                : customerService.findOrCreate(d.customerPhone(), d.customerName());
        checkNoShowLimit(d, customer);
        CustomerAddress address = d.type() == OrderType.DELIVERY
                ? customerService.resolveAddress(customer, d.addressId(), d.delivery()) : null;
        // phí ship theo khu vực (tỉnh / phường) của địa chỉ thật sự giao tới
        DeliveryFeeService.Rule rule = address == null ? null : deliveryFeeService.rule(address.getAddress(), customer.getId(), address.getLat(), address.getLng());

        var quote = pricingService.quote(d.lines(), d.type(), phoneOfCurrentCustomer(d.customerPhone()), d.voucherCode(), now,
                rule == null ? null : rule.fee());
        if (!quote.unavailable().isEmpty()) {
            throw new BadRequestException("Món đã hết: " + String.join(", ", quote.unavailable()));
        }
        if (quote.voucherMessage() != null) throw new BadRequestException(quote.voucherMessage());

        Order order = Order.builder()
                .orderCode(newOrderCode())
                .dailyNo(orderNumberService.next(now.toLocalDate()))
                .customer(customer)
                .table(d.table())
                .cart(d.cart())
                .promotion(quote.appliedPromotion())
                .orderType(d.type())
                .channel(d.channel())
                .subtotal(quote.subtotal())
                .discountAmount(quote.discountAmount())
                .voucherCode(quote.voucher() == null ? null : quote.voucher().getCode())
                .voucherDiscount(quote.voucherDiscount())
                .totalAmount(quote.total())
                .note(d.note())
                .pickupTime(d.pickupTime())
                .orderedAt(now)
                .build();
        for (var line : quote.lines()) {
            order.getItems().add(OrderItem.builder().order(order).coffee(line.coffee()).quantity(line.quantity())
                    .listPrice(line.coffee().getPrice().max(line.unitPrice()))
                    .unitPrice(line.unitPrice()).lineTotal(line.lineTotal()).note(line.note()).build());
            if (line.promoItem() != null) {
                line.promoItem().setSoldQuantity(line.promoItem().getSoldQuantity() + line.quantity());
            }
        }
        order = orderRepository.save(order);
        // giữ chỗ nguyên liệu ngay lúc đặt: không đủ số còn đặt được thì không tạo đơn; món hết thì tự "Hết món"
        stockService.reserve(order);
        if(d.cart()!=null) bundleCartService.saveSales(order.getId(),bundleCartService.purchases(d.cart()));
        else if(!d.purchases().isEmpty()) bundleCartService.saveSales(order.getId(),d.purchases());
        record(order, null, order.getStatus(), null);

        if (quote.voucher() != null) {
            quote.voucher().setStatus(VoucherStatus.USED);
            quote.voucher().setOrder(order);
        }

        // Cash is collected on hand-over. QR / online orders paid by QR, ATM or card go through VNPAY and stay
        // unpaid until its IPN confirms (OnlinePaymentService); at the counter the staff takes card / transfer on the spot.
        boolean freeOrder = quote.total().signum() == 0;
        boolean online = !freeOrder && d.channel() != OrderChannel.COUNTER && d.paymentMethod() != PaymentMethod.CASH;
        boolean paid = freeOrder || (!online && (d.paidNow() || d.paymentMethod() != PaymentMethod.CASH));
        Payment payment = paymentRepository.save(Payment.builder()
                .order(order).method(d.paymentMethod()).amount(quote.total())
                .status(paid ? PaymentStatus.PAID : PaymentStatus.PENDING)
                .paidAt(paid ? now : null)
                .build());
        order.getPayments().add(payment);

        if (address != null) {
            Shipment shipment = shipmentRepository.save(Shipment.builder()
                    .order(order).address(address).shippingFee(quote.shippingFee())
                    .distanceKm(rule == null ? null : rule.distanceKm())
                    .deliveryMinutes(rule == null ? null : rule.deliveryMinutes())
                    .zoneName(rule == null ? null : rule.label()).build());
            order.setShipment(shipment);
        }
        if (d.table() != null) d.table().setStatus(TableStatus.OCCUPIED);
        return order;
    }

    // ---- workflow --------------------------------------------------------

    @Transactional
    public OrderResponse confirm(Long id) {
        Order order = get(id);
        expect(order, OrderStatus.PENDING);
        if (order.getPayments().stream().anyMatch(p -> p.getStatus() == PaymentStatus.PENDING && OnlinePaymentService.isOnline(order, p))) {
            throw new BadRequestException("Khách chưa thanh toán online — chờ VNPAY xác nhận");
        }
        moveTo(order, OrderStatus.CONFIRMED, order.getPickupTime() == null ? null : "Hẹn giao " + order.getPickupTime());
        return publish(order);
    }

    @Transactional
    public OrderResponse reject(Long id, String reason) {
        Order order = get(id);
        expect(order, OrderStatus.PENDING);
        close(order, OrderStatus.REJECTED, reason);
        return publish(order);
    }

    /** Cancel by staff (before the drinks are made). */
    @Transactional
    public OrderResponse cancel(Long id, String reason) {
        Order order = get(id);
        expect(order, OrderStatus.PENDING, OrderStatus.CONFIRMED);
        close(order, OrderStatus.CANCELLED, reason);
        return publish(order);
    }

    /** Cancel by the customer from the tracking page – only while the shop has not confirmed it. */
    @Transactional
    public OrderResponse cancelByCustomer(String code, String reason) {
        Order order = getByCode(code);
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new BadRequestException("Đơn đã được cửa hàng xác nhận, vui lòng liên hệ nhân viên để hủy");
        }
        close(order, OrderStatus.CANCELLED, reason);
        return publish(order);
    }

    /** Job: a QR / online order whose VNPAY link expired unpaid is cancelled (the drinks were never started). */
    @Transactional
    public void cancelUnpaidOnline(Long id) {
        Order order = get(id);
        if (order.getStatus() != OrderStatus.PENDING) return;
        boolean unpaid = order.getPayments().stream().anyMatch(p -> p.getStatus() == PaymentStatus.PENDING && OnlinePaymentService.isOnline(order, p));
        if (!unpaid) return;
        close(order, OrderStatus.CANCELLED, "Quá hạn thanh toán online");
        publish(order);
    }

    /** Chờ pha chế → đang pha: trừ nguyên liệu lúc này. */
    @Transactional
    public OrderResponse startPreparing(Long id) {
        Order order = get(id);
        expect(order, OrderStatus.CONFIRMED);
        stockService.deduct(order);
        moveTo(order, OrderStatus.PREPARING, null);
        return publish(order);
    }

    @Transactional
    public OrderResponse markReady(Long id) {
        Order order = get(id);
        expect(order, OrderStatus.PREPARING);
        moveTo(order, OrderStatus.READY, null);
        return publish(order);
    }

    /** Quán tự giao: nhân viên mang đơn đã pha xong đi giao. */
    @Transactional
    public OrderResponse dispatch(Long id) {
        return dispatch(id, null);
    }

    /** {@code shipperId}: người giao chọn lúc bấm "Mang đi giao" (null = giữ người đã phân công, chưa có thì người bấm). */
    @Transactional
    public OrderResponse dispatch(Long id, Long shipperId) {
        Order order = get(id);
        expect(order, OrderStatus.READY);
        if (order.getOrderType() != OrderType.DELIVERY) throw new BadRequestException("Chỉ đơn giao hàng mới đi giao");
        Shipment shipment = order.getShipment();
        if (shipperId != null && (shipment.getShipper() == null || !shipperId.equals(shipment.getShipper().getId()))) {
            Staff staff = staffService.get(shipperId);
            if (staff.getWorkStatus() != WorkStatus.ACTIVE) throw new BadRequestException(staff.getFullName() + " không còn làm việc");
            shipment.setShipper(staff);
            shipment.setAssignedAt(LocalDateTime.now());
        }
        if (shipment.getShipper() == null) { // chưa phân công: người bấm "bắt đầu giao" là người giao
            Staff me = staffService.current();
            if (me != null) {
                shipment.setShipper(me);
                shipment.setAssignedAt(LocalDateTime.now());
            }
        }
        shipment.setStatus(ShipmentStatus.DELIVERING);
        shipment.setPickedUpAt(LocalDateTime.now());
        shipmentEvent(shipment, ShipmentStatus.DELIVERING, shipment.getShipper() == null ? "Bắt đầu giao"
                : "Bắt đầu giao · " + shipment.getShipper().getFullName());
        moveTo(order, OrderStatus.DELIVERING, null);
        return publish(order);
    }

    private void shipmentEvent(Shipment s, ShipmentStatus status, String note) {
        shipmentEventRepository.save(ShipmentEvent.builder().shipment(s).source("STAFF").status(status).note(note)
                .createdBy(CurrentUser.username()).createdAt(LocalDateTime.now()).build());
    }

    @Transactional
    public OrderResponse complete(Long id) {
        Order order = get(id);
        if (order.getOrderType() == OrderType.DELIVERY) expect(order, OrderStatus.DELIVERING);
        else expect(order, OrderStatus.READY);
        completeInternal(order, true, null);
        return publish(order);
    }

    /** {@code collect}: false = job cuối ngày, không coi khoản chưa trả là đã thu */
    private void completeInternal(Order order, boolean collect, String note) {
        LocalDateTime now = LocalDateTime.now();
        // "thu tiền nếu chưa thanh toán": hand-over means cash was collected — trừ khách ngồi bàn: phục vụ xong món
        // nhưng trả sau, giữ bàn tới khi thanh toán bàn (checkoutTable)
        boolean payLater = order.getTable() != null && order.getOrderType() == OrderType.DINE_IN;
        if (collect && !payLater) order.getPayments().stream().filter(p -> p.getStatus() == PaymentStatus.PENDING).forEach(p -> {
            p.setStatus(PaymentStatus.PAID);
            p.setPaidAt(now);
        });
        if (order.getShipment() != null && order.getShipment().getDeliveredAt() == null) {
            order.getShipment().setStatus(ShipmentStatus.DELIVERED);
            order.getShipment().setDeliveredAt(now);
            shipmentEvent(order.getShipment(), ShipmentStatus.DELIVERED, "Đã giao");
        }
        moveTo(order, OrderStatus.COMPLETED, note);
        Customer customer = order.getCustomer();
        if (customer != null) {
            int points = order.getTotalAmount().divide(vndPerPoint, 0, RoundingMode.FLOOR).intValue();
            if (points > 0) {
                customer.setLoyaltyPoints(customer.getLoyaltyPoints() + points);
                loyaltyRepository.save(LoyaltyPointHistory.builder().customer(customer).order(order)
                        .pointsChange(points).reason("Hoàn tất đơn " + order.getOrderCode()).build());
            }
        }
        releaseTable(order);
        invoiceService.queueFor(order); // hóa đơn điện tử từ máy tính tiền: every completed order
    }

    // ---- cuối ngày ------------------------------------------------------

    /** đơn còn mở cần kết thúc khi chốt ngày (đặt trước {@code before}, không hẹn sang sau) */
    @Transactional(readOnly = true)
    public List<Long> openBefore(LocalDateTime before) {
        return orderRepository.findOpenBefore(before, ACTIVE);
    }

    /**
     * Job cuối ngày, từng đơn một: chưa pha (chờ xác nhận / chờ pha) → tự hủy (đã trả online thì hoàn tiền như hủy tay);
     * đã pha (đang pha / pha xong / đang giao, hoặc tại bàn đã phục vụ): đã thu đủ → hoàn tất; còn khoản chưa thu →
     * "Khách bùng" (khoản đó "không thu được", không tính doanh thu, nguyên liệu ghi hao hụt, bàn trống lại).
     */
    @Transactional
    public void autoCloseAtEndOfDay(Long id) {
        Order order = get(id);
        if (order.getStatus() == OrderStatus.PENDING || order.getStatus() == OrderStatus.CONFIRMED) {
            // không tự hoàn: tiền mặt không trừ vào ca đang mở, khoản đã trả chuyển "chờ hoàn tiền" để nhân viên xử lý
            close(order, OrderStatus.CANCELLED, "Tự hủy cuối ngày: đơn chưa được pha", false);
        } else if (order.getPayments().stream().anyMatch(p -> p.getStatus() == PaymentStatus.PENDING)) {
            // đã pha / đã phục vụ mà tới cuối ngày vẫn chưa thu được tiền → khách bùng: không tính doanh thu,
            // nguyên liệu đã dùng ghi hao hụt
            noShow(order, "Cuối ngày chưa thu được tiền");
        } else {
            if (ACTIVE.contains(order.getStatus())) completeInternal(order, false, "Tự kết thúc cuối ngày");
            releaseTable(order);
        }
        publish(order);
    }

    /**
     * Khách bùng: đồ đã pha (đang pha / pha xong / đang giao, hoặc tại bàn đã phục vụ mà chưa trả tiền) nhưng khách
     * không nhận / không trả. Khoản chưa thu → "không thu được" (không tính doanh thu); khoản đã trả trước vẫn là doanh
     * thu (muốn trả lại thì hoàn tiền như thường); nguyên liệu đã trừ không trả về lô mà ghi hao hụt.
     */
    @Transactional
    public OrderResponse markNoShow(Long id, String reason) {
        Order order = get(id);
        boolean servedUnpaid = order.getStatus() == OrderStatus.COMPLETED
                && order.getPayments().stream().anyMatch(p -> p.getStatus() == PaymentStatus.PENDING);
        if (!servedUnpaid) expect(order, OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.DELIVERING);
        noShow(order, reason.trim());
        return publish(order);
    }

    private void noShow(Order order, String reason) {
        boolean wasCompleted = order.getStatus() == OrderStatus.COMPLETED;
        order.setCancelReason(reason);
        moveTo(order, OrderStatus.NO_SHOW, reason);
        BigDecimal uncollected = BigDecimal.ZERO;
        for (Payment p : order.getPayments()) {
            if (p.getStatus() != PaymentStatus.PENDING) continue;
            onlinePaymentService.closePending(p);
            p.setStatus(PaymentStatus.FAILED);
            uncollected = uncollected.add(p.getAmount());
            record(order, OrderStatus.NO_SHOW, OrderStatus.NO_SHOW,
                    "Không thu được " + p.getAmount().stripTrailingZeros().toPlainString() + "đ");
        }
        // hóa đơn: đơn đã hoàn tất (đã lập hóa đơn) mà không thu được → điều chỉnh giảm phần không thu được;
        // khách đã trả trước đủ → vẫn lập hóa đơn cho khoản quán giữ lại
        if (wasCompleted && uncollected.signum() > 0) invoiceService.adjustForRefund(order, uncollected, "Khách không thanh toán");
        else invoiceService.queueFor(order);
        if (order.getShipment() != null && order.getShipment().getStatus() != ShipmentStatus.DELIVERED) {
            order.getShipment().setStatus(ShipmentStatus.FAILED);
        }
        stockService.waste(order, "Khách bùng: " + reason);
        releaseTable(order);
    }

    /** số đơn khách đã bùng (0 nếu không biết khách) */
    @Transactional(readOnly = true)
    public long noShowCount(Long customerId) {
        return customerId == null ? 0 : orderRepository.countByCustomerIdAndStatus(customerId, OrderStatus.NO_SHOW);
    }

    /** khách tự đặt (QR / online) mà trả sau, đã bùng ≥ ngưỡng cài đặt → phải thanh toán online trước */
    private void checkNoShowLimit(Draft d, Customer customer) {
        if (d.channel() == OrderChannel.COUNTER || customer == null || d.paymentMethod() != PaymentMethod.CASH) return;
        int limit = deliveryFeeService.noShowLimit();
        if (limit <= 0) return;
        long n = noShowCount(customer.getId());
        if (n >= limit) {
            throw new BadRequestException("Số điện thoại này đã " + n + " lần đặt mà không nhận đơn — vui lòng thanh toán online trước khi đặt");
        }
    }

    /** ghi một dòng vào lịch sử đơn (không đổi trạng thái) */
    public void note(Order order, String text) {
        record(order, order.getStatus(), order.getStatus(), text);
    }

    /**
     * Hoàn {@code amount} cho đơn (sự cố): trừ dần vào các khoản đã thu. Kiểm tra đủ số có thể hoàn trước khi hoàn
     * khoản nào (hoàn qua cổng VNPAY không quay lại được).
     */
    @Transactional
    public void refundOrder(Order order, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw new BadRequestException("Nhập số tiền hoàn");
        List<Payment> paid = order.getPayments().stream()
                .filter(p -> p.getStatus() == PaymentStatus.PAID && p.getAmount().compareTo(p.getRefundAmount()) > 0).toList();
        BigDecimal refundable = paid.stream().map(p -> p.getAmount().subtract(p.getRefundAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (refundable.signum() == 0) {
            throw new BadRequestException("Đơn chưa thu tiền — không hoàn được, hãy đền bù bằng voucher");
        }
        if (amount.compareTo(refundable) > 0) {
            throw new BadRequestException("Đơn chỉ còn " + refundable.stripTrailingZeros().toPlainString() + "đ có thể hoàn");
        }
        BigDecimal left = amount;
        for (Payment p : paid) {
            if (left.signum() <= 0) break;
            BigDecimal q = p.getAmount().subtract(p.getRefundAmount()).min(left);
            refund(p.getId(), q);
            left = left.subtract(q);
        }
    }

    /** Cuối ngày: bàn còn "có khách" nhưng không còn đơn mở thì trống lại. Trả về số bàn đã trả. */
    @Transactional
    public int releaseIdleTables() {
        int n = 0;
        for (DiningTable t : tableService.all()) {
            if (t.getStatus() == TableStatus.OCCUPIED && orderRepository.findOpenAtTables(t.getId(), ACTIVE).isEmpty()) {
                t.setStatus(TableStatus.AVAILABLE);
                n++;
            }
        }
        if (n > 0) notificationService.notifyTablesChanged();
        return n;
    }

    // ---- payments --------------------------------------------------------

    /** Staff collects the pending (cash) payment. */
    @Transactional
    public OrderResponse collectPayment(Long id) {
        Order order = get(id);
        // đơn tại bàn đã phục vụ (COMPLETED) vẫn có thể còn khoản trả sau
        if (!ACTIVE.contains(order.getStatus()) && order.getStatus() != OrderStatus.COMPLETED) {
            throw new BadRequestException("Đơn đã đóng");
        }
        var pending = order.getPayments().stream().filter(p -> p.getStatus() == PaymentStatus.PENDING).toList();
        if (pending.isEmpty()) throw new BadRequestException("Đơn không có khoản cần thu");
        pending.forEach(p -> {
            p.setStatus(PaymentStatus.PAID);
            p.setPaidAt(LocalDateTime.now());
        });
        releaseTable(order);
        return publish(order);
    }

    // ---- bàn: sơ đồ bàn ở màn order tại quầy, khách ngồi bàn trả sau ------------------

    @Transactional(readOnly = true)
    public List<TableBoardResponse> tableBoard() {
        Map<Long, List<Order>> open = new HashMap<>();
        for (Order o : orderRepository.findOpenAtTables(null, ACTIVE)) {
            open.computeIfAbsent(o.getTable().getId(), k -> new ArrayList<>()).add(o);
        }
        return tableService.all().stream()
                .map(t -> TableBoardResponse.of(t, open.getOrDefault(t.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderResponse> openAtTable(Long tableId) {
        tableService.get(tableId);
        return orderRepository.findOpenAtTables(tableId, ACTIVE).stream().map(OrderResponse::from).toList();
    }

    /** Ô bàn theo mã QR dán trên bàn: nhân viên quét bằng điện thoại để xem / đổi trạng thái. */
    @Transactional(readOnly = true)
    public TableBoardResponse tableByQr(String qrCode) {
        DiningTable table = tableService.getByQr(qrCode);
        return TableBoardResponse.of(table, orderRepository.findOpenAtTables(table.getId(), ACTIVE));
    }

    /**
     * Nhân viên đổi trạng thái bàn bằng tay (trên sơ đồ bàn hoặc quét QR): có khách (khách vừa ngồi, chưa gọi món),
     * trống, tạm ngưng. Bàn còn đơn đang làm / chưa thu tiền thì không cho trả hay tạm ngưng — phải thanh toán bàn.
     */
    @Transactional
    public TableBoardResponse setTableStatus(Long tableId, TableStatus status) {
        if (status == null) throw new BadRequestException("Chọn trạng thái bàn");
        DiningTable table = tableService.get(tableId);
        List<Order> open = orderRepository.findOpenAtTables(tableId, ACTIVE);
        if (status != TableStatus.OCCUPIED && !open.isEmpty()) {
            throw new BadRequestException("Bàn " + table.getTableNo() + " còn " + open.size()
                    + " đơn chưa thanh toán — thanh toán bàn trước");
        }
        table.setStatus(status);
        notificationService.notifyTablesChanged();
        return TableBoardResponse.of(table, open);
    }

    /**
     * Thanh toán bàn: thu mọi khoản còn nợ của các đơn đang mở trên bàn bằng {@code method}, đơn đang pha / chờ giao
     * coi như đã phục vụ xong (hoàn tất), rồi mở lại bàn. Đơn khách tự gọi qua QR chưa được nhận pha phải nhận hoặc
     * hủy trước.
     */
    @Transactional
    public List<OrderResponse> checkoutTable(Long tableId, PaymentMethod method) {
        DiningTable table = tableService.get(tableId);
        List<Order> open = orderRepository.findOpenAtTables(tableId, ACTIVE);
        List<String> waiting = open.stream()
                .filter(o -> o.getStatus() == OrderStatus.PENDING || o.getStatus() == OrderStatus.CONFIRMED)
                .map(Order::getOrderCode).toList();
        if (!waiting.isEmpty()) {
            throw new BadRequestException("Bàn còn đơn chưa nhận pha: " + String.join(", ", waiting)
                    + " — nhận hoặc hủy trước khi thanh toán");
        }
        LocalDateTime now = LocalDateTime.now();
        List<OrderResponse> result = new ArrayList<>();
        for (Order order : open) {
            for (Payment p : order.getPayments()) {
                if (p.getStatus() != PaymentStatus.PENDING) continue;
                onlinePaymentService.closePending(p); // link VNPAY khách chưa trả: hết hiệu lực, thu tại quầy
                if (method != null) p.setMethod(method);
                p.setStatus(PaymentStatus.PAID);
                p.setPaidAt(now);
            }
            if (ACTIVE.contains(order.getStatus())) completeInternal(order, true, null);
            result.add(publish(order));
        }
        table.setStatus(TableStatus.AVAILABLE);
        return result;
    }

    @Transactional
    public PaymentResponse refund(Long paymentId, BigDecimal amount) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thanh toán: " + paymentId));
        if (payment.getStatus() != PaymentStatus.PAID && payment.getStatus() != PaymentStatus.REFUNDED) {
            throw new BadRequestException("Chỉ hoàn tiền cho khoản đã thanh toán");
        }
        BigDecimal refunded = payment.getRefundAmount().add(amount);
        if (refunded.compareTo(payment.getAmount()) > 0) throw new BadRequestException("Số tiền hoàn vượt quá số đã thu");
        onlinePaymentService.refundIfOnline(payment, amount); // paid through VNPAY: the money goes back the same way
        if (payment.getMethod() == PaymentMethod.CASH) cashShiftService.recordCashRefund(payment.getOrder().getOrderCode(), amount);
        payment.setRefundAmount(refunded);
        if (refunded.compareTo(payment.getAmount()) == 0) payment.setStatus(PaymentStatus.REFUNDED);
        // money back on an invoiced order: hóa đơn điều chỉnh giảm
        if (payment.getOrder().getStatus() == OrderStatus.COMPLETED || payment.getOrder().getStatus() == OrderStatus.NO_SHOW) {
            invoiceService.adjustForRefund(payment.getOrder(), amount, "Hoàn tiền cho khách");
        }
        return PaymentResponse.from(payment);
    }

    // ---- helpers ---------------------------------------------------------

    /** Reject / cancel: refund what was paid, give back the voucher and the promotion quota, free the table. */
    private void close(Order order, OrderStatus status, String reason) {
        close(order, status, reason, true);
    }

    /** {@code autoRefund} false: khoản đã trả không hoàn ngay (không qua cổng, không trừ ca) mà chờ nhân viên hoàn tay */
    private void close(Order order, OrderStatus status, String reason, boolean autoRefund) {
        order.setCancelReason(reason);
        moveTo(order, status, reason);
        for (Payment p : order.getPayments()) {
            if (p.getStatus() == PaymentStatus.PAID) {
                BigDecimal back = p.getAmount().subtract(p.getRefundAmount());
                if (!autoRefund) {
                    if (back.signum() > 0) {
                        p.setStatus(PaymentStatus.REFUND_PENDING);
                        p.setRefundNote(reason + " — cần trả khách " + back.stripTrailingZeros().toPlainString() + "đ");
                    }
                    continue;
                }
                // trả online (VNPAY): hoàn qua cổng; cổng từ chối → "chờ hoàn tiền" để nhân viên chuyển khoản tay,
                // đơn vẫn được từ chối / hủy
                var r = onlinePaymentService.tryRefund(p, back);
                if (p.getMethod() == PaymentMethod.CASH && back.signum() > 0) cashShiftService.recordCashRefund(order.getOrderCode(), back);
                onlinePaymentService.settleRefund(p, back, r);
            } else if (p.getStatus() == PaymentStatus.PENDING) {
                onlinePaymentService.closePending(p);
                p.setStatus(PaymentStatus.FAILED);
            }
        }
        voucherDetailRepository.findByOrderId(order.getId()).forEach(v -> {
            v.setOrder(null);
            v.setStatus(statusAfterReturn(v));
        });
        for (OrderItem item : order.getItems()) {
            pricingService.findPromotionItemUsed(item.getCoffee(), item.getUnitPrice(), order.getOrderedAt())
                    .ifPresent(pi -> pi.setSoldQuantity(Math.max(0, pi.getSoldQuantity() - item.getQuantity())));
        }
        if (order.getShipment() != null) order.getShipment().setStatus(ShipmentStatus.FAILED);
        stockService.restore(order);
        releaseTable(order);
    }

    /** Voucher trả lại khi đơn bị hủy: loại voucher đã kết thúc / đang tạm dừng thì không thành dùng được ngay. */
    private static VoucherStatus statusAfterReturn(VoucherDetail v) {
        return switch (v.getVoucher().getStatus()) {
            case ENDED -> VoucherStatus.ENDED;
            case PAUSED -> VoucherStatus.UNISSUED;
            default -> VoucherStatus.ISSUED;
        };
    }

    private void releaseTable(Order order) {
        DiningTable table = order.getTable();
        if (table == null || table.getStatus() != TableStatus.OCCUPIED) return;
        // bàn còn đơn đang làm hoặc chưa thu tiền (kể cả đơn này) thì vẫn có khách
        if (orderRepository.findOpenAtTables(table.getId(), ACTIVE).isEmpty()) table.setStatus(TableStatus.AVAILABLE);
    }

    /** Logged-in customers use the phone of their own profile (vouchers are tied to it). */
    private String phoneOfCurrentCustomer(String typed) {
        Long id = CurrentUser.customerId();
        return id == null ? typed : customerService.byId(id).getPhone();
    }

    /** Combos picked by staff, resolved like a cart's (sold-out / inactive combos are rejected). */
    private List<BundleCartService.Purchase> counterBundles(List<BundleLineRequest> bundles) {
        if (bundles == null) return List.of();
        return bundles.stream().map(b -> bundleCartService.resolve(b.bundleId(), b.quantity(), List.of())).toList();
    }

    private List<PricingService.InputLine> withBundles(List<PricingService.InputLine> lines, List<BundleCartService.Purchase> purchases) {
        if (purchases.isEmpty() && lines.isEmpty()) throw new BadRequestException("Chưa chọn món");
        if (purchases.isEmpty()) return lines;
        List<PricingService.InputLine> all = new java.util.ArrayList<>(lines);
        purchases.forEach(p -> all.addAll(p.lines()));
        return all;
    }

    private List<PricingService.InputLine> toLines(List<CartItemRequest> items) {
        if (items == null) return List.of();
        return items.stream().map(i -> new PricingService.InputLine(coffeeService.get(i.coffeeId()), i.quantity(),
                i.note() == null || i.note().isBlank() ? null : i.note().trim())).toList();
    }

    private OrderResponse publish(Order order) {
        Staff actor = staffService.current();
        if (actor != null) order.setStaff(actor); // nhân viên thao tác gần nhất (không có phân công)
        OrderResponse response = OrderResponse.from(order);
        notificationService.notifyOrderChanged(response);
        return response;
    }

    /** Every status change goes through here so it is kept in order_status_history. */
    private void moveTo(Order order, OrderStatus to, String note) {
        OrderStatus from = order.getStatus();
        order.setStatus(to);
        record(order, from, to, note);
        customerNotificationService.onOrderStatus(order, to); // ZNS / SMS to the customer (QR / online orders)
    }

    private void record(Order order, OrderStatus from, OrderStatus to, String note) {
        statusHistoryRepository.save(OrderStatusHistory.builder().order(order).fromStatus(from).toStatus(to)
                .staff(staffService.current()).note(note).build());
    }

    private static void expect(Order order, OrderStatus... allowed) {
        for (OrderStatus s : allowed) if (order.getStatus() == s) return;
        throw new BadRequestException("Không thể thực hiện khi đơn đang ở trạng thái " + order.getStatus());
    }

    private String newOrderCode() {
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyMMdd"));
        String code;
        do {
            StringBuilder sb = new StringBuilder("CH").append(date);
            for (int i = 0; i < 4; i++) sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            code = sb.toString();
        } while (orderRepository.findByOrderCode(code).isPresent());
        return code;
    }

    Order get(Long id) {
        return orderRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn: " + id));
    }

    private Order getByCode(String code) {
        return orderRepository.findByOrderCode(code.trim().toUpperCase())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn: " + code));
    }
}
