package com.coffeeshop.stats.service;

import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.RecommendationRule;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.repository.CoffeeRepository;
import com.coffeeshop.stats.entity.repository.RecommendationEventRepository;
import com.coffeeshop.stats.entity.repository.RecommendationRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.*;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private static final Set<String> STRATEGIES = Set.of("MANUAL", "BEST_SELLER", "NEW_ARRIVAL", "SIMILAR", "BOUGHT_TOGETHER");
    private final RecommendationRuleRepository rules;
    private final RecommendationEventRepository events;
    private final CoffeeRepository coffees;
    private final JdbcTemplate jdbc;
    private final MerchandisingChangeHistoryService history;

    @Value("${app.recommendation.effectiveness.min-impressions:30}")
    private int minImpressions;
    @Value("${app.recommendation.effectiveness.min-conversion-rate:0.01}")
    private double minConversionRate;

    public record Input(String name, String type, Long anchorCoffeeId, Long targetCoffeeId, int priority,
                        String strategy, boolean abTestEnabled, String variantBStrategy, Long variantBCoffeeId,
                        Integer maxImpressionsPerVisitor, Integer exposureWindowHours, List<Long> excludedCoffeeIds,
                        List<Long> targetCoffeeIds) {}
    public record EventInput(Long ruleId, Long coffeeId, String impressionId, String eventType, String variant, String visitorId) {}

    private ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
    private RecommendationRule require(Long id) {
        return rules.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy quy tắc"));
    }
    private Coffee coffee(Long id) { return coffees.findById(id).orElseThrow(() -> bad("Không tìm thấy sản phẩm: " + id)); }

    private String strategy(String value) {
        String result = value == null || value.isBlank() ? "MANUAL" : value.trim().toUpperCase(Locale.ROOT);
        if (!STRATEGIES.contains(result)) throw bad("Chiến lược gợi ý không hợp lệ");
        return result;
    }

    private List<Long> inputTargets(Input input) {
        if (input.targetCoffeeIds() != null) return input.targetCoffeeIds();
        return input.targetCoffeeId() == null ? List.of() : List.of(input.targetCoffeeId());
    }

    private List<Long> manualTargets(RecommendationRule rule) {
        List<Long> ids = new ArrayList<>();
        if (rule.getTargetCoffee() != null) ids.add(rule.getTargetCoffee().getId());
        ids.addAll(rule.getAdditionalTargetCoffeeIds());
        return ids;
    }

    private void validate(Input input) { validate(input, null); }

    private void validate(Input input, Long selfId) {
        if (input == null || input.name() == null || input.name().isBlank() || input.name().length() > 150)
            throw bad("Tên quy tắc 1-150 ký tự");
        if (input.type() != null && !"PRODUCT".equals(input.type())) throw bad("Loại gợi ý không hợp lệ");
        if (input.anchorCoffeeId() == null) throw bad("Chọn sản phẩm gốc");
        if (input.priority() < 0 || input.priority() > 10000) throw bad("Độ ưu tiên 0-10000");
        if (input.maxImpressionsPerVisitor() != null && (input.maxImpressionsPerVisitor() < 1 || input.maxImpressionsPerVisitor() > 100)) throw bad("Tần suất gợi ý phải từ 1 đến 100 lần");
        if (input.exposureWindowHours() != null && (input.exposureWindowHours() < 1 || input.exposureWindowHours() > 720)) throw bad("Khoảng thời gian giới hạn phải từ 1 đến 720 giờ");
        List<Long> excluded = input.excludedCoffeeIds() == null ? new ArrayList<>() : new ArrayList<>(input.excludedCoffeeIds());
        if (excluded.size() > 200 || excluded.stream().anyMatch(Objects::isNull) || new HashSet<>(excluded).size() != excluded.size()) throw bad("Danh sách loại trừ tối đa 200 sản phẩm, không trùng lặp");
        if (excluded.contains(input.anchorCoffeeId()) || inputTargets(input).stream().anyMatch(excluded::contains) || excluded.contains(input.variantBCoffeeId())) throw bad("Sản phẩm gốc hoặc sản phẩm chỉ định không được nằm trong danh sách loại trừ");
        excluded.forEach(this::coffee);
        String a = strategy(input.strategy());
        requireAvailableCoffee(coffee(input.anchorCoffeeId()));
        if ("MANUAL".equals(a)) {
            List<Long> targets = inputTargets(input);
            if (targets.isEmpty() || targets.size() > 12 || targets.stream().anyMatch(Objects::isNull)
                    || new HashSet<>(targets).size() != targets.size() || targets.contains(input.anchorCoffeeId()))
                throw bad("Chọn từ 1 đến 12 món gợi ý khác món đang xem, không trùng lặp");
            targets.forEach(id -> requireAvailableCoffee(coffee(id)));
        }
        if (input.abTestEnabled()) {
            String b = strategy(input.variantBStrategy() == null ? a : input.variantBStrategy());
            if (b.equals(a) && !"MANUAL".equals(a)) throw bad("Chọn chiến lược khác nhau cho nhánh A và B");
            if ("MANUAL".equals(b)) {
                if (input.variantBCoffeeId() == null || input.variantBCoffeeId().equals(input.anchorCoffeeId())) throw bad("Chọn sản phẩm cho nhánh B");
                if ("MANUAL".equals(a) && inputTargets(input).contains(input.variantBCoffeeId())) throw bad("Hai nhánh cần khác sản phẩm để so sánh");
                requireAvailableCoffee(coffee(input.variantBCoffeeId()));
            }
        }
        // Checked last so input errors (e.g. A/B branches on the same coffee) are reported first.
        if ("MANUAL".equals(a)) {
            Set<Long> targets = new HashSet<>(inputTargets(input));
            boolean duplicate = rules.findAllByOrderByPriorityDescIdDesc().stream()
                    .filter(r -> !Objects.equals(r.getId(), selfId) && "MANUAL".equals(r.getStrategy())
                            && r.getAnchorCoffee().getId().equals(input.anchorCoffeeId()))
                    .anyMatch(r -> manualTargets(r).stream().anyMatch(targets::contains));
            if (duplicate) throw new ResponseStatusException(HttpStatus.CONFLICT, "Một sản phẩm đã có quy tắc gợi ý cho món đang xem");
        }
    }

    private void requireAvailableCoffee(Coffee coffee) {
        if (coffee.getStatus() == CoffeeStatus.AVAILABLE && !coffee.isAutoSoldOut()) return;
        String reason = coffee.getStatus() == CoffeeStatus.HIDDEN ? "đang ẩn" : coffee.getStatus() == CoffeeStatus.DISCONTINUED ? "đã ngừng bán" : "đã hết hàng hoặc nguyên liệu";
        throw bad(coffee.getName() + " " + reason + ", không thể chọn cho gợi ý sản phẩm");
    }

    private void apply(RecommendationRule rule, Input input) {
        rule.setName(input.name().trim());
        rule.setType("PRODUCT");
        rule.setAnchorCoffee(coffee(input.anchorCoffeeId()));
        rule.setStrategy(strategy(input.strategy()));
        List<Long> targets = inputTargets(input);
        rule.setTargetCoffee(targets.isEmpty() ? null : coffee(targets.get(0)));
        rule.setAdditionalTargetCoffeeIds(new LinkedHashSet<>(targets.stream().skip(1).toList()));
        rule.setAbTestEnabled(input.abTestEnabled());
        rule.setVariantBStrategy(strategy(input.variantBStrategy() == null ? rule.getStrategy() : input.variantBStrategy()));
        rule.setVariantBCoffee(input.variantBCoffeeId() == null ? null : coffee(input.variantBCoffeeId()));
        rule.setPriority(input.priority());
        rule.setMaxImpressionsPerVisitor(input.maxImpressionsPerVisitor() == null ? 3 : input.maxImpressionsPerVisitor());
        rule.setExposureWindowHours(input.exposureWindowHours() == null ? 24 : input.exposureWindowHours());
        rule.setExcludedCoffeeIds(new LinkedHashSet<>(input.excludedCoffeeIds() == null ? List.of() : input.excludedCoffeeIds()));
        rule.setUpdatedAt(LocalDateTime.now());
    }

    private Map<String, Object> purchaseMetrics(Long ruleId) {
        return jdbc.queryForMap("""
                SELECT COUNT(DISTINCT o.id)::bigint AS orders,
                       COALESCE(SUM(oi.quantity),0)::bigint AS units,
                       COALESCE(SUM(oi.line_total),0) AS revenue,
                       COUNT(DISTINCT a.impression_id)::bigint AS converted_impressions
                  FROM recommendation_order_attributions a
                  JOIN orders o ON o.id=a.order_id AND o.status='COMPLETED' AND o.del_flag=false
                  JOIN order_items oi ON oi.id=a.order_item_id AND oi.del_flag=false
                 WHERE a.rule_id=?
                """, ruleId);
    }

    private long countDistinctImpressions(Long ruleId, String eventType) {
        Long count = jdbc.queryForObject("SELECT COUNT(DISTINCT impression_id) FROM recommendation_events WHERE rule_id=? AND event_type=?",
                Long.class, ruleId, eventType);
        return count == null ? 0L : count;
    }

    private Map<String, Object> describe(RecommendationRule rule) {
        Map<String, Object> purchase = purchaseMetrics(rule.getId());
        long impressions = countDistinctImpressions(rule.getId(), "IMPRESSION");
        long clicks = countDistinctImpressions(rule.getId(), "CLICK");
        long converted = ((Number) purchase.get("converted_impressions")).longValue();
        double conversionRate = impressions == 0 ? 0d : (double) converted / impressions;
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", rule.getId()); map.put("name", rule.getName()); map.put("type", rule.getType());
        map.put("anchorCoffeeId", rule.getAnchorCoffee().getId()); map.put("anchorName", rule.getAnchorCoffee().getName());
        map.put("strategy", rule.getStrategy()); map.put("abTestEnabled", rule.isAbTestEnabled());
        map.put("variantBStrategy", rule.getVariantBStrategy());
        map.put("targetCoffeeId", rule.getTargetCoffee() == null ? null : rule.getTargetCoffee().getId());
        map.put("targetName", rule.getTargetCoffee() == null ? null : rule.getTargetCoffee().getName());
        map.put("targetCoffeeIds", manualTargets(rule));
        map.put("targetNames", manualTargets(rule).stream().map(id -> coffee(id).getName()).toList());
        map.put("variantBCoffeeId", rule.getVariantBCoffee() == null ? null : rule.getVariantBCoffee().getId());
        map.put("variantBCoffeeName", rule.getVariantBCoffee() == null ? null : rule.getVariantBCoffee().getName());
        map.put("priority", rule.getPriority()); map.put("status", rule.getStatus());
        map.put("maxImpressionsPerVisitor", rule.getMaxImpressionsPerVisitor());
        map.put("exposureWindowHours", rule.getExposureWindowHours());
        map.put("excludedCoffeeIds", rule.getExcludedCoffeeIds());
        map.put("impressions", impressions); map.put("clicks", clicks);
        map.put("addToCart", events.countByRuleIdAndEventType(rule.getId(), "ADD_TO_CART"));
        map.put("satisfied", events.countByRuleIdAndEventType(rule.getId(), "SATISFIED"));
        map.put("notSatisfied", events.countByRuleIdAndEventType(rule.getId(), "NOT_SATISFIED"));
        map.put("attributedOrders", purchase.get("orders")); map.put("attributedUnits", purchase.get("units"));
        map.put("attributedRevenue", purchase.get("revenue")); map.put("conversionRate", conversionRate);
        String effectiveness = impressions < minImpressions ? "INSUFFICIENT_DATA" : conversionRate < minConversionRate ? "REVIEW" : "HEALTHY";
        map.put("effectivenessStatus", effectiveness);
        map.put("effectivenessReason", switch (effectiveness) {
            case "INSUFFICIENT_DATA" -> "Chưa đủ " + minImpressions + " lượt hiển thị để đánh giá";
            case "REVIEW" -> "Tỷ lệ chuyển đổi thấp hơn ngưỡng " + String.format(Locale.ROOT, "%.1f%%", minConversionRate * 100);
            default -> "Tỷ lệ chuyển đổi đạt ngưỡng theo dõi";
        });
        return map;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        List<RecommendationRule> all = rules.findAllByOrderByPriorityDescIdDesc().stream().filter(r -> "PRODUCT".equals(r.getType())).toList();
        Set<Long> visible = new HashSet<>();
        String adminPreviewVisitor = "admin-preview-" + UUID.randomUUID();
        all.stream().filter(r -> "ACTIVE".equals(r.getStatus())).map(r -> r.getAnchorCoffee().getId()).distinct()
                .forEach(anchor -> recommend(anchor, 12, false, adminPreviewVisitor).forEach(item -> visible.add(((Number) item.get("ruleId")).longValue())));
        return all.stream().map(r -> { Map<String, Object> value = describe(r); value.put("visibleNow", visible.contains(r.getId())); return value; }).toList();
    }

    @Transactional
    public Map<String, Object> create(Input input) {
        validate(input); RecommendationRule rule = new RecommendationRule(); apply(rule, input); rule = rules.saveAndFlush(rule);
        history.record("RECOMMENDATION", rule.getId(), "CREATE", null, snapshot(rule), "Tạo quy tắc gợi ý"); return describe(rule);
    }
    @Transactional
    public Map<String, Object> update(Long id, Input input) {
        RecommendationRule rule = require(id); if ("ACTIVE".equals(rule.getStatus())) throw bad("Tạm dừng quy tắc trước khi sửa");
        Map<String, Object> before = snapshot(rule); validate(input, id); apply(rule, input); rules.flush();
        history.record("RECOMMENDATION", id, "UPDATE", before, snapshot(rule), "Sửa quy tắc gợi ý"); return describe(rule);
    }
    @Transactional
    public Map<String, Object> status(Long id, String status) {
        if (!List.of("ACTIVE", "PAUSED").contains(status)) throw bad("Trạng thái không hợp lệ");
        RecommendationRule rule = require(id);
        if ("ACTIVE".equals(status)) {
            requireAvailableCoffee(rule.getAnchorCoffee());
            if ("MANUAL".equals(rule.getStrategy())) {
                List<Long> targets = manualTargets(rule);
                if (targets.isEmpty()) throw bad("Chọn sản phẩm gợi ý trước khi kích hoạt");
                targets.forEach(target -> requireAvailableCoffee(coffee(target)));
            }
            if (rule.isAbTestEnabled() && "MANUAL".equals(rule.getVariantBStrategy())) requireAvailableCoffee(rule.getVariantBCoffee());
        }
        Map<String, Object> before = snapshot(rule); rule.setStatus(status); rule.setUpdatedAt(LocalDateTime.now()); rules.flush();
        history.record("RECOMMENDATION", id, "ACTIVE".equals(status) ? "ACTIVATE" : "PAUSE", before, snapshot(rule), "ACTIVE".equals(status) ? "Kích hoạt quy tắc gợi ý" : "Tạm dừng quy tắc gợi ý");
        return describe(rule);
    }
    @Transactional
    public void delete(Long id) {
        RecommendationRule rule = require(id); if ("ACTIVE".equals(rule.getStatus())) throw bad("Tạm dừng trước khi xóa");
        history.record("RECOMMENDATION", id, "DELETE", snapshot(rule), null, "Xóa quy tắc gợi ý"); rules.delete(rule);
    }

    private Map<String, Object> snapshot(RecommendationRule rule) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", rule.getName()); map.put("anchorCoffeeId", rule.getAnchorCoffee().getId());
        map.put("anchorName", rule.getAnchorCoffee().getName()); map.put("strategy", rule.getStrategy());
        map.put("targetCoffeeId", rule.getTargetCoffee() == null ? null : rule.getTargetCoffee().getId());
        map.put("targetName", rule.getTargetCoffee() == null ? null : rule.getTargetCoffee().getName());
        map.put("targetCoffeeIds", manualTargets(rule));
        map.put("targetNames", manualTargets(rule).stream().map(id -> coffee(id).getName()).toList());
        map.put("abTestEnabled", rule.isAbTestEnabled()); map.put("variantBStrategy", rule.getVariantBStrategy());
        map.put("variantBCoffeeId", rule.getVariantBCoffee() == null ? null : rule.getVariantBCoffee().getId());
        map.put("variantBCoffeeName", rule.getVariantBCoffee() == null ? null : rule.getVariantBCoffee().getName());
        map.put("priority", rule.getPriority()); map.put("status", rule.getStatus());
        map.put("maxImpressionsPerVisitor", rule.getMaxImpressionsPerVisitor());
        map.put("exposureWindowHours", rule.getExposureWindowHours());
        map.put("excludedCoffeeIds", rule.getExcludedCoffeeIds());
        return map;
    }

    private List<Long> targetIds(RecommendationRule rule, String strategy, String variant) {
        if ("MANUAL".equals(strategy)) {
            if ("B".equals(variant) && rule.isAbTestEnabled()) {
                Coffee target = rule.getVariantBCoffee();
                return target == null ? List.of() : List.of(target.getId());
            }
            return manualTargets(rule);
        }
        Long anchorId = rule.getAnchorCoffee().getId();
        return switch (strategy) {
            case "BEST_SELLER" -> jdbc.query("""
                    SELECT c.id FROM coffees c LEFT JOIN order_items oi ON oi.coffee_id=c.id AND oi.del_flag=false
                    LEFT JOIN orders o ON o.id=oi.order_id AND o.status='COMPLETED' AND o.del_flag=false
                    WHERE c.del_flag=false AND c.status='AVAILABLE' AND c.auto_sold_out=false AND c.id<>?
                    GROUP BY c.id ORDER BY COALESCE(SUM(CASE WHEN o.id IS NOT NULL THEN oi.quantity ELSE 0 END),0) DESC,c.id LIMIT 8
                    """, (rs, n) -> rs.getLong(1), anchorId);
            case "NEW_ARRIVAL" -> jdbc.query("SELECT id FROM coffees WHERE del_flag=false AND status='AVAILABLE' AND auto_sold_out=false AND id<>? ORDER BY created_at DESC,id DESC LIMIT 8",
                    (rs, n) -> rs.getLong(1), anchorId);
            case "SIMILAR" -> jdbc.query("SELECT id FROM coffees WHERE del_flag=false AND status='AVAILABLE' AND auto_sold_out=false AND id<>? AND category_id=? ORDER BY ABS(price-?),id LIMIT 8",
                    (rs, n) -> rs.getLong(1), anchorId, rule.getAnchorCoffee().getCategory().getId(), rule.getAnchorCoffee().getPrice());
            case "BOUGHT_TOGETHER" -> jdbc.query("""
                    SELECT other.coffee_id FROM order_items anchor
                    JOIN orders o ON o.id=anchor.order_id AND o.status='COMPLETED' AND o.del_flag=false
                    JOIN order_items other ON other.order_id=o.id AND other.coffee_id<>anchor.coffee_id AND other.del_flag=false
                    JOIN coffees c ON c.id=other.coffee_id AND c.del_flag=false AND c.status='AVAILABLE' AND c.auto_sold_out=false
                    WHERE anchor.coffee_id=? AND anchor.del_flag=false
                    GROUP BY other.coffee_id ORDER BY COUNT(DISTINCT o.id) DESC,other.coffee_id LIMIT 8
                    """, (rs, n) -> rs.getLong(1), anchorId);
            default -> List.of();
        };
    }

    private Map<String, Object> suggestion(RecommendationRule rule, Coffee target, String variant, String strategy) {
        Map<String, Object> map = new LinkedHashMap<>(); map.put("ruleId", rule.getId()); map.put("coffeeId", target.getId());
        map.put("coffeeName", target.getName()); map.put("price", target.getPrice()); map.put("imageUrl", target.imageSrc());
        map.put("description", target.getDescription()); map.put("priority", rule.getPriority()); map.put("variant", variant);
        map.put("reason", switch (strategy) {
            case "BEST_SELLER" -> "Món bán chạy"; case "NEW_ARRIVAL" -> "Sản phẩm mới";
            case "SIMILAR" -> "Món cùng danh mục, giá tương tự"; case "BOUGHT_TOGETHER" -> "Thường được mua cùng món này";
            default -> "Được chỉ định cho sản phẩm đang xem";
        });
        return map;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recommend(Long anchorId, int limit, boolean preview) { return recommend(anchorId, limit, preview, "preview-a"); }
    @Transactional(readOnly = true)
    public List<Map<String, Object>> recommend(Long anchorId, int limit, boolean preview, String visitorId) {
        return recommend(anchorId, limit, preview, visitorId, Set.of());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> recommend(Long anchorId, int limit, boolean preview, String visitorId, Collection<Long> cartCoffeeIds) {
        if (anchorId == null) return List.of();
        Coffee anchor = coffee(anchorId); if (anchor.getStatus() != CoffeeStatus.AVAILABLE || anchor.isAutoSoldOut()) return List.of();
        int cap = Math.max(1, Math.min(limit, 12));
        List<Map<String, Object>> out = new ArrayList<>(); Set<Long> seen = new HashSet<>();
        Set<Long> excluded = new HashSet<>(cartCoffeeIds == null ? Set.of() : cartCoffeeIds);
        excluded.add(anchorId);
        Long customerId = preview ? null : currentCustomerId();
        if (customerId != null) excluded.addAll(jdbc.query("SELECT DISTINCT oi.coffee_id FROM order_items oi JOIN orders o ON o.id=oi.order_id WHERE o.customer_id=? AND o.status='COMPLETED' AND o.del_flag=false AND oi.del_flag=false", (rs,n)->rs.getLong(1), customerId));
        String safeVisitor = visitorId == null || visitorId.isBlank() ? null : visitorId.trim();
        if (safeVisitor != null && safeVisitor.length() > 100) safeVisitor = safeVisitor.substring(0, 100);
        if (!preview && safeVisitor != null) excluded.addAll(jdbc.query("SELECT DISTINCT a.coffee_id FROM recommendation_order_attributions a JOIN orders o ON o.id=a.order_id WHERE a.visitor_id=? AND o.status='COMPLETED' AND o.del_flag=false", (rs,n)->rs.getLong(1), safeVisitor));
        String assigned = !preview && rules.findByStatusOrderByPriorityDescIdDesc("ACTIVE").stream()
                .anyMatch(r -> r.isAbTestEnabled() && r.getAnchorCoffee().getId().equals(anchorId))
                && Math.floorMod(Objects.toString(visitorId, "anonymous").hashCode(), 2) == 1 ? "B" : "A";
        List<RecommendationRule> source = preview ? rules.findAllByOrderByPriorityDescIdDesc() : rules.findByStatusOrderByPriorityDescIdDesc("ACTIVE");
        for (RecommendationRule rule : source) {
            if (!"PRODUCT".equals(rule.getType()) || !rule.getAnchorCoffee().getId().equals(anchorId)) continue;
            String variant = rule.isAbTestEnabled() ? assigned : "A";
            String selectedStrategy = "B".equals(variant) && rule.isAbTestEnabled() ? strategy(rule.getVariantBStrategy()) : strategy(rule.getStrategy());
            for (Long targetId : targetIds(rule, selectedStrategy, variant)) {
                Coffee target = coffees.findById(targetId).orElse(null);
                if (target == null || target.getStatus() != CoffeeStatus.AVAILABLE || target.isAutoSoldOut()
                        || excluded.contains(target.getId()) || rule.getExcludedCoffeeIds().contains(target.getId())
                        || (!preview && safeVisitor != null && recentlyRejected(safeVisitor, target.getId()))
                        || (!preview && safeVisitor != null && exposureCount(safeVisitor, target.getId(), rule.getExposureWindowHours()) >= rule.getMaxImpressionsPerVisitor())
                        || !seen.add(target.getId())) continue;
                out.add(suggestion(rule, target, variant, selectedStrategy)); if (out.size() >= cap) return out;
            }
        }
        return out;
    }

    private Long currentCustomerId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getAuthorities().stream().noneMatch(a -> "ROLE_CUSTOMER".equals(a.getAuthority()))) return null;
        return jdbc.query("SELECT customer_id FROM users WHERE username=? AND active=true AND del_flag=false AND customer_id IS NOT NULL", (rs,n)->rs.getLong(1), auth.getName())
                .stream().findFirst().orElse(null);
    }

    private long exposureCount(String visitorId, Long coffeeId, int windowHours) {
        Long count = jdbc.queryForObject("SELECT COUNT(DISTINCT impression_id) FROM recommendation_events WHERE visitor_id=? AND coffee_id=? AND event_type='IMPRESSION' AND created_at>=?", Long.class, visitorId, coffeeId, LocalDateTime.now().minusHours(windowHours));
        return count == null ? 0L : count;
    }

    private boolean recentlyRejected(String visitorId, Long coffeeId) {
        Boolean rejected = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM recommendation_events WHERE visitor_id=? AND coffee_id=? AND event_type='NOT_SATISFIED' AND created_at>=?)", Boolean.class, visitorId, coffeeId, LocalDateTime.now().minus(30, ChronoUnit.DAYS));
        return Boolean.TRUE.equals(rejected);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> substitutes(Long unavailableCoffeeId, int limit, Collection<Long> cartCoffeeIds) {
        Coffee anchor = coffee(unavailableCoffeeId);
        int cap = Math.max(1, Math.min(limit, 8));
        Set<Long> excluded = new HashSet<>(cartCoffeeIds == null ? Set.of() : cartCoffeeIds);
        excluded.add(unavailableCoffeeId);
        List<Long> ids = jdbc.query("""
                SELECT c.id FROM coffees c
                 WHERE c.del_flag=false AND c.status='AVAILABLE' AND c.auto_sold_out=false
                   AND c.id<>? AND c.category_id=?
                ORDER BY ABS(c.price-?), c.id LIMIT ?
                """, (rs, n) -> rs.getLong(1), unavailableCoffeeId, anchor.getCategory().getId(), anchor.getPrice(), Math.min(500, cap + excluded.size()));
        ids.removeIf(excluded::contains);
        if (ids.size() > cap) ids = new ArrayList<>(ids.subList(0, cap));
        List<Map<String, Object>> result = new ArrayList<>();
        Map<Long, Coffee> candidates = new HashMap<>();
        for (Coffee candidate : coffees.findAllById(ids)) candidates.put(candidate.getId(), candidate);
        for (Long id : ids) {
            Coffee candidate = candidates.get(id);
            if (candidate == null || excluded.contains(candidate.getId())) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("ruleId", null); item.put("source", "SUBSTITUTE"); item.put("coffeeId", candidate.getId());
            item.put("coffeeName", candidate.getName()); item.put("price", candidate.getPrice());
            item.put("imageUrl", candidate.imageSrc()); item.put("description", candidate.getDescription());
            item.put("reason", "Món cùng danh mục, giá gần tương đương và đang bán"); item.put("priority", 0); item.put("variant", "A");
            result.add(item);
        }
        return result;
    }

    @Transactional
    public void event(EventInput input) {
        if (input == null || input.ruleId() == null || input.coffeeId() == null || input.eventType() == null
                || !Set.of("IMPRESSION", "CLICK", "ADD_TO_CART", "SATISFIED", "NOT_SATISFIED").contains(input.eventType())) throw bad("Sự kiện không hợp lệ");
        UUID impression; try { impression = UUID.fromString(input.impressionId()); } catch (Exception error) { throw bad("impressionId không hợp lệ"); }
        if (input.variant() != null && !Set.of("A", "B").contains(input.variant().toUpperCase(Locale.ROOT))) throw bad("Nhánh thử nghiệm không hợp lệ");
        String variant = "B".equalsIgnoreCase(input.variant()) ? "B" : "A";
        String visitorId = input.visitorId() == null || input.visitorId().isBlank() ? null : input.visitorId().trim();
        if (visitorId != null && visitorId.length() > 100) visitorId = visitorId.substring(0, 100);
        RecommendationRule rule = require(input.ruleId()); if (!"ACTIVE".equals(rule.getStatus())) throw bad("Quy tắc chưa kích hoạt");
        if ("B".equals(variant) && !rule.isAbTestEnabled()) throw bad("Quy tắc không bật thử nghiệm A/B");
        String selectedStrategy = "B".equals(variant) ? strategy(rule.getVariantBStrategy()) : strategy(rule.getStrategy());
        if ("IMPRESSION".equals(input.eventType())) {
            if (!targetIds(rule, selectedStrategy, variant).contains(input.coffeeId())) throw bad("Sản phẩm không thuộc nhánh gợi ý đã hiển thị");
        } else {
            Integer viewed = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM recommendation_events
                     WHERE rule_id=? AND coffee_id=? AND impression_id=? AND event_type='IMPRESSION' AND variant=?
                    """, Integer.class, rule.getId(), input.coffeeId(), impression, variant);
            if (viewed == null || viewed == 0) throw bad("Không tìm thấy lượt hiển thị gợi ý tương ứng");
        }
        if ("SATISFIED".equals(input.eventType()) || "NOT_SATISFIED".equals(input.eventType())) {
            jdbc.update("DELETE FROM recommendation_events WHERE rule_id=? AND coffee_id=? AND impression_id=? AND event_type IN ('SATISFIED','NOT_SATISFIED')", rule.getId(), input.coffeeId(), impression);
        }
        events.insertIfAbsent(rule.getId(), input.coffeeId(), impression, input.eventType(), variant, visitorId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> analytics(Long id) {
        RecommendationRule rule = require(id); Map<String, Object> map = describe(rule);
        long views = ((Number) map.get("impressions")).longValue(), clicks = ((Number) map.get("clicks")).longValue();
        map.put("clickThroughRate", views == 0 ? 0d : (double) clicks / views);
        List<Map<String, Object>> variants = jdbc.queryForList("""
                SELECT e.variant,
                       COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='IMPRESSION')::bigint AS impressions,
                       COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='CLICK')::bigint AS clicks,
                       COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='SATISFIED')::bigint AS satisfied,
                       COUNT(DISTINCT e.impression_id) FILTER (WHERE e.event_type='NOT_SATISFIED')::bigint AS not_satisfied,
                       COUNT(DISTINCT a.impression_id) FILTER (WHERE o.status='COMPLETED')::bigint AS conversions
                  FROM recommendation_events e
                  LEFT JOIN recommendation_order_attributions a ON a.rule_id=e.rule_id AND a.impression_id=e.impression_id
                  LEFT JOIN orders o ON o.id=a.order_id AND o.del_flag=false
                 WHERE e.rule_id=? GROUP BY e.variant ORDER BY e.variant
                """, id);
        for (Map<String, Object> row : variants) {
            long impressions = ((Number) row.get("impressions")).longValue();
            row.put("conversionRate", impressions == 0 ? 0d : ((Number) row.get("conversions")).doubleValue() / impressions);
        }
        map.put("variants", variants); map.put("purchasesTracked", true);
        map.put("note", "Đơn và doanh thu chỉ tính khi đơn gắn với lượt gợi ý chuyển sang COMPLETED. Biến thể được gán ổn định theo mã khách/thiết bị.");
        return map;
    }
}
