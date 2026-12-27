package com.coffeeshop.stats.service;

import com.coffeeshop.stats.dto.request.ProductBundleItemRequest;
import com.coffeeshop.stats.dto.request.ProductBundleRequest;
import com.coffeeshop.stats.dto.response.ProductBundleAnalyticsResponse;
import com.coffeeshop.stats.dto.response.ProductBundleResponse;
import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.ProductBundle;
import com.coffeeshop.stats.entity.ProductBundleItem;
import com.coffeeshop.stats.entity.enums.CategoryProductType;
import com.coffeeshop.stats.entity.enums.CoffeeStatus;
import com.coffeeshop.stats.entity.enums.ProductBundleStatus;
import com.coffeeshop.stats.entity.repository.CoffeeRepository;
import com.coffeeshop.stats.repository.ProductBundleItemRepository;
import com.coffeeshop.stats.repository.ProductBundleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import com.coffeeshop.stats.util.ShopTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductBundleService {

    private static final int MIN_BUNDLE_COMPONENTS = 2;
    private static final int MAX_BUNDLE_COMPONENTS = 5;

    private final ProductBundleRepository bundleRepository;
    private final ProductBundleItemRepository bundleItemRepository;
    private final CoffeeRepository coffeeRepository;
    private final JdbcTemplate jdbc;
    private final MerchandisingScheduleService scheduleService;
    private final MerchandisingChangeHistoryService history;

    @PersistenceContext
    private EntityManager entityManager;

    private boolean isAvailableNow(ProductBundle bundle, LocalDateTime now) {
        return isAvailableNow(bundle, now, soldQuantity(bundle));
    }

    private int soldQuantity(ProductBundle bundle) {
        if (bundle.getId() == null) return 0;
        Integer sold = jdbc.queryForObject("""
                SELECT COALESCE(SUM(s.quantity),0)::int
                  FROM order_bundle_sales s JOIN orders o ON o.id=s.order_id
                 WHERE s.bundle_id=? AND o.del_flag=false AND o.status NOT IN ('CANCELLED','REJECTED')
                """, Integer.class, bundle.getId());
        return sold == null ? 0 : sold;
    }

    private boolean isAvailableNow(ProductBundle bundle, LocalDateTime now, int sold) {
        if (bundle.getStatus() != ProductBundleStatus.ACTIVE) return false;
        if (bundle.getSalesLimit() != null && sold >= bundle.getSalesLimit()) return false;
        if (bundle.getId() != null && scheduleService.hasBundleSchedule(bundle.getId())) {
            return scheduleService.isBundleScheduledNow(bundle.getId(), now);
        }
        return bundle.isAvailableNow(now);
    }

    private ProductBundleResponse response(ProductBundle bundle, LocalDateTime now) {
        ProductBundleResponse base = ProductBundleResponse.from(bundle, now);
        int sold = soldQuantity(bundle);
        Integer remaining = bundle.getSalesLimit() == null ? null : Math.max(0, bundle.getSalesLimit() - sold);
        boolean limitReached = bundle.getSalesLimit() != null && sold >= bundle.getSalesLimit();
        boolean configured = bundle.getId() != null && scheduleService.hasBundleSchedule(bundle.getId());
        boolean published = bundle.getId() != null && scheduleService.hasPublishedBundleSchedule(bundle.getId());
        return new ProductBundleResponse(base.id(), base.name(), base.description(), base.imageId(), base.imageUrl(),
                base.bundlePrice(), base.standalonePrice(), base.savingAmount(), base.salesLimit(), base.perCustomerLimit(), sold, remaining, limitReached,
                base.startsAt(), base.endsAt(), base.status(), base.freeStartsAt(), base.freeEndsAt(), base.freeNow(), limitReached ? "Đã đạt giới hạn số lượng combo được bán" : base.statusReason(),
                configured, published, isAvailableNow(bundle, now, sold), base.items());
    }

    @Transactional(readOnly = true)
    public List<ProductBundleResponse> findAll() {
        LocalDateTime now = ShopTime.now();
        return bundleRepository.findAllByOrderByStatusAscNameAsc()
                .stream()
                .map(bundle -> response(bundle, now))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ProductBundleResponse> findPublicBundles() {
        LocalDateTime now = ShopTime.now();
        Set<String> seenConfigurations = new HashSet<>();
        return bundleRepository.findAllByOrderByStatusAscNameAsc().stream()
                .filter(bundle -> isAvailableNow(bundle, now))
                .filter(this::hasAtLeastTwoDifferentRequiredDrinks)
                .filter(bundle -> bundle.getItems().stream().allMatch(item -> isSellableDrink(item.getCoffee())))
                .filter(this::isPriceWithinStandaloneTotal)
                // Keep one guest-facing entry for legacy duplicates, preferring the better price.
                .sorted(Comparator.comparing(ProductBundle::getBundlePrice).thenComparing(ProductBundle::getId))
                .filter(bundle -> seenConfigurations.add(configurationSignature(bundle)))
                .map(bundle -> response(bundle, now)).toList();
    }

    @Transactional(readOnly = true)
    public List<ProductBundleResponse> recommendBundlesForCoffee(Long coffeeId) {
        if (coffeeId == null) return List.of();
        return findPublicBundles().stream()
                .filter(bundle -> bundle.items().stream().anyMatch(item -> item.coffee().id().equals(coffeeId)))
                .limit(4).toList();
    }

    @Transactional(readOnly = true)
    public ProductBundleResponse findById(Long id) {
        return response(getBundle(id), ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse create(ProductBundleRequest request) {
        validateBundleRequest(request);
        validateSchedule(request.startsAt(), request.endsAt());
        if (bundleRepository.existsByNameIgnoreCase(request.name().trim())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Combo đã tồn tại: " + request.name());
        }
        validateUniqueConfiguration(request.items(), null);

        ProductBundle bundle = new ProductBundle();
        apply(bundle, request);
        replaceItems(bundle, request.items());
        setAutomaticPrice(bundle);
        validateMandatoryPrice(bundle);
        bundle = bundleRepository.saveAndFlush(bundle);
        history.record("BUNDLE", bundle.getId(), "CREATE", null, snapshot(bundle), "Tạo combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse update(Long id, ProductBundleRequest request) {
        validateBundleRequest(request);
        validateSchedule(request.startsAt(), request.endsAt());
        ProductBundle bundle = getBundle(id);
        if (bundleRepository.existsByNameIgnoreCaseAndIdNot(request.name().trim(), id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Combo đã tồn tại: " + request.name());
        }
        validateUniqueConfiguration(request.items(), id);

        if (bundle.getStatus() == ProductBundleStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tạm dừng combo trước khi sửa");
        }
        Map<String, Object> before = snapshot(bundle);
        apply(bundle, request);
        replaceItems(bundle, request.items());
        setAutomaticPrice(bundle);
        validateMandatoryPrice(bundle);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "UPDATE", before, snapshot(bundle), "Sửa thông tin, thành phần hoặc giá combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse addItem(Long bundleId, ProductBundleItemRequest request) {
        ProductBundle bundle = getBundle(bundleId);
        requireEditable(bundle);
        validateItemRequest(request);
        validateDrink(request.coffeeId());
        if (bundle.getItems().size() >= MAX_BUNDLE_COMPONENTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Mỗi combo có tối đa " + MAX_BUNDLE_COMPONENTS + " loại cà phê");
        }
        if (bundleItemRepository.existsByBundle_IdAndCoffee_Id(bundleId, request.coffeeId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sản phẩm đã có trong combo");
        }
        List<String> candidateComponents = bundle.getItems().stream()
                .map(item -> componentKey(item.getCoffee().getId(), item.getQuantity()))
                .collect(Collectors.toCollection(ArrayList::new));
        candidateComponents.add(componentKey(request.coffeeId(), request.quantity()));
        validateUniqueConfiguration(bundleId, candidateComponents);
        Map<String, Object> before = snapshot(bundle);
        ProductBundleItem reusable = bundleItemRepository.findAllIncludingDeleted(bundleId).stream()
                .filter(item -> item.getCoffee().getId().equals(request.coffeeId())).findFirst().orElse(null);
        if (reusable == null) bundle.getItems().add(toItem(bundle, request));
        else {
            reusable.restore();
            applyItem(reusable, request);
            bundle.getItems().add(reusable);
        }
        setAutomaticPrice(bundle);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "UPDATE_COMPONENTS", before, snapshot(bundle), "Thêm món vào combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse updateItem(Long bundleId, Long itemId, ProductBundleItemRequest request) {
        ProductBundle bundle = getBundle(bundleId);
        requireEditable(bundle);
        validateItemRequest(request);
        validateDrink(request.coffeeId());
        ProductBundleItem item = findItem(bundle, itemId);
        if (bundleItemRepository.existsByBundle_IdAndCoffee_IdAndIdNot(bundleId, request.coffeeId(), itemId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sản phẩm đã có trong combo");
        }
        List<String> candidateComponents = bundle.getItems().stream()
                .filter(existing -> !existing.getId().equals(itemId))
                .map(existing -> componentKey(existing.getCoffee().getId(), existing.getQuantity()))
                .collect(Collectors.toCollection(ArrayList::new));
        candidateComponents.add(componentKey(request.coffeeId(), request.quantity()));
        validateUniqueConfiguration(bundleId, candidateComponents);
        Map<String, Object> before = snapshot(bundle);
        ProductBundleItem reusable = bundleItemRepository.findAllIncludingDeleted(bundleId).stream()
                .filter(existing -> !existing.getId().equals(itemId)
                        && existing.getCoffee().getId().equals(request.coffeeId())).findFirst().orElse(null);
        if (reusable == null) applyItem(item, request);
        else {
            item.softDelete();
            bundle.getItems().remove(item);
            reusable.restore();
            applyItem(reusable, request);
            bundle.getItems().add(reusable);
        }
        setAutomaticPrice(bundle);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "UPDATE_COMPONENTS", before, snapshot(bundle), "Sửa thành phần combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse removeItem(Long bundleId, Long itemId) {
        ProductBundle bundle = getBundle(bundleId);
        requireEditable(bundle);
        ProductBundleItem item = findItem(bundle, itemId);
        List<String> candidateComponents = bundle.getItems().stream()
                .filter(existing -> !existing.getId().equals(itemId))
                .map(existing -> componentKey(existing.getCoffee().getId(), existing.getQuantity()))
                .collect(Collectors.toCollection(ArrayList::new));
        validateUniqueConfiguration(bundleId, candidateComponents);
        Map<String, Object> before = snapshot(bundle);
        item.softDelete();
        bundle.getItems().remove(item);
        setAutomaticPrice(bundle);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "UPDATE_COMPONENTS", before, snapshot(bundle), "Xóa món khỏi combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse activate(Long id) {
        ProductBundle bundle = getBundle(id);
        Map<String, Object> before = snapshot(bundle);
        setAutomaticPrice(bundle);
        if (bundle.getBundlePrice() == null || bundle.getBundlePrice().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Giá combo phải lớn hơn 0");
        }
        validateSchedule(bundle.getStartsAt(), bundle.getEndsAt());
        if (bundle.getEndsAt() != null && !bundle.getEndsAt().isAfter(ShopTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không thể kích hoạt combo đã hết hạn");
        }
        if (!hasAtLeastTwoDifferentRequiredDrinks(bundle)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Combo phải gồm từ " + MIN_BUNDLE_COMPONENTS + " đến " + MAX_BUNDLE_COMPONENTS
                            + " loại cà phê/đồ uống khác nhau, đều là thành phần bắt buộc");
        }
        if (bundle.getItems().stream().anyMatch(item -> !isSellableDrink(item.getCoffee()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Tất cả món trong combo phải thuộc nhóm đồ uống, đang bán, còn hàng và có công thức");
        }
        validateUniqueConfiguration(bundle.getId(), bundle.getItems().stream()
                .map(item -> componentKey(item.getCoffee().getId(), item.getQuantity())).toList());
        validateMandatoryPrice(bundle);
        bundle.setStatus(ProductBundleStatus.ACTIVE);
        bundle.setStatusReason(null);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "ACTIVATE", before, snapshot(bundle), "Kích hoạt combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public ProductBundleResponse pause(Long id) {
        ProductBundle bundle = getBundle(id);
        Map<String, Object> before = snapshot(bundle);
        bundle.setStatus(ProductBundleStatus.PAUSED);
        bundle.setStatusReason(null);
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "PAUSE", before, snapshot(bundle), "Tạm dừng combo");
        return response(bundle, ShopTime.now());
    }

    @Transactional
    public void delete(Long id) {
        ProductBundle bundle = getBundle(id);
        Map<String, Object> before = snapshot(bundle);
        bundle.getItems().forEach(ProductBundleItem::softDelete);
        bundle.softDelete();
        bundleRepository.flush();
        history.record("BUNDLE", bundle.getId(), "DELETE", before, null, "Xóa combo");
    }

    @Transactional(readOnly = true)
    public ProductBundleAnalyticsResponse analytics(Long id, LocalDateTime from, LocalDateTime to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Khoảng thời gian thống kê không hợp lệ");
        }
        ProductBundle bundle = getBundle(id);
        List<ProductBundleItem> items = bundle.getItems();
        // Component totals originate only from actual sold combo records, not independent item sales.
        Map<Long, SalesSummary> sales = new HashMap<>();
        StringBuilder componentSql = new StringBuilder("SELECT c.coffee_id,SUM(c.quantity),SUM(c.line_total) "
                + "FROM order_bundle_components c JOIN order_bundle_sales s ON s.id=c.sale_id "
                + "JOIN orders o ON o.id=s.order_id WHERE s.bundle_id=:bundleId "
                + "AND o.status='COMPLETED' AND o.del_flag=false");
        if(from!=null) componentSql.append(" AND o.ordered_at>=:fromTime");
        if(to!=null) componentSql.append(" AND o.ordered_at<=:toTime");
        componentSql.append(" GROUP BY c.coffee_id");
        var componentQuery=entityManager.createNativeQuery(componentSql.toString()).setParameter("bundleId",id);
        if(from!=null) componentQuery.setParameter("fromTime",from);
        if(to!=null) componentQuery.setParameter("toTime",to);
        for(Object raw:componentQuery.getResultList()) {
            Object[] row=(Object[])raw;
            sales.put(((Number)row[0]).longValue(),new SalesSummary(((Number)row[1]).intValue(),(BigDecimal)row[2]));
        }

        // Real completed combo purchases only. Regular coffee orders must not be counted as combo sales.
        StringBuilder realSql = new StringBuilder("SELECT COALESCE(SUM(s.quantity),0), COALESCE(SUM(s.quantity*s.unit_price+s.optional_total),0) "
                + "FROM order_bundle_sales s JOIN orders o ON o.id=s.order_id "
                + "WHERE s.bundle_id=:bundleId AND o.status='COMPLETED' AND o.del_flag=false");
        if (from != null) realSql.append(" AND o.ordered_at >= :fromTime");
        if (to != null) realSql.append(" AND o.ordered_at <= :toTime");
        var query = entityManager.createNativeQuery(realSql.toString()).setParameter("bundleId", id);
        if (from != null) query.setParameter("fromTime", from);
        if (to != null) query.setParameter("toTime", to);
        Object[] totals = (Object[]) query.getSingleResult();
        int estimatedSoldQuantity = ((Number) totals[0]).intValue();
        BigDecimal realRevenue = (BigDecimal) totals[1];

        BigDecimal standalonePrice = standalonePrice(bundle);
        BigDecimal estimatedRevenue = realRevenue;
        BigDecimal estimatedSavingGiven = standalonePrice.subtract(bundle.getBundlePrice())
                .multiply(BigDecimal.valueOf(estimatedSoldQuantity));

        // Use the latest ingredient-cost snapshot at or before each completed order, so historical
        // profit is evaluated using the cost that applied when the combo was sold.
        StringBuilder costSql = new StringBuilder("""
                SELECT COALESCE(SUM(c.quantity * cost.unit_cost),0),
                       COUNT(*) FILTER (WHERE cost.unit_cost IS NOT NULL), COUNT(*)
                  FROM order_bundle_components c
                  JOIN order_bundle_sales s ON s.id=c.sale_id
                  JOIN orders o ON o.id=s.order_id AND o.status='COMPLETED' AND o.del_flag=false
                  LEFT JOIN LATERAL (
                      SELECT cs.unit_cost FROM coffee_cost_snapshots cs
                       WHERE cs.coffee_id=c.coffee_id AND cs.computed_at<=o.ordered_at
                       ORDER BY cs.computed_at DESC, cs.id DESC LIMIT 1
                  ) cost ON true
                 WHERE s.bundle_id=:bundleId
                """);
        if (from != null) costSql.append(" AND o.ordered_at>=:fromTime");
        if (to != null) costSql.append(" AND o.ordered_at<=:toTime");
        var costQuery=entityManager.createNativeQuery(costSql.toString()).setParameter("bundleId",id);
        if(from!=null) costQuery.setParameter("fromTime",from);
        if(to!=null) costQuery.setParameter("toTime",to);
        Object[] costTotals=(Object[])costQuery.getSingleResult();
        BigDecimal estimatedCost=(BigDecimal)costTotals[0];
        long costRows=((Number)costTotals[1]).longValue(), componentRows=((Number)costTotals[2]).longValue();
        double costCoveragePercent=componentRows==0?0d:100d*costRows/componentRows;
        boolean profitAvailable=componentRows>0&&costRows==componentRows;
        BigDecimal grossProfit=profitAvailable?realRevenue.subtract(estimatedCost):null;

        List<ProductBundleAnalyticsResponse.ComponentSales> components = items.stream()
                .map(item -> {
                    SalesSummary summary = sales.getOrDefault(item.getCoffee().getId(), SalesSummary.ZERO);
                    return new ProductBundleAnalyticsResponse.ComponentSales(item.getCoffee().getId(),
                            item.getCoffee().getName(), item.getQuantity(), item.isOptional(), item.getChoiceGroup(),
                            summary.quantity(), summary.revenue());
                })
                .toList();

        return new ProductBundleAnalyticsResponse(bundle.getId(), bundle.getName(), from, to, estimatedSoldQuantity,
                estimatedRevenue, standalonePrice, bundle.getBundlePrice(), estimatedSavingGiven,
                estimatedCost, grossProfit, costCoveragePercent, profitAvailable, components);
    }

    private Map<String, Object> snapshot(ProductBundle bundle) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("name", bundle.getName());
        state.put("description", bundle.getDescription());
        state.put("bundlePrice", bundle.getBundlePrice());
        state.put("salesLimit", bundle.getSalesLimit());
        state.put("perCustomerLimit", bundle.getPerCustomerLimit());
        state.put("status", bundle.getStatus());
        state.put("statusReason", bundle.getStatusReason());
        state.put("startsAt", bundle.getStartsAt());
        state.put("endsAt", bundle.getEndsAt());
        state.put("items", bundle.getItems().stream().map(item -> Map.of(
                "coffeeId", item.getCoffee().getId(), "coffeeName", item.getCoffee().getName(),
                "quantity", item.getQuantity(), "coffeePrice", item.getCoffee().getPrice(), "optional", item.isOptional(),
                "choiceGroup", item.getChoiceGroup() == null ? "" : item.getChoiceGroup(),
                "displayOrder", item.getDisplayOrder())).toList());
        return state;
    }

    private void apply(ProductBundle bundle, ProductBundleRequest request) {
        bundle.setName(request.name().trim());
        bundle.setDescription(blankToNull(request.description()));
        bundle.setImageId(request.imageId());
        bundle.setImageUrl(blankToNull(request.imageUrl()));
        bundle.setSalesLimit(request.salesLimit());
        bundle.setPerCustomerLimit(request.perCustomerLimit());
        bundle.setStartsAt(request.startsAt());
        bundle.setEndsAt(request.endsAt());
        bundle.setFreeStartsAt(request.freeStartsAt());
        bundle.setFreeEndsAt(request.freeEndsAt());
        // Status changes must pass through activate/pause APIs, never bypass activation validation.
        if (bundle.getId() == null || request.status() == null || request.status() == ProductBundleStatus.DRAFT) {
            bundle.setStatus(ProductBundleStatus.DRAFT);
        } else if (request.status() != bundle.getStatus()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dùng API activate/pause để đổi trạng thái combo");
        }
    }

    private void setAutomaticPrice(ProductBundle bundle) {
        bundle.setBundlePrice(BundlePricePolicy.calculate(standalonePrice(bundle)));
    }

    /** The combo price is based on the required coffee components. */
    private void validateMandatoryPrice(ProductBundle bundle) {
        BigDecimal regularPrice = standalonePrice(bundle);
        if (bundle.getBundlePrice().compareTo(regularPrice) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Giá combo không được vượt tổng giá bán lẻ của các thành phần: " + regularPrice.toPlainString());
        }
    }

    private BigDecimal standalonePrice(ProductBundle bundle) {
        return bundle.getItems().stream()
                .filter(item -> !item.isOptional())
                .map(item -> item.getCoffee().getPrice().multiply(BigDecimal.valueOf(item.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private boolean isPriceWithinStandaloneTotal(ProductBundle bundle) {
        return bundle.getBundlePrice() != null
                && bundle.getBundlePrice().signum() > 0
                && bundle.getBundlePrice().compareTo(standalonePrice(bundle)) <= 0;
    }

    private void validateUniqueConfiguration(List<ProductBundleItemRequest> items, Long excludedBundleId) {
        List<String> candidateComponents = items.stream()
                .map(item -> componentKey(item.coffeeId(), item.quantity()))
                .toList();
        validateUniqueConfiguration(excludedBundleId, candidateComponents);
    }

    private void validateUniqueConfiguration(Long excludedBundleId, List<String> candidateComponents) {
        String candidateSignature = signature(candidateComponents);
        bundleRepository.findAllByOrderByStatusAscNameAsc().stream()
                .filter(existing -> excludedBundleId == null || !existing.getId().equals(excludedBundleId))
                .filter(existing -> candidateSignature.equals(configurationSignature(existing)))
                .findFirst()
                .ifPresent(existing -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            "Cấu hình món và số lượng này đã có trong combo \"" + existing.getName()
                                    + "\". Hãy chọn thành phần khác hoặc sửa combo hiện có.");
                });
    }

    private String configurationSignature(ProductBundle bundle) {
        if (bundle.getItems().size() < MIN_BUNDLE_COMPONENTS
                || bundle.getItems().size() > MAX_BUNDLE_COMPONENTS
                || bundle.getItems().stream().anyMatch(item -> item.isOptional()
                || blankToNull(item.getChoiceGroup()) != null)) {
            return null;
        }
        return signature(bundle.getItems().stream()
                .map(item -> componentKey(item.getCoffee().getId(), item.getQuantity()))
                .toList());
    }

    private String componentKey(Long coffeeId, Integer quantity) {
        return coffeeId + ":" + quantity;
    }

    private String signature(List<String> components) {
        return components.stream().sorted().collect(Collectors.joining("|"));
    }

    private void requireEditable(ProductBundle bundle) {
        if (bundle.getStatus() == ProductBundleStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tạm dừng combo trước khi thay đổi món");
        }
    }

    private void validateBundleRequest(ProductBundleRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu thông tin combo");
        }
        if ((request.freeStartsAt() == null) != (request.freeEndsAt() == null)
                || (request.freeStartsAt() != null && !request.freeEndsAt().isAfter(request.freeStartsAt()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chọn đầy đủ thời gian bắt đầu và kết thúc miễn phí, kết thúc phải sau bắt đầu");
        }
        if (request.name() == null || request.name().isBlank() || request.name().trim().length() > 150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tên combo bắt buộc và tối đa 150 ký tự");
        }
        if (request.imageId() != null && request.imageId() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mã ảnh combo không hợp lệ");
        }
        if (request.imageUrl() != null && request.imageUrl().length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Đường dẫn ảnh combo tối đa 500 ký tự");
        }
        if (request.description() != null && request.description().length() > 10_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Mô tả combo tối đa 10.000 ký tự");
        }
        if (request.items() == null || request.items().size() < MIN_BUNDLE_COMPONENTS
                || request.items().size() > MAX_BUNDLE_COMPONENTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Khi tạo hoặc sửa combo, hãy chọn từ " + MIN_BUNDLE_COMPONENTS + " đến "
                            + MAX_BUNDLE_COMPONENTS + " loại cà phê khác nhau");
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (ProductBundleItemRequest item : request.items()) {
            if (item == null || item.coffeeId() == null || item.quantity() == null
                    || item.quantity() < 1 || item.quantity() > 99 || item.coffeeId() <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thành phần combo không hợp lệ");
            }
            if (Boolean.TRUE.equals(item.optional())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Combo cà phê chỉ gồm các thành phần bắt buộc, không hỗ trợ món tùy chọn");
            }
            if (!ids.add(item.coffeeId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Không được lặp sản phẩm trong combo");
            }
            validateDrink(item.coffeeId());
        }
        if (request.status() == ProductBundleStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dùng API activate sau khi tạo combo DRAFT");
        }
    }

    private void replaceItems(ProductBundle bundle, List<ProductBundleItemRequest> requests) {
        // The unique key includes soft-deleted rows. Reuse those rows when a coffee is selected again.
        Map<Long, ProductBundleItem> existing = new LinkedHashMap<>();
        if (bundle.getId() != null) {
            for (ProductBundleItem item : bundleItemRepository.findAllIncludingDeleted(bundle.getId())) {
                existing.putIfAbsent(item.getCoffee().getId(), item);
            }
        }
        for (ProductBundleItem item : bundle.getItems()) existing.putIfAbsent(item.getCoffee().getId(), item);
        Set<Long> coffeeIds = new LinkedHashSet<>();
        if (requests == null) requests = List.of();
        for (ProductBundleItemRequest request : requests) {
            if (!coffeeIds.add(request.coffeeId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Một sản phẩm không được lặp lại trong cùng combo: " + request.coffeeId());
            }
        }
        for (ProductBundleItem item : bundle.getItems()) {
            if (!coffeeIds.contains(item.getCoffee().getId())) item.softDelete();
        }
        bundle.getItems().removeIf(item -> !coffeeIds.contains(item.getCoffee().getId()));
        for (ProductBundleItemRequest request : requests) {
            ProductBundleItem item = existing.get(request.coffeeId());
            if (item == null) {
                bundle.getItems().add(toItem(bundle, request));
            } else {
                item.restore();
                applyItem(item, request);
                if (!bundle.getItems().contains(item)) bundle.getItems().add(item);
            }
        }
        bundle.getItems().sort(Comparator.comparing(ProductBundleItem::getDisplayOrder));
    }

    private ProductBundleItem toItem(ProductBundle bundle, ProductBundleItemRequest request) {
        ProductBundleItem item = new ProductBundleItem();
        item.setBundle(bundle);
        applyItem(item, request);
        return item;
    }

    private void applyItem(ProductBundleItem item, ProductBundleItemRequest request) {
        Coffee coffee = getCoffee(request.coffeeId());
        if (request.quantity() == null || request.quantity() < 1 || request.quantity() > 99) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Số lượng mỗi thành phần phải từ 1 đến 99");
        }
        if (!isSellable(coffee)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " hiện không còn bán được, không thể thêm vào combo");
        }
        if (!isDrink(coffee)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " không phải cà phê/đồ uống; combo chỉ được gồm các món uống");
        }
        if (Boolean.TRUE.equals(request.optional()) || blankToNull(request.choiceGroup()) != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Combo chỉ gồm từ " + MIN_BUNDLE_COMPONENTS + " đến " + MAX_BUNDLE_COMPONENTS
                            + " loại cà phê bắt buộc, không hỗ trợ món tùy chọn hoặc món thêm");
        }
        item.setCoffee(coffee);
        item.setQuantity(request.quantity());
        item.setOptional(false);
        item.setChoiceGroup(null);
        item.setDisplayOrder(request.displayOrder() == null ? 0 : request.displayOrder());
    }

    private void validateItemRequest(ProductBundleItemRequest request) {
        if (request == null || request.coffeeId() == null || request.coffeeId() <= 0
                || request.quantity() == null || request.quantity() < 1 || request.quantity() > 99) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Chọn một sản phẩm hợp lệ và nhập số lượng từ 1 đến 99");
        }
        if (Boolean.TRUE.equals(request.optional())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Combo cà phê chỉ gồm các thành phần bắt buộc, không hỗ trợ món tùy chọn");
        }
        if (request.displayOrder() != null && request.displayOrder() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thứ tự hiển thị không được âm");
        }
    }

    private void validateDrink(Long coffeeId) {
        Coffee coffee = getCoffee(coffeeId);
        if (coffee.getCategory() == null || coffee.getCategory().getProductType() != CategoryProductType.DRINK) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Combo chỉ nhận sản phẩm thuộc nhóm cà phê/đồ uống");
        }
        if (!hasActiveRecipe(coffeeId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    coffee.getName() + " cần có công thức đang áp dụng để tính nguyên liệu cho combo");
        }
    }

    private boolean hasAtLeastTwoDifferentRequiredDrinks(ProductBundle bundle) {
        List<ProductBundleItem> items = bundle.getItems();
        return items.size() >= MIN_BUNDLE_COMPONENTS
                && items.size() <= MAX_BUNDLE_COMPONENTS
                && items.stream().map(item -> item.getCoffee().getId()).distinct().count() == items.size()
                && items.stream().allMatch(item -> !item.isOptional()
                && item.getCoffee().getCategory() != null
                && item.getCoffee().getCategory().getProductType() == CategoryProductType.DRINK);
    }

    private boolean isSellableDrink(Coffee coffee) {
        return coffee != null
                && coffee.getCategory() != null
                && coffee.getCategory().getProductType() == CategoryProductType.DRINK
                && coffee.getStatus() == CoffeeStatus.AVAILABLE
                && !coffee.isAutoSoldOut()
                && hasActiveRecipe(coffee.getId());
    }

    private boolean isSellable(Coffee coffee) {
        return coffee != null
                && coffee.getStatus() == CoffeeStatus.AVAILABLE
                && !coffee.isAutoSoldOut();
    }

    private boolean isDrink(Coffee coffee) {
        return coffee != null
                && coffee.getCategory() != null
                && coffee.getCategory().getProductType() == CategoryProductType.DRINK;
    }

    private boolean hasActiveRecipe(Long coffeeId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM public.recipes
                WHERE coffee_id = ? AND is_active = true AND del_flag = false
                """, Integer.class, coffeeId);
        return count != null && count > 0;
    }

    private ProductBundle getBundle(Long id) {
        return bundleRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy combo: " + id));
    }

    private ProductBundleItem findItem(ProductBundle bundle, Long itemId) {
        return bundle.getItems().stream()
                .filter(item -> item.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy sản phẩm trong combo: " + itemId));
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
    }

    private Map<Long, SalesSummary> salesByCoffee(List<Long> coffeeIds, LocalDateTime from, LocalDateTime to) {
        if (coffeeIds.isEmpty()) {
            return Map.of();
        }
        List<?> rows = entityManager.createNativeQuery("""
                        select oi.coffee_id,
                               coalesce(sum(oi.quantity), 0) as total_quantity,
                               coalesce(sum(oi.line_total), 0) as total_revenue
                        from order_items oi
                        join orders o on o.id = oi.order_id
                        where oi.coffee_id in (:coffeeIds)
                          and oi.del_flag = false
                          and o.del_flag = false
                          and o.status = 'COMPLETED'
                          and (:fromDate is null or o.ordered_at >= :fromDate)
                          and (:toDate is null or o.ordered_at <= :toDate)
                        group by oi.coffee_id
                        """)
                .setParameter("coffeeIds", coffeeIds)
                .setParameter("fromDate", from)
                .setParameter("toDate", to)
                .getResultList();

        Map<Long, SalesSummary> result = new HashMap<>();
        for (Object row : rows) {
            Object[] columns = (Object[]) row;
            Long coffeeId = asLong(columns[0]);
            Integer quantity = asInteger(columns[1]);
            BigDecimal revenue = (BigDecimal) columns[2];
            result.put(coffeeId, new SalesSummary(quantity, revenue));
        }
        return result;
    }

    private Long asLong(Object value) {
        if (value instanceof BigInteger bigInteger) {
            return bigInteger.longValue();
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.valueOf(value.toString());
    }

    private Integer asInteger(Object value) {
        if (value instanceof BigInteger bigInteger) {
            return bigInteger.intValue();
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.valueOf(value.toString());
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private record SalesSummary(Integer quantity, BigDecimal revenue) {
        private static final SalesSummary ZERO = new SalesSummary(0, BigDecimal.ZERO);
    }
}
