package com.coffeeshop.service;

import com.coffeeshop.entity.Coffee;
import com.coffeeshop.entity.Material;
import com.coffeeshop.entity.MaterialBatch;
import com.coffeeshop.entity.MaterialBatchMovement;
import com.coffeeshop.entity.Order;
import com.coffeeshop.entity.OrderItem;
import com.coffeeshop.entity.Recipe;
import com.coffeeshop.entity.enums.CoffeeStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.repository.MaterialBatchMovementRepository;
import com.coffeeshop.repository.MaterialBatchRepository;
import com.coffeeshop.repository.RecipeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Số lượng nguyên liệu theo đơn, theo lô:
 * <ul>
 *   <li>đơn bắt đầu pha (xác nhận / đơn tại quầy) → trừ nguyên liệu theo công thức đang dùng × số ly,
 *       lấy từ lô đang tiêu hao trước, thiếu thì lấy tiếp các lô hạn gần nhất; lô đang tiêu hao hết thì
 *       tự chuyển sang lô kế tiếp. Mỗi lần trừ ghi lại (CONSUME) để hủy đơn trả đúng về lô đã lấy;</li>
 *   <li>đơn đã trừ mà bị hủy / từ chối → cộng lại vào đúng các lô đó (RESTORE);</li>
 *   <li>sau mỗi thay đổi số lượng hoặc công thức: món không đủ nguyên liệu cho 1 ly tự "Hết món",
 *       đủ lại thì tự mở bán (chỉ các món do hệ thống tự đánh hết — {@link Coffee#isAutoSoldOut()}).</li>
 * </ul>
 * {@link Material#getQuantity()} luôn = tổng còn lại các lô. Món chưa có công thức không bị theo dõi.
 */
@Service
@RequiredArgsConstructor
public class StockService {

    private final RecipeRepository recipeRepository;
    private final MaterialBatchRepository batchRepository;
    private final MaterialBatchMovementRepository movementRepository;

    /** Trừ nguyên liệu cho đơn; thiếu thì báo lỗi (cả giao dịch không được lưu). */
    @Transactional
    public void deduct(Order order) {
        if (order.isStockDeducted()) return;
        Map<Material, BigDecimal> need = need(order.getItems());
        List<String> missing = new ArrayList<>();
        need.forEach((m, q) -> {
            if (m.getQuantity().compareTo(q) < 0) {
                missing.add("%s (cần %s %s, còn %s)".formatted(m.getName(), plain(q), m.getUnit(), plain(m.getQuantity())));
            }
        });
        if (!missing.isEmpty()) throw new BadRequestException("Không đủ nguyên liệu: " + String.join("; ", missing));
        need.forEach((m, q) -> take(m, q, order.getId(), MaterialBatchMovement.CONSUME, null));
        order.setStockDeducted(true);
        refreshAvailability();
    }

    /** Cộng lại nguyên liệu đã trừ (đơn hủy / từ chối sau khi đã bắt đầu pha) vào đúng các lô đã lấy. */
    @Transactional
    public void restore(Order order) {
        if (!order.isStockDeducted()) return;
        List<MaterialBatchMovement> moves = order.getId() == null ? List.of() : movementRepository.findByOrder(order.getId());
        if (moves.isEmpty()) {
            // đơn trừ trước khi có lô: trả vào lô đang tiêu hao (hoặc lô hạn xa nhất) của nguyên liệu
            need(order.getItems()).forEach((m, q) -> putBackLegacy(m, q, order.getId()));
        } else {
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

    /** Tự "Hết món" / mở bán lại theo số lượng nguyên liệu hiện có. */
    @Transactional
    public void refreshAvailability() {
        for (Recipe recipe : recipeRepository.findAllActiveWithMaterials()) {
            Coffee coffee = recipe.getCoffee();
            boolean enough = recipe.getMaterials().stream()
                    .allMatch(rm -> rm.getMaterial().getQuantity().compareTo(rm.getQuantity()) >= 0);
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
        Map<Long, Recipe> recipes = recipeRepository.findAllActiveWithMaterials().stream()
                .collect(Collectors.toMap(r -> r.getCoffee().getId(), Function.identity(), (a, b) -> a));
        Map<Long, Material> byId = new HashMap<>();
        Map<Long, BigDecimal> total = new LinkedHashMap<>();
        for (OrderItem item : items) {
            Recipe recipe = recipes.get(item.getCoffee().getId());
            if (recipe == null) continue;
            for (var rm : recipe.getMaterials()) {
                byId.put(rm.getMaterial().getId(), rm.getMaterial());
                total.merge(rm.getMaterial().getId(), rm.getQuantity().multiply(BigDecimal.valueOf(item.getQuantity())), BigDecimal::add);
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
