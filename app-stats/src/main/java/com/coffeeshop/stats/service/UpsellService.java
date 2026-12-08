
package com.coffeeshop.stats.service;

import com.coffeeshop.stats.entity.*;
import com.coffeeshop.stats.entity.enums.CategoryProductType;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.repository.*;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class UpsellService {

    private final UpsellRuleRepository rules;
    private final UpsellEventRepository events;
    private final CoffeeRepository coffees;
    private final JdbcTemplate jdbc;

    /** The manager curates a taste-matched recommendation between two sellable coffees. */
    private boolean isVerifiedVariant(Long baseId, Long variantId, String type) {
        if (baseId == null || variantId == null || type == null
                || baseId.equals(variantId) || !"PREMIUM_VERSION".equals(type)) return false;
        Coffee base = coffees.findById(baseId).orElse(null);
        Coffee variant = coffees.findById(variantId).orElse(null);
        if (!isSellableDrink(base) || !isSellableDrink(variant)) return false;
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM public.upsell_variant_links
                WHERE base_coffee_id = ? AND variant_coffee_id = ?
                  AND upgrade_type = ? AND enabled = true
                  AND EXISTS (
                      SELECT 1 FROM public.recipes r
                      WHERE r.coffee_id = public.upsell_variant_links.variant_coffee_id
                        AND r.is_active = true AND r.del_flag = false
                  )
                """, Integer.class, baseId, variantId, type);
        return count != null && count > 0;
    }

    private boolean isSellableDrink(Coffee coffee) {
        return coffee != null
                && coffee.getCategory() != null
                && coffee.getCategory().getProductType() == CategoryProductType.DRINK
                && coffee.getStatus() == CoffeeStatus.AVAILABLE
                && !coffee.isAutoSoldOut();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> compatible(Long anchorId, String type) {
        if (anchorId == null || !"PREMIUM_VERSION".equals(type)) {
            return List.of();
        }
        List<Map<String, Object>> candidates = jdbc.queryForList("""
                SELECT c.id AS "coffeeId", c.name AS "coffeeName", c.price,
                       l.experience_note AS "experienceNote"
                FROM public.upsell_variant_links l
                JOIN public.coffees c ON c.id = l.variant_coffee_id
                JOIN public.coffees base ON base.id = l.base_coffee_id
                JOIN public.categories variant_category ON variant_category.id = c.category_id
                JOIN public.categories base_category ON base_category.id = base.category_id
                WHERE l.base_coffee_id = ? AND l.upgrade_type = ? AND l.enabled = true
                  AND c.del_flag = false AND base.del_flag = false
                  AND c.status = 'AVAILABLE' AND c.auto_sold_out = false
                  AND base.status = 'AVAILABLE' AND base.auto_sold_out = false
                  AND variant_category.product_type = 'DRINK' AND base_category.product_type = 'DRINK'
                  AND variant_category.del_flag = false AND base_category.del_flag = false
                  AND c.id <> base.id
                ORDER BY c.price ASC, c.id ASC
                """, anchorId, type);
        return candidates;
    }

    /** Confirmation fields are retained for older clients; eligibility is checked from current menu/recipe data. */
    public record VariantInput(Long baseCoffeeId, Long variantCoffeeId,
                               String upgradeType, boolean recipeConfirmed,
                               boolean experienceConfirmed, String experienceNote) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> variants() {
        return jdbc.queryForList("""
                SELECT l.id, l.base_coffee_id AS "baseCoffeeId", b.name AS "baseName",
                       l.variant_coffee_id AS "variantCoffeeId", v.name AS "variantName",
                       l.upgrade_type AS "upgradeType", l.enabled,
                       l.experience_note AS "experienceNote",
                       b.price AS "basePrice", v.price AS "variantPrice"
                FROM public.upsell_variant_links l
                JOIN public.coffees b ON b.id=l.base_coffee_id
                JOIN public.coffees v ON v.id=l.variant_coffee_id
                ORDER BY l.id DESC
                """);
    }

    @Transactional
    public void registerVariant(VariantInput x) {
        if (x == null || x.baseCoffeeId() == null || x.variantCoffeeId() == null) {
            throw bad("Cần chọn sản phẩm khách đang xem và sản phẩm gợi ý");
        }
        if (x.baseCoffeeId().equals(x.variantCoffeeId())) throw bad("Sản phẩm gợi ý phải khác sản phẩm khách đang xem");
        if (!"PREMIUM_VERSION".equals(x.upgradeType())) {
            throw bad("Loại gợi ý sản phẩm không hợp lệ");
        }
        String experienceNote = x.experienceNote() == null ? "" : x.experienceNote().trim();
        if (experienceNote.length() > 500) {
            throw bad("Ghi chú không được vượt quá 500 ký tự");
        }
        Coffee base = coffee(x.baseCoffeeId());
        Coffee variant = coffee(x.variantCoffeeId());
        if (!isSellableDrink(base)) {
            throw bad("Sản phẩm khách đang xem phải là đồ uống đang bán và còn hàng");
        }
        if (!isSellableDrink(variant)) {
            throw bad("Sản phẩm gợi ý phải là đồ uống khác, đang bán và còn hàng");
        }
        if (variant.getStatus() != CoffeeStatus.AVAILABLE || variant.isAutoSoldOut()) {
            throw bad("Sản phẩm gợi ý hiện chưa sẵn sàng để bán");
        }
        Integer activeRecipeCount = jdbc.queryForObject("""
                SELECT count(*) FROM public.recipes
                WHERE coffee_id = ? AND is_active = true AND del_flag = false
                """, Integer.class, variant.getId());
        if (activeRecipeCount == null || activeRecipeCount == 0) {
            throw bad("Sản phẩm gợi ý phải có công thức đang áp dụng");
        }
        jdbc.update("""
                INSERT INTO public.upsell_variant_links
                (base_coffee_id, variant_coffee_id, upgrade_type, enabled, experience_note)
                VALUES (?, ?, ?, true, ?)
                ON CONFLICT (base_coffee_id, variant_coffee_id, upgrade_type)
                DO UPDATE SET enabled=true, experience_note=EXCLUDED.experience_note
                """, x.baseCoffeeId(), x.variantCoffeeId(), x.upgradeType(), experienceNote);
    }

    @Transactional
    public void deactivateVariant(long linkId) {
        int changed = jdbc.update("UPDATE public.upsell_variant_links SET enabled=false WHERE id=?", linkId);
        if (changed == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy liên kết gợi ý sản phẩm");
    }

    public record RuleInput(
            String name,
            Long anchorCoffeeId,
            Long upgradeCoffeeId,
            String upgradeType,
            int priority,
            BigDecimal minCartAmount,
            LocalDateTime startsAt,
            LocalDateTime endsAt
    ) {}

    public record EventInput(
            Long ruleId,
            String impressionId,
            String eventType
    ) {}

    private ResponseStatusException bad(String detail) {
        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                detail
        );
    }

    private Coffee coffee(Long id) {
        if (id == null) {
            throw bad("Thiếu mã sản phẩm");
        }

        return coffees.findById(id)
                .orElseThrow(() ->
                        bad("Sản phẩm không tồn tại: " + id)
                );
    }

    private UpsellRule rule(long id) {
        return rules.findById(id)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Không tìm thấy quy tắc"
                        )
                );
    }

    // Áp dụng thông tin tạo hoặc chỉnh sửa quy tắc
    private void apply(UpsellRule r, RuleInput x) {

        if (x == null
                || x.anchorCoffeeId() == null
                || x.upgradeCoffeeId() == null) {
            throw bad(
                    "Phải chọn sản phẩm khách đang xem và sản phẩm gợi ý"
            );
        }

        if (x.anchorCoffeeId().equals(
                x.upgradeCoffeeId())) {
            throw bad(
                    "Sản phẩm gợi ý phải khác sản phẩm khách đang xem"
            );
        }

        if (x.priority() < 0
                || x.priority() > 10000) {
            throw bad(
                    "Ưu tiên từ 0 đến 10000"
            );
        }

        if (x.startsAt() != null
                && x.endsAt() != null
                && !x.startsAt().isBefore(x.endsAt())) {
            throw bad(
                    "Thời gian không hợp lệ"
            );
        }

        String type = x.upgradeType() == null
                ? "PREMIUM_VERSION"
                : x.upgradeType();

        if (!"PREMIUM_VERSION".equals(type)) {
            throw bad(
                "Loại gợi ý sản phẩm không hợp lệ"
            );
        }

        boolean duplicatePair = r.getId() == null
                ? rules.existsByAnchorCoffee_IdAndUpgradeCoffee_IdAndUpgradeType(
                        x.anchorCoffeeId(), x.upgradeCoffeeId(), type)
                : rules.existsByAnchorCoffee_IdAndUpgradeCoffee_IdAndUpgradeTypeAndIdNot(
                        x.anchorCoffeeId(), x.upgradeCoffeeId(), type, r.getId());
        if (duplicatePair) {
            throw bad("Cặp sản phẩm này đã có quy tắc gợi ý. Hãy sửa quy tắc hiện có hoặc chọn sản phẩm khác.");
        }

        Coffee anchor = coffee(x.anchorCoffeeId());
        Coffee upgrade = coffee(x.upgradeCoffeeId());

        if (!isVerifiedVariant(anchor.getId(), upgrade.getId(), type)) {
            throw bad("Hai sản phẩm phải khác nhau và đang bán, còn hàng; sản phẩm gợi ý cần có công thức đang áp dụng.");
        }

        String name = x.name() == null
                || x.name().isBlank()
                ? "Gợi ý sản phẩm - " + anchor.getName()
                : x.name().trim();

        if (name.length() > 150) {
            throw bad(
                    "Tên quy tắc tối đa 150 ký tự"
            );
        }

        r.setName(name);
        r.setAnchorCoffee(anchor);
        r.setUpgradeCoffee(upgrade);
        r.setUpgradeType(type);
        r.setPriority(x.priority());

        // Keep the legacy database column/API field for compatibility, but no longer gate recommendations by cart value.
        r.setMinCartAmount(BigDecimal.ZERO);

        r.setStartsAt(x.startsAt());
        r.setEndsAt(x.endsAt());
        r.setUpdatedAt(LocalDateTime.now());
    }

    // Chuyển dữ liệu Entity sang response cho FE
    private Map<String, Object> output(UpsellRule r) {

        Map<String, Object> m = new LinkedHashMap<>();

        m.put("id", r.getId());
        m.put("name", r.getName());

        m.put(
                "anchorCoffeeId",
                r.getAnchorCoffee().getId()
        );

        m.put(
                "anchorName",
                r.getAnchorCoffee().getName()
        );

        m.put(
                "upgradeCoffeeId",
                r.getUpgradeCoffee().getId()
        );

        m.put(
                "upgradeName",
                r.getUpgradeCoffee().getName()
        );

        m.put(
                "upgradePrice",
                r.getUpgradeCoffee().getPrice()
        );

        m.put(
                "basePrice",
                r.getAnchorCoffee().getPrice()
        );

        m.put("upgradeType", r.getUpgradeType());
        List<Map<String, Object>> link = jdbc.queryForList("""
                SELECT experience_note AS "experienceNote"
                FROM public.upsell_variant_links
                WHERE base_coffee_id = ? AND variant_coffee_id = ?
                  AND upgrade_type = ? AND enabled = true
                LIMIT 1
                """, r.getAnchorCoffee().getId(), r.getUpgradeCoffee().getId(), r.getUpgradeType());
        m.put("experienceNote", link.isEmpty() ? null : link.get(0).get("experienceNote"));
        m.put("priority", r.getPriority());
        m.put("minCartAmount", r.getMinCartAmount());
        m.put("startsAt", r.getStartsAt());
        m.put("endsAt", r.getEndsAt());
        m.put("status", r.getStatus());
        m.put("compatible", isVerifiedVariant(r.getAnchorCoffee().getId(),
                r.getUpgradeCoffee().getId(), r.getUpgradeType()));

        m.put(
                "impressions",
                events.countByRuleIdAndEventType(
                        r.getId(),
                        "IMPRESSION"
                )
        );

        m.put(
                "accepts",
                events.countByRuleIdAndEventType(
                        r.getId(),
                        "ACCEPT"
                )
        );

        return m;
    }

    // Danh sách quy tắc
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        List<UpsellRule> all = rules.findAllByOrderByPriorityDescIdDesc();
        Set<Long> visibleRuleIds = new HashSet<>();
        all.stream()
                .filter(rule -> "ACTIVE".equals(rule.getStatus()))
                .map(rule -> rule.getAnchorCoffee().getId())
                .distinct()
                .forEach(anchorId -> suggest(anchorId).forEach(suggestion -> {
                    Object id = suggestion.get("id");
                    if (id instanceof Number number) visibleRuleIds.add(number.longValue());
                }));

        return all.stream().map(rule -> {
            Map<String, Object> result = output(rule);
            result.put("visibleNow", visibleRuleIds.contains(rule.getId()));
            return result;
        }).toList();
    }

    // Tạo quy tắc
    @Transactional
    public Map<String, Object> create(RuleInput x) {

        UpsellRule r = new UpsellRule();

        apply(r, x);

        return output(
                rules.saveAndFlush(r)
        );
    }

    // Chỉnh sửa quy tắc
    @Transactional
    public Map<String, Object> update(
            long id,
            RuleInput x
    ) {

        UpsellRule r = rule(id);

        if ("ACTIVE".equals(r.getStatus())) {
            throw bad(
                    "Tạm dừng trước khi sửa"
            );
        }

        apply(r, x);

        return output(
                rules.saveAndFlush(r)
        );
    }

    // Kích hoạt hoặc tạm dừng quy tắc
    @Transactional
    public Map<String, Object> status(
            long id,
            String status
    ) {

        UpsellRule r = rule(id);

        if (!Set.of(
                "DRAFT",
                "ACTIVE",
                "PAUSED"
        ).contains(status)) {
            throw bad(
                    "Trạng thái quy tắc không hợp lệ"
            );
        }

        if ("ACTIVE".equals(status)) {
            if (rules.existsByAnchorCoffee_IdAndUpgradeCoffee_IdAndUpgradeTypeAndIdNot(
                    r.getAnchorCoffee().getId(), r.getUpgradeCoffee().getId(), r.getUpgradeType(), r.getId())) {
                throw bad("Cặp sản phẩm này đã có quy tắc gợi ý khác. Hãy xử lý quy tắc bị trùng trước khi kích hoạt.");
            }
            if (!isVerifiedVariant(r.getAnchorCoffee().getId(),
                    r.getUpgradeCoffee().getId(), r.getUpgradeType())) {
                throw bad("Hai sản phẩm phải là đồ uống khác nhau, đang bán; sản phẩm gợi ý cần có công thức và liên kết gợi ý được bật.");
            }
        }

        r.setStatus(status);
        r.setUpdatedAt(LocalDateTime.now());

        return output(
                rules.saveAndFlush(r)
        );
    }

    // Xóa quy tắc
    @Transactional
    public void delete(long id) {

        UpsellRule r = rule(id);

        if ("ACTIVE".equals(r.getStatus())) {
            throw bad(
                    "Tạm dừng trước khi xóa"
            );
        }

        rules.delete(r);
    }

    // Trả danh sách sản phẩm gợi ý cho khách hàng
    @Transactional(readOnly = true)
    public List<Map<String, Object>> suggest(long anchorId) {

        List<Map<String, Object>> result =
                new ArrayList<>();

        Set<Long> seen = new HashSet<>();

        for (UpsellRule r : rules.eligible(anchorId, LocalDateTime.now())) {

            Coffee c = r.getUpgradeCoffee();
            if (!isVerifiedVariant(r.getAnchorCoffee().getId(), c.getId(), r.getUpgradeType())) continue;

            if (c.getStatus()
                    != CoffeeStatus.AVAILABLE
                    || c.isAutoSoldOut()
                    || !seen.add(c.getId())) {
                continue;
            }

            Map<String, Object> m = output(r);

            m.put("imageUrl", c.imageSrc());
            m.put(
                    "description",
                    c.getDescription()
            );

            result.add(m);

            if (result.size() == 4) {
                break;
            }
        }

        return result;
    }

    // Xem trước đề xuất
    @Transactional(readOnly = true)
    public List<Map<String, Object>> preview(long id) {
        UpsellRule r = rule(id);
        if (!isVerifiedVariant(r.getAnchorCoffee().getId(), r.getUpgradeCoffee().getId(), r.getUpgradeType())) return List.of();
        return List.of(output(r));
    }

    // =========================================
    // FIX SQLSTATE 23505:
    // GHI SỰ KIỆN UPSELL KHÔNG BỊ TRÙNG
    // =========================================
    @Transactional
    public void event(EventInput x) {

        // 1. Kiểm tra dữ liệu đầu vào
        if (x == null
                || x.ruleId() == null
                || x.eventType() == null) {
            throw bad(
                    "Thiếu thông tin sự kiện"
            );
        }

        // 2. Chỉ cho phép hai loại sự kiện
        if (!Set.of(
                "IMPRESSION",
                "ACCEPT"
        ).contains(x.eventType())) {
            throw bad(
                    "Loại sự kiện không hợp lệ"
            );
        }

        // 3. Kiểm tra UUID
        UUID uuid;

        try {
            uuid = UUID.fromString(
                    x.impressionId()
            );
        } catch (Exception e) {
            throw bad(
                    "impressionId phải là UUID"
            );
        }

        // 4. Kiểm tra quy tắc
        UpsellRule r = rule(x.ruleId());

        if (!"ACTIVE".equals(r.getStatus()) ||
                !isVerifiedVariant(r.getAnchorCoffee().getId(), r.getUpgradeCoffee().getId(), r.getUpgradeType())) {
            throw bad("Gợi ý chưa hoạt động hoặc sản phẩm không còn khả dụng");
        }

        // 5. Chống ghi trùng bằng PostgreSQL
        //
        // Trước đây:
        // exists() -> save()
        //
        // Hai request đồng thời có thể cùng
        // vượt qua exists() và gây SQLState 23505.
        //
        // Hiện tại:
        // INSERT ... ON CONFLICT DO NOTHING
        //
        // Database tự bỏ qua bản ghi trùng.
        events.insertIfAbsent(
                r.getId(),
                uuid,
                x.eventType()
        );
    }

    // Thống kê hiệu quả gợi ý sản phẩm
    @Transactional(readOnly = true)
    public Map<String, Object> analytics(long id) {

        UpsellRule r = rule(id);

        long views =
                events.countByRuleIdAndEventType(
                        r.getId(),
                        "IMPRESSION"
                );

        long accepted =
                events.countByRuleIdAndEventType(
                        r.getId(),
                        "ACCEPT"
                );

        return Map.of(
                "impressions", views,
                "accepts", accepted,
                "acceptRate",
                views == 0
                        ? 0d
                        : (double) accepted / views,
                "purchasesTracked", false,
                "note",
                "Lượt chọn chỉ ghi nhận khách chọn sản phẩm gợi ý, "
                        + "chưa xác nhận thanh toán thành công."
        );
    }
}
