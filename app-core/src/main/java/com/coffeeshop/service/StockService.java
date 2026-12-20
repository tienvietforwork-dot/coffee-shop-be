package com.coffeeshop.service;

import com.coffeeshop.entity.Coffee;
import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialBatch;
import com.coffeeshop.entity.MaterialBatchMovement;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.OrderItem;
import com.coffeeshop.entity.Recipe;
import com.coffeeshop.entity.enums.CoffeeStatus;
import com.coffeeshop.entity.enums.OrderStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.repository.MaterialBatchMovementRepository;
import com.coffeeshop.repository.MaterialBatchRepository;
import com.coffeeshop.repository.MaterialRepository;
import com.coffeeshop.repository.RecipeRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Số lượng nguyên liệu theo đơn, theo lô:
 * <ul>
 *   <li>khách đặt đơn → giữ chỗ ({@link #reserve}): chưa trừ lô, chỉ kiểm tra số còn đặt được
 *       = tồn − phần các đơn đang mở (chờ xác nhận / chờ pha, chưa trừ kho) đã giữ. Phần đã giữ tính lại từ chính
 *       các đơn đó mỗi lần cần ({@link #reserved}), nên đơn hủy / từ chối / quá hạn thanh toán tự nhả;</li>
 *   <li>đơn bắt đầu pha (chờ pha → đang pha / đơn tại quầy) → trừ nguyên liệu theo công thức đang dùng × số ly,
 *       lấy từ lô đang tiêu hao trước, thiếu thì lấy tiếp các lô hạn gần nhất; lô đang tiêu hao hết thì
 *       tự chuyển sang lô kế tiếp. Mỗi lần trừ ghi lại (CONSUME) để hủy đơn trả đúng về lô đã lấy;</li>
 *   <li>đơn đã trừ mà bị hủy / từ chối → cộng lại vào đúng các lô đó (RESTORE);</li>
 *   <li>sự cố: khách bùng (đồ đã pha) → phần đã trừ không trả về lô mà ghi hao hụt (WASTE); làm đổ / làm sai phải
 *       làm lại → trừ thêm nguyên liệu cho ly làm lại, ghi hao hụt (WASTE) gắn với đơn ({@link #waste}, {@link #remake});</li>
 *   <li>sau mỗi thay đổi số lượng, giữ chỗ hoặc công thức: món không đủ nguyên liệu còn đặt được cho 1 ly tự
 *       "Hết món", đủ lại thì tự mở bán (chỉ các món do hệ thống tự đánh hết — {@link Coffee#isAutoSoldOut()}).</li>
 * </ul>
 * {@link Material#getQuantity()} luôn = tổng còn lại các lô. Món chưa có công thức không bị theo dõi.
 * Mọi thay đổi số lượng khóa dòng nguyên liệu trước ({@link #lock}) để hai đơn đặt / pha cùng lúc không lấy trùng.
 */
@Service
@RequiredArgsConstructor
public class StockService {

    /** đơn còn giữ chỗ nguyên liệu (nếu chưa trừ kho) */
    public static final Set<OrderStatus> HOLDING = EnumSet.of(OrderStatus.PENDING, OrderStatus.CONFIRMED);

    private final RecipeRepository recipeRepository;
    private final MaterialRepository materialRepository;
    private final MaterialBatchRepository batchRepository;
    private final MaterialBatchMovementRepository movementRepository;
    private final EntityManager entityManager;

    /**
     * Khóa dòng các nguyên liệu (SELECT … FOR UPDATE, theo thứ tự id để không deadlock) và đọc lại số lượng mới nhất.
     * Giao dịch khác muốn giữ chỗ / trừ / cộng cùng nguyên liệu phải chờ giao dịch này xong.
     */
    public void lock(Collection<Material> materials) {
        materials.stream().distinct().sorted(Comparator.comparing(Material::getId))
                .forEach(m -> entityManager.refresh(m, LockModeType.PESSIMISTIC_WRITE));
    }

    /** materialId → số lượng các đơn đang mở đã giữ (bỏ qua đơn {@code excludeOrderId}, null = không bỏ). */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> reserved(Long excludeOrderId) {
        Map<Long, BigDecimal> out = new HashMap<>();
        for (Object[] row : materialRepository.reservedByOpenOrders(HOLDING, excludeOrderId == null ? -1L : excludeOrderId)) {
            out.put((Long) row[0], (BigDecimal) row[1]);
        }
        return out;
    }

    /**
     * Khách đặt đơn: giữ chỗ nguyên liệu. Không đủ số còn đặt được (tồn − phần các đơn mở khác đã giữ) thì báo lỗi,
     * cả giao dịch tạo đơn không được lưu. Đơn phải đã lưu (có id) để không tự trừ phần của chính nó.
     */
    @Transactional
    public void reserve(Order order) {
        Map<Material, BigDecimal> need = need(order.getItems());
        lock(need.keySet());
        Map<Long, BigDecimal> held = reserved(order.getId());
        List<String> missing = new ArrayList<>();
        need.forEach((m, q) -> {
            BigDecimal available = m.getQuantity().subtract(held.getOrDefault(m.getId(), BigDecimal.ZERO)).max(BigDecimal.ZERO);
            if (available.compareTo(q) < 0) {
                missing.add("%s (cần %s %s, còn đặt được %s)".formatted(m.getName(), plain(q), m.getUnit(), plain(available)));
            }
        });
        if (!missing.isEmpty()) throw new BadRequestException("Không đủ nguyên liệu: " + String.join("; ", missing));
        refreshAvailability();
    }

    /** Trừ nguyên liệu cho đơn; thiếu thì báo lỗi (cả giao dịch không được lưu). */
    @Transactional
    public void deduct(Order order) {
        if (order.isStockDeducted()) return;
        Map<Material, BigDecimal> need = need(order.getItems());
        lock(need.keySet());
        requireAvailable(need);
        need.forEach((m, q) -> take(m, q, order.getId(), MaterialBatchMovement.CONSUME, null));
        order.setStockDeducted(true);
        refreshAvailability();
    }

    /** Check the full requested order, including every expanded combo component, before guest checkout saves it. */
    @Transactional(readOnly = true)
    public void validateAvailable(List<PricingService.InputLine> lines) {
        requireAvailable(needLines(lines));
    }

    private void requireAvailable(Map<Material, BigDecimal> need) {
        List<String> missing = new ArrayList<>();
        need.forEach((m, q) -> {
            if (m.getQuantity().compareTo(q) < 0) {
                missing.add("%s (cần %s %s, còn %s)".formatted(m.getName(), plain(q), m.getUnit(), plain(m.getQuantity())));
            }
        });
        if (!missing.isEmpty()) throw new BadRequestException("Không đủ nguyên liệu: " + String.join("; ", missing));
    }

    /** Khách bùng: nguyên liệu đã trừ cho đơn không trả về lô mà ghi thành hao hụt (CONSUME → WASTE, tồn không đổi). */
    @Transactional
    public void waste(Order order, String note) {
        if (!order.isStockDeducted() || order.getId() == null) {
            refreshAvailability();
            return;
        }
        String n = note == null ? null : note.length() > 255 ? note.substring(0, 255) : note;
        for (MaterialBatchMovement mv : movementRepository.findByOrder(order.getId())) {
            if (MaterialBatchMovement.CONSUME.equals(mv.getKind())) {
                mv.setKind(MaterialBatchMovement.WASTE);
                mv.setNote(n);
            }
        }
        refreshAvailability();
    }

    /**
     * Làm lại món do sự cố (đổ, làm sai…): trừ thêm nguyên liệu theo công thức đang dùng × số ly làm lại, theo lô như
     * khi pha; ghi hao hụt (WASTE) gắn với đơn. {@code lines}: các dòng (món, số ly) — không lưu vào đơn.
     */
    @Transactional
    public void remake(Order order, List<OrderItem> lines, String note) {
        Map<Material, BigDecimal> need = need(lines);
        lock(need.keySet());
        List<String> missing = new ArrayList<>();
        need.forEach((m, q) -> {
            if (m.getQuantity().compareTo(q) < 0) {
                missing.add("%s (cần %s %s, còn %s)".formatted(m.getName(), plain(q), m.getUnit(), plain(m.getQuantity())));
            }
        });
        if (!missing.isEmpty()) throw new BadRequestException("Không đủ nguyên liệu để làm lại: " + String.join("; ", missing));
        String n = note == null ? null : note.length() > 255 ? note.substring(0, 255) : note;
        need.forEach((m, q) -> take(m, q, order.getId(), MaterialBatchMovement.WASTE, n));
        refreshAvailability();
    }

    /**
     * Đơn bị hủy / từ chối: đã trừ kho (đã bắt đầu pha) → cộng lại vào đúng các lô đã lấy; chưa trừ thì chỉ là
     * nhả giữ chỗ (đơn đã hết "mở") → tính lại món nào mở bán lại được.
     */
    @Transactional
    public void restore(Order order) {
        if (!order.isStockDeducted()) {
            refreshAvailability();
            return;
        }
        List<MaterialBatchMovement> moves = order.getId() == null ? List.of() : movementRepository.findByOrder(order.getId());
        if (moves.isEmpty()) {
            // đơn trừ trước khi có lô: trả vào lô đang tiêu hao (hoặc lô hạn xa nhất) của nguyên liệu
            Map<Material, BigDecimal> need = need(order.getItems());
            lock(need.keySet());
            need.forEach((m, q) -> putBackLegacy(m, q, order.getId()));
        } else {
            lock(moves.stream().map(mv -> mv.getBatch().getMaterial()).toList());
            Map<MaterialBatch, BigDecimal> net = new LinkedHashMap<>();
            for (MaterialBatchMovement mv : moves) {
                BigDecimal sign = switch (mv.getKind()) {
                    case MaterialBatchMovement.CONSUME -> BigDecimal.ONE;
                    case MaterialBatchMovement.RESTORE -> BigDecimal.ONE.negate();
                    default -> BigDecimal.ZERO;
                };
                net.merge(mv.getBatch(), mv.getQuantity().multiply(sign), BigDecimal::add);
            }
            net.forEach((b, q) -> {
                if (q.signum() > 0) putBack(b, q, order.getId());
            });
        }
        order.setStockDeducted(false);
        refreshAvailability();
    }

    /**
     * Trừ {@code quantity} của nguyên liệu: lô đang tiêu hao trước, rồi các lô còn hàng hạn gần nhất.
     * Người gọi đã kiểm tra đủ hàng. Lô đang tiêu hao hết thì tự chọn lô kế tiếp (hạn gần nhất còn hàng).
     */
    void take(Material material, BigDecimal quantity, Long orderId, String kind, String note) {
        List<MaterialBatch> batches = new ArrayList<>(batchRepository.findInStock(material.getId()));
        MaterialBatch consuming = material.getConsumingBatch();
        if (consuming != null) {
            Long cid = consuming.getId();
            batches.stream().filter(b -> b.getId().equals(cid)).findFirst().ifPresent(b -> {
                batches.remove(b);
                batches.add(0, b);
            });
        }
        BigDecimal left = quantity;
        for (MaterialBatch b : batches) {
            if (left.signum() <= 0) break;
            BigDecimal q = b.getRemaining().min(left);
            if (q.signum() <= 0) continue;
            b.setRemaining(b.getRemaining().subtract(q));
            left = left.subtract(q);
            movementRepository.save(MaterialBatchMovement.builder().batch(b).orderId(orderId).kind(kind).quantity(q).note(note).build());
        }
        if (left.signum() > 0) {
            throw new BadRequestException("Không đủ nguyên liệu trong các lô: %s (thiếu %s %s)"
                    .formatted(material.getName(), plain(left), material.getUnit()));
        }
        material.setQuantity(material.getQuantity().subtract(quantity));
        advanceConsuming(material, batches);
    }

    /** Lô đang tiêu hao đã hết (hoặc chưa chọn) → chọn lô còn hàng có hạn gần nhất; không còn lô nào thì bỏ chọn. */
    void advanceConsuming(Material material, List<MaterialBatch> candidates) {
        MaterialBatch current = material.getConsumingBatch();
        if (current != null && current.getRemaining().signum() > 0) return;
        material.setConsumingBatch(candidates.stream()
                .filter(b -> b.getRemaining().signum() > 0)
                .min(MaterialBatchService.FEFO)
                .orElse(null));
    }

    private void putBack(MaterialBatch batch, BigDecimal quantity, Long orderId) {
        batch.setRemaining(batch.getRemaining().add(quantity));
        Material m = batch.getMaterial();
        m.setQuantity(m.getQuantity().add(quantity));
        movementRepository.save(MaterialBatchMovement.builder().batch(batch).orderId(orderId)
                .kind(MaterialBatchMovement.RESTORE).quantity(quantity).build());
        if (m.getConsumingBatch() == null) m.setConsumingBatch(batch);
    }

    private void putBackLegacy(Material m, BigDecimal quantity, Long orderId) {
        MaterialBatch target = m.getConsumingBatch();
        if (target == null) {
            target = batchRepository.findInStock(m.getId()).stream().reduce((a, b) -> b).orElse(null);
        }
        if (target == null) {
            target = batchRepository.save(MaterialBatch.builder().material(m)
                    .code("HL-" + (orderId == null ? System.currentTimeMillis() : orderId) + "-" + m.getId())
                    .quantity(quantity).remaining(BigDecimal.ZERO).receivedDate(LocalDate.now())
                    .note("Hoàn lại từ đơn hủy (chưa có hạn sử dụng)").build());
        }
        putBack(target, quantity, orderId);
    }

    /** Tự "Hết món" / mở bán lại theo số nguyên liệu còn đặt được (tồn − phần các đơn đang mở đã giữ). */
    @Transactional
    public void refreshAvailability() {
        Map<Long, BigDecimal> held = reserved(null);
        for (Recipe recipe : recipeRepository.findAllActiveWithMaterials()) {
            Coffee coffee = recipe.getCoffee();
            boolean enough = recipe.getMaterials().stream()
                    .allMatch(rm -> rm.getMaterial().getQuantity()
                            .subtract(held.getOrDefault(rm.getMaterial().getId(), BigDecimal.ZERO))
                            .compareTo(rm.getQuantity()) >= 0);
            if (!enough && coffee.getStatus() == CoffeeStatus.AVAILABLE) {
                coffee.setStatus(CoffeeStatus.SOLD_OUT);
                coffee.setAutoSoldOut(true);
            } else if (enough && coffee.getStatus() == CoffeeStatus.SOLD_OUT && coffee.isAutoSoldOut()) {
                coffee.setStatus(CoffeeStatus.AVAILABLE);
                coffee.setAutoSoldOut(false);
            }
        }
    }

    /** Tổng nguyên liệu cần cho các dòng đơn, theo công thức đang dùng. */
    private Map<Material, BigDecimal> need(List<OrderItem> items) {
        List<PricingService.InputLine> lines = items.stream()
                .map(item -> new PricingService.InputLine(item.getCoffee(), item.getQuantity(), item.getNote()))
                .toList();
        return needLines(lines);
    }

    private Map<Material, BigDecimal> needLines(List<PricingService.InputLine> lines) {
        if (lines == null || lines.isEmpty()) return Map.of();
        Map<Long, Recipe> recipes = recipeRepository.findAllActiveWithMaterials().stream()
                .collect(Collectors.toMap(r -> r.getCoffee().getId(), Function.identity(), (a, b) -> a));
        Map<Long, Material> byId = new HashMap<>();
        Map<Long, BigDecimal> total = new LinkedHashMap<>();
        for (PricingService.InputLine line : lines) {
            Recipe recipe = recipes.get(line.coffee().getId());
            if (recipe == null) continue;
            for (var rm : recipe.getMaterials()) {
                byId.put(rm.getMaterial().getId(), rm.getMaterial());
                total.merge(rm.getMaterial().getId(), rm.getQuantity().multiply(BigDecimal.valueOf(line.quantity())), BigDecimal::add);
            }
        }
        Map<Material, BigDecimal> out = new LinkedHashMap<>();
        total.forEach((id, q) -> out.put(byId.get(id), q));
        return out;
    }

    static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
