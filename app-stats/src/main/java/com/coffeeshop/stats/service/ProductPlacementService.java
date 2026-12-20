package com.coffeeshop.stats.service;

import com.coffeeshop.stats.dto.request.CategoryPriorityRequest;
import com.coffeeshop.stats.dto.request.CoffeeVisibilityRequest;
import com.coffeeshop.stats.dto.request.ProductPlacementRequest;
import com.coffeeshop.stats.dto.response.CategoryPlacementResponse;
import com.coffeeshop.stats.dto.response.CoffeePlacementResponse;
import com.coffeeshop.stats.dto.response.ProductPlacementOverviewResponse;
import com.coffeeshop.stats.dto.response.ProductPlacementResponse;
import com.coffeeshop.stats.entity.Category;
import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.ProductPlacementRule;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.enums.ProductPlacementSection;
import com.coffeeshop.stats.entity.enums.PublicationStatus;
import com.coffeeshop.stats.entity.repository.CategoryRepository;
import com.coffeeshop.stats.entity.repository.CoffeeRepository;
import com.coffeeshop.stats.entity.repository.ProductPlacementRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import com.coffeeshop.stats.util.ShopTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductPlacementService {

    private final ProductPlacementRuleRepository placementRuleRepository;
    private final CoffeeRepository coffeeRepository;
    private final CategoryRepository categoryRepository;
    private final MerchandisingChangeHistoryService history;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public ProductPlacementOverviewResponse overview() {
        LocalDateTime now = ShopTime.now();
        Map<ProductPlacementSection, List<ProductPlacementResponse>> sections = placementRuleRepository
                .findAllByOrderBySectionAscDisplayOrderAscIdAsc()
                .stream()
                .map(rule -> ProductPlacementResponse.from(rule, now))
                .collect(Collectors.groupingBy(ProductPlacementResponse::section,
                        () -> new EnumMap<>(ProductPlacementSection.class), Collectors.toList()));

        List<CategoryPlacementResponse> categories = categoryRepository.findAllByOrderByDisplayOrderAscNameAsc()
                .stream()
                .map(CategoryPlacementResponse::from)
                .toList();

        List<CoffeePlacementResponse> coffees = coffeeRepository.findAllByOrderByNameAsc()
                .stream()
                .map(CoffeePlacementResponse::from)
                .toList();

        return new ProductPlacementOverviewResponse(sections, categories, coffees);
    }

    @Transactional(readOnly = true)
    public List<ProductPlacementResponse> findRules(ProductPlacementSection section, boolean visibleOnly) {
        LocalDateTime now = ShopTime.now();
        return placementRuleRepository.findAllByOrderBySectionAscDisplayOrderAscIdAsc()
                .stream()
                .filter(rule -> section == null || rule.getSection() == section)
                .map(rule -> ProductPlacementResponse.from(rule, now))
                .filter(rule -> !visibleOnly || rule.visibleNow())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ProductPlacementResponse> findPublicRules(ProductPlacementSection section) {
        LocalDateTime now = ShopTime.now();
        String customerSegment = currentCustomerSegment();
        List<ProductPlacementResponse> visible = placementRuleRepository.findAllByOrderBySectionAscDisplayOrderAscIdAsc().stream()
                .filter(rule -> section == null || rule.getSection() == section)
                .map(rule -> ProductPlacementResponse.from(rule, now))
                .filter(ProductPlacementResponse::visibleNow)
                .filter(rule -> audienceMatches(rule.audienceSegment(), customerSegment))
                .sorted(Comparator.comparing(ProductPlacementResponse::section)
                        .thenComparing(ProductPlacementResponse::displayOrder, Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(ProductPlacementResponse::id))
                .toList();
        Map<Long, Integer> appearanceCounts = new java.util.HashMap<>();
        Map<Long, Integer> appearanceCaps = new java.util.HashMap<>();
        visible.stream().filter(rule -> rule.appearanceLimit() != null).forEach(rule ->
                appearanceCaps.merge(rule.coffee().id(), rule.appearanceLimit(), Math::min));
        List<ProductPlacementResponse> capped = new java.util.ArrayList<>();
        for (ProductPlacementResponse rule : visible) {
            long coffeeId = rule.coffee().id();
            int current = appearanceCounts.getOrDefault(coffeeId, 0);
            Integer appearanceCap = appearanceCaps.get(coffeeId);
            if (appearanceCap != null && current >= appearanceCap) continue;
            appearanceCounts.put(coffeeId, current + 1);
            capped.add(rule);
        }
        Map<ProductPlacementSection, List<ProductPlacementResponse>> sections = capped.stream()
                .collect(Collectors.groupingBy(ProductPlacementResponse::section, () -> new EnumMap<>(ProductPlacementSection.class), Collectors.toList()));
        List<ProductPlacementResponse> result = new java.util.ArrayList<>();
        for (List<ProductPlacementResponse> values : sections.values()) {
            int interval = values.stream().map(ProductPlacementResponse::rotationIntervalMinutes).filter(java.util.Objects::nonNull)
                    .filter(v -> v > 0).min(Integer::compareTo).orElse(0);
            if (interval > 0 && values.size() > 1) {
                long step = Math.floorDiv(now.atZone(ShopTime.ZONE).toEpochSecond(), interval * 60L);
                int offset = (int) Math.floorMod(step, values.size());
                List<ProductPlacementResponse> ordered = values;
                values = java.util.stream.IntStream.range(0, ordered.size()).mapToObj(i -> ordered.get((i + offset) % ordered.size())).toList();
            }
            result.addAll(values);
        }
        result.sort(Comparator.comparing(ProductPlacementResponse::section));
        return result;
    }

    @Transactional
    public ProductPlacementResponse create(ProductPlacementRequest request) {
        validateSchedule(request.startsAt(), request.endsAt());
        Category targetCategory = resolveTargetCategory(request.section(), request.targetCategoryId());
        rejectDuplicate(request.coffeeId(), request.section(), targetCategory, request.audienceSegment(), null);

        ProductPlacementRule rule = new ProductPlacementRule();
        apply(rule, request, targetCategory);
        rule = placementRuleRepository.saveAndFlush(rule);
        history.record("PLACEMENT", rule.getId(), "CREATE", null, snapshot(rule), "Tạo cấu hình trưng bày");
        return ProductPlacementResponse.from(rule, ShopTime.now());
    }

    @Transactional
    public ProductPlacementResponse update(Long id, ProductPlacementRequest request) {
        validateSchedule(request.startsAt(), request.endsAt());
        ProductPlacementRule rule = getRule(id);
        Category targetCategory = resolveTargetCategory(request.section(), request.targetCategoryId());
        rejectDuplicate(request.coffeeId(), request.section(), targetCategory, request.audienceSegment(), id);

        if (rule.getPublicationStatus() == PublicationStatus.PUBLISHED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cần thu hồi cấu hình đã công bố trước khi sửa");
        }
        Map<String, Object> before = snapshot(rule);
        apply(rule, request, targetCategory);
        placementRuleRepository.flush();
        history.record("PLACEMENT", rule.getId(), "UPDATE", before, snapshot(rule), "Sửa cấu hình trưng bày");
        return ProductPlacementResponse.from(rule, ShopTime.now());
    }

    @Transactional
    public ProductPlacementResponse publish(Long id) {
        ProductPlacementRule rule = getRule(id);
        Coffee coffee = rule.getCoffee();
        if (coffee.isAutoSoldOut() || coffee.getStatus() == CoffeeStatus.SOLD_OUT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã hết hàng. Hãy bổ sung nguyên liệu hoặc tồn kho rồi thử lại.");
        }
        if (coffee.getStatus() == CoffeeStatus.HIDDEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đang bị ẩn. Hãy chuyển sang trạng thái đang bán trước khi công bố.");
        }
        if (coffee.getStatus() == CoffeeStatus.DISCONTINUED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã ngừng bán và không thể công bố.");
        }
        if (coffee.getStatus() != CoffeeStatus.AVAILABLE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " chưa ở trạng thái đang bán.");
        }
        if (!rule.isActive()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cấu hình trưng bày đang tắt. Hãy bật cấu hình trước khi công bố.");
        }
        if (rule.getSection() == ProductPlacementSection.CATEGORY) {
            Long targetCategoryId = rule.getTargetCategory() == null ? null : rule.getTargetCategory().getId();
            if (targetCategoryId == null || categoryRepository.findById(targetCategoryId).isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Danh mục đích không còn tồn tại. Hãy sửa cấu hình và chọn danh mục khác.");
            }
        }
        if (rule.getEndsAt() != null && !rule.getEndsAt().isAfter(ShopTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không công bố cấu hình đã hết hạn");
        }
        Map<String, Object> before = snapshot(rule);
        rule.setPublicationStatus(PublicationStatus.PUBLISHED);
        placementRuleRepository.flush();
        history.record("PLACEMENT", rule.getId(), "PUBLISH", before, snapshot(rule), "Công bố cấu hình trưng bày");
        return ProductPlacementResponse.from(rule, ShopTime.now());
    }

    @Transactional
    public ProductPlacementResponse unpublish(Long id) {
        ProductPlacementRule rule = getRule(id);
        Map<String, Object> before = snapshot(rule);
        rule.setPublicationStatus(PublicationStatus.DRAFT);
        placementRuleRepository.flush();
        history.record("PLACEMENT", rule.getId(), "UNPUBLISH", before, snapshot(rule), "Thu hồi cấu hình trưng bày");
        return ProductPlacementResponse.from(rule, ShopTime.now());
    }

    @Transactional
    public void delete(Long id) {
        ProductPlacementRule rule = getRule(id);
        Map<String, Object> before = snapshot(rule);
        rule.softDelete();
        placementRuleRepository.flush();
        history.record("PLACEMENT", rule.getId(), "DELETE", before, null, "Xóa cấu hình trưng bày");
    }

    @Transactional
    public CoffeePlacementResponse updateCoffeeVisibility(Long coffeeId, CoffeeVisibilityRequest request) {
        Coffee coffee = getCoffee(coffeeId);
        if (coffee.getStatus() == CoffeeStatus.DISCONTINUED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã ngừng bán vĩnh viễn, không thể đổi trạng thái tại đây.");
        }
        CoffeeStatus status = request.status();
        if (status == CoffeeStatus.DISCONTINUED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Product Placement chỉ dùng để ẩn/hiện sản phẩm, không ngừng bán vĩnh viễn");
        }
        if (status == CoffeeStatus.AVAILABLE && (coffee.isAutoSoldOut() || ingredientsUnavailable(coffee.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã hết nguyên liệu nên chưa thể chuyển sang đang bán.");
        }
        if (status == CoffeeStatus.HIDDEN) {
            if (request.reason() == null || request.reason().isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhập lý do ẩn sản phẩm");
            }
            if (request.restoreAt() == null || !request.restoreAt().isAfter(ShopTime.now())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chọn thời điểm dự kiến hiển thị lại trong tương lai");
            }
            coffee.setVisibilityReason(request.reason().trim());
            coffee.setVisibleAt(request.restoreAt());
        } else {
            coffee.setVisibilityReason(null);
            coffee.setVisibleAt(null);
        }
        coffee.setStatus(status);
        // Do not clear autoSoldOut: warehouse reconciliation owns that flag.
        return CoffeePlacementResponse.from(coffee);
    }

    @Transactional
    public int restoreScheduledCoffees() {
        LocalDateTime now = ShopTime.now();
        List<Coffee> due = coffeeRepository.findAllByOrderByNameAsc().stream()
                .filter(c -> c.getStatus() == CoffeeStatus.HIDDEN && c.getVisibleAt() != null && !c.getVisibleAt().isAfter(now))
                .toList();
        int restored = 0;
        for (Coffee coffee : due) {
            boolean unavailable = ingredientsUnavailable(coffee.getId());
            coffee.setAutoSoldOut(unavailable);
            coffee.setStatus(unavailable ? CoffeeStatus.SOLD_OUT : CoffeeStatus.AVAILABLE);
            coffee.setVisibilityReason(null);
            coffee.setVisibleAt(null);
            restored++;
        }
        return restored;
    }

    private boolean ingredientsUnavailable(Long coffeeId) {
        Boolean unavailable = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM recipes r
                    JOIN recipe_materials rm ON rm.recipe_id=r.id AND rm.del_flag=false
                    JOIN materials m ON m.id=rm.material_id AND m.del_flag=false
                    WHERE r.coffee_id=? AND r.is_active=true AND r.del_flag=false AND m.quantity < rm.quantity
                )
                """, Boolean.class, coffeeId);
        return Boolean.TRUE.equals(unavailable);
    }

    @Transactional
    public CategoryPlacementResponse updateCategoryPriority(Long categoryId, CategoryPriorityRequest request) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy danh mục: " + categoryId));
        category.setDisplayOrder(request.displayOrder());
        return CategoryPlacementResponse.from(category);
    }

    private void apply(ProductPlacementRule rule, ProductPlacementRequest request, Category targetCategory) {
        if (Boolean.TRUE.equals(request.excluded()) && blankToNull(request.exclusionReason()) == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhập lý do khi loại trừ sản phẩm khỏi khu vực");
        }
        Coffee coffee = getCoffee(request.coffeeId());
        if (coffee.getStatus() == CoffeeStatus.DISCONTINUED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã ngừng bán và không thể đưa vào khu vực trưng bày.");
        }
        boolean coffeeChanged = rule.getId() == null || rule.getCoffee() == null
                || !rule.getCoffee().getId().equals(coffee.getId());
        if (coffeeChanged && (coffee.getStatus() != CoffeeStatus.AVAILABLE || coffee.isAutoSoldOut())) {
            throw unavailableCoffee(coffee);
        }
        if (request.publicationStatus() != null && request.publicationStatus() != PublicationStatus.DRAFT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dùng API publish để công bố cấu hình");
        }
        rule.setCoffee(coffee);
        rule.setTargetCategory(targetCategory);
        rule.setSection(request.section());
        rule.setTitle(blankToNull(request.title()));
        rule.setDisplayOrder(request.displayOrder() == null ? 0 : request.displayOrder());
        String audience = request.audienceSegment() == null || request.audienceSegment().isBlank() ? "ALL" : request.audienceSegment().trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("ALL", "NEW", "REGULAR", "POTENTIAL", "VIP", "CHURN_RISK").contains(audience)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nhóm khách hàng không hợp lệ");
        }
        if (request.rotationIntervalMinutes() != null && request.rotationIntervalMinutes() == 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chu kỳ luân phiên phải là 0 hoặc từ 2 phút trở lên");
        }
        rule.setAudienceSegment(audience);
        rule.setRotationIntervalMinutes(request.rotationIntervalMinutes() == null || request.rotationIntervalMinutes() == 0 ? null : request.rotationIntervalMinutes());
        rule.setAppearanceLimit(request.appearanceLimit());
        rule.setStartsAt(request.startsAt());
        rule.setEndsAt(request.endsAt());
        rule.setActive(request.active() == null || request.active());
        rule.setExcluded(Boolean.TRUE.equals(request.excluded()));
        rule.setExclusionReason(rule.isExcluded() ? blankToNull(request.exclusionReason()) : null);
        rule.setPublicationStatus(PublicationStatus.DRAFT);
    }

    private Category resolveTargetCategory(ProductPlacementSection section, Long targetCategoryId) {
        if (section == ProductPlacementSection.CATEGORY) {
            if (targetCategoryId == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Chọn danh mục cần đặt sản phẩm ở đầu danh mục.");
            }
            return categoryRepository.findById(targetCategoryId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                            "Không tìm thấy danh mục trưng bày: " + targetCategoryId));
        }
        if (targetCategoryId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chỉ khu vực Đầu danh mục mới được chọn danh mục đích.");
        }
        return null;
    }

    private void rejectDuplicate(Long coffeeId, ProductPlacementSection section, Category targetCategory, String audienceSegment, Long exceptId) {
        String audience = audienceSegment == null || audienceSegment.isBlank() ? "ALL" : audienceSegment.trim().toUpperCase(java.util.Locale.ROOT);
        boolean duplicate = targetCategory == null
                ? (exceptId == null
                    ? placementRuleRepository.existsByCoffee_IdAndSectionAndTargetCategoryIsNullAndAudienceSegment(coffeeId, section, audience)
                    : placementRuleRepository.existsByCoffee_IdAndSectionAndTargetCategoryIsNullAndAudienceSegmentAndIdNot(coffeeId, section, audience, exceptId))
                : (exceptId == null
                    ? placementRuleRepository.existsByCoffee_IdAndSectionAndTargetCategory_IdAndAudienceSegment(coffeeId, section, targetCategory.getId(), audience)
                    : placementRuleRepository.existsByCoffee_IdAndSectionAndTargetCategory_IdAndAudienceSegmentAndIdNot(coffeeId, section, targetCategory.getId(), audience, exceptId));
        if (duplicate) {
            String location = targetCategory == null ? section.name() : "đầu danh mục " + targetCategory.getName();
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Sản phẩm đã có cấu hình trong khu vực " + location + ". Hãy sửa cấu hình hiện có.");
        }
    }

    private ResponseStatusException unavailableCoffee(Coffee coffee) {
        if (coffee.isAutoSoldOut() || coffee.getStatus() == CoffeeStatus.SOLD_OUT) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đã hết hàng. Chỉ có thể chọn món đang bán và còn hàng.");
        }
        if (coffee.getStatus() == CoffeeStatus.HIDDEN) {
            return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " đang bị ẩn. Hãy chuyển sang Đang bán trước khi chọn.");
        }
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                coffee.getName() + " hiện không thể trưng bày.");
    }

    private ProductPlacementRule getRule(Long id) {
        return placementRuleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy cấu hình trưng bày: " + id));
    }

    private Coffee getCoffee(Long id) {
        return coffeeRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy sản phẩm: " + id));
    }

    private void validateSchedule(LocalDateTime startsAt, LocalDateTime endsAt) {
        if (startsAt != null && endsAt != null && !endsAt.isAfter(startsAt)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thời gian kết thúc phải sau thời gian bắt đầu");
        }
        if (endsAt != null && !endsAt.isAfter(ShopTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Thời gian kết thúc phải ở tương lai");
        }
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private Map<String, Object> snapshot(ProductPlacementRule rule) {
        Map<String, Object> state = new java.util.LinkedHashMap<>();
        state.put("coffeeId", rule.getCoffee().getId());
        state.put("coffeeName", rule.getCoffee().getName());
        state.put("section", rule.getSection());
        state.put("targetCategoryId", rule.getTargetCategory() == null ? null : rule.getTargetCategory().getId());
        state.put("targetCategoryName", rule.getTargetCategory() == null ? null : rule.getTargetCategory().getName());
        state.put("title", rule.getTitle());
        state.put("displayOrder", rule.getDisplayOrder());
        state.put("audienceSegment", rule.getAudienceSegment());
        state.put("rotationIntervalMinutes", rule.getRotationIntervalMinutes());
        state.put("appearanceLimit", rule.getAppearanceLimit());
        state.put("active", rule.isActive());
        state.put("excluded", rule.isExcluded());
        state.put("exclusionReason", rule.getExclusionReason());
        state.put("publicationStatus", rule.getPublicationStatus());
        state.put("startsAt", rule.getStartsAt());
        state.put("endsAt", rule.getEndsAt());
        return state;
    }

    private boolean audienceMatches(String audience, String customerSegment) {
        return audience == null || "ALL".equals(audience) || audience.equals(customerSegment);
    }

    private String currentCustomerSegment() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null
                || auth.getAuthorities().stream().noneMatch(a -> "ROLE_CUSTOMER".equals(a.getAuthority()))) return null;
        Long customerId = jdbc.query("SELECT customer_id FROM users WHERE username=? AND active=true AND del_flag=false AND customer_id IS NOT NULL",
                (rs, row) -> rs.getLong(1), auth.getName()).stream().findFirst().orElse(null);
        if (customerId == null) return null;
        Boolean hasOrders = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM orders WHERE customer_id=? AND status='COMPLETED' AND del_flag=false)", Boolean.class, customerId);
        if (!Boolean.TRUE.equals(hasOrders)) return "NEW";
        List<String> segment = jdbc.query(
                "SELECT g.classification_code FROM customer_group_members m JOIN customer_groups g ON g.id=m.group_id AND g.del_flag=false WHERE m.customer_id=? AND m.del_flag=false AND m.is_excluded=false AND g.classification_code IS NOT NULL ORDER BY g.classification_code LIMIT 1",
                (rs, row) -> rs.getString(1), customerId);
        if (!segment.isEmpty()) return segment.get(0);
        return "REGULAR";
    }
}
