package com.coffeeshop.promotions.service;

import com.coffeeshop.promotions.dto.request.PromotionItemRequest;
import com.coffeeshop.promotions.dto.request.PromotionRequest;
import com.coffeeshop.promotions.dto.response.*;
import com.coffeeshop.promotions.entity.*;
import com.coffeeshop.promotions.entity.enums.AutoActivationStatus;
import com.coffeeshop.promotions.entity.enums.PromotionScope;
import com.coffeeshop.promotions.entity.enums.PromotionStatus;
import com.coffeeshop.promotions.entity.enums.PromotionType;
import com.coffeeshop.promotions.entity.enums.VoucherStatus;
import com.coffeeshop.promotions.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PromotionService {

    private static final String PROMOTION_CODE_PREFIX = "PM_";

    private final PromotionRepository promotionRepository;
    private final CoffeeRepository coffeeRepository;
    private final OrderRepository orderRepository;
    private final VoucherDetailRepository voucherDetailRepository;

    @Transactional(readOnly = true)
    public List<PromotionResponse> findAll() {
        return promotionRepository.findAll().stream()
                .sorted(Comparator.comparingInt((Promotion p) -> getStatusPriority(p.getStatus())))
                .map(PromotionResponse::new)
                .collect(Collectors.toList());
    }

    private int getStatusPriority(PromotionStatus status) {
        if (status == null) return 5;
        switch (status) {
            case ACTIVE:
                return 1;
            case PAUSED:
                return 2;
            case DRAFT:
                return 3;
            case ENDED:
            default:
                return 4;
        }
    }

    @Transactional(readOnly = true)
    public PromotionResponse findById(Long id) {
        Promotion promotion = findPromotionById(id);
        return new PromotionResponse(promotion);
    }

    @Transactional
    public PromotionResponse create(PromotionRequest request) {
        validatePeriod(request);

        PromotionScope scope = request.getApplyScope() != null ? request.getApplyScope() : PromotionScope.ORDER;
        AutoActivationStatus autoStatus = resolveAutoActivationStatus(request.getAutoActivationStatus());

        Promotion promotion = Promotion.builder()
                .code(resolvePromotionCode(request.getCode()))
                .name(request.getName() != null ? request.getName().trim() : null)
                .description(request.getDescription())
                .applyScope(scope)
                .discountType(request.getDiscountType())
                .discountPercent(request.getDiscountPercent())
                .quantity(0)
                .maxQuantity(Math.max(0, request.getMaxQuantity()))
                .minOrderAmount(request.getMinOrderAmount())
                .maxOrderAmount(request.getMaxOrderAmount())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .status(PromotionStatus.DRAFT)
                .autoActivationStatus(autoStatus)
                .build();

        syncPromotionItems(promotion, request.getItems(), false);
        recalculateQuantitiesByScope(promotion, request.getQuantity(), request.getMaxQuantity());

        Promotion saved = promotionRepository.save(promotion);
        return new PromotionResponse(saved);
    }

    @Transactional
    public PromotionResponse update(Long id, PromotionRequest request) {
        validatePeriod(request);
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() == PromotionStatus.ACTIVE || promotion.getStatus() == PromotionStatus.ENDED) {
            throw new RuntimeException("Chỉ có thể sửa chương trình ở trạng thái DRAFT hoặc PAUSED");
        }

        if (promotion.getCode() == null || promotion.getCode().isBlank()) {
            promotion.setCode(resolvePromotionCode(request.getCode()));
        }

        PromotionScope scope = request.getApplyScope() != null ? request.getApplyScope() : promotion.getApplyScope();

        promotion.setName(request.getName() != null ? request.getName().trim() : null);
        promotion.setDescription(request.getDescription());
        promotion.setApplyScope(scope);
        promotion.setDiscountType(request.getDiscountType());
        promotion.setDiscountPercent(request.getDiscountPercent());
        promotion.setMinOrderAmount(request.getMinOrderAmount());
        promotion.setMaxOrderAmount(request.getMaxOrderAmount());
        promotion.setStartDate(request.getStartDate());
        promotion.setEndDate(request.getEndDate());
        promotion.setAutoActivationStatus(resolveAutoActivationStatus(request.getAutoActivationStatus()));

        syncPromotionItems(promotion, request.getItems(), true);
        recalculateQuantitiesByScope(promotion, request.getQuantity(), request.getMaxQuantity());

        Promotion updated = promotionRepository.save(promotion);
        return new PromotionResponse(updated);
    }

    private void syncPromotionItems(Promotion promotion, List<PromotionItemRequest> items, boolean isUpdate) {
        if (promotion.getApplyScope() != PromotionScope.COFFEE || items == null) {
            promotion.getPromotionItems().clear();
            return;
        }

        if (isUpdate) {
            Set<Long> requestedIds = items.stream()
                    .map(PromotionItemRequest::getId)
                    .filter(itemId -> itemId != null)
                    .collect(Collectors.toSet());

            promotion.getPromotionItems().removeIf(item -> item.getId() != null && !requestedIds.contains(item.getId()));
            promotionRepository.flush();
        }

        for (PromotionItemRequest itemReq : items) {
            Coffee coffee = findCoffeeById(itemReq.getCoffeeId());
            int soldQty = itemReq.getSoldQuantity() != null ? itemReq.getSoldQuantity() : 0;
            int maxQty = itemReq.getMaxQuantity() != null ? itemReq.getMaxQuantity() : 0;

            if (isUpdate && itemReq.getId() != null) {
                PromotionItem existingItem = promotion.getPromotionItems().stream()
                        .filter(i -> i.getId().equals(itemReq.getId()))
                        .findFirst()
                        .orElseThrow(() -> new RuntimeException("PromotionItem not found with id: " + itemReq.getId()));

                existingItem.setCoffee(coffee);
                existingItem.setCustomDiscount(itemReq.getCustomDiscount());
                existingItem.setSalePrice(itemReq.getSalePrice());
                existingItem.setMaxQuantity(maxQty);
                if (itemReq.getSoldQuantity() != null) {
                    existingItem.setSoldQuantity(soldQty);
                }
            } else {
                PromotionItem newItem = PromotionItem.builder()
                        .coffee(coffee)
                        .customDiscount(itemReq.getCustomDiscount())
                        .salePrice(itemReq.getSalePrice())
                        .maxQuantity(maxQty)
                        .soldQuantity(soldQty)
                        .build();

                promotion.addPromotionItem(newItem);
            }
        }
    }

    private void recalculateQuantitiesByScope(Promotion promotion, int requestedQuantity, int requestedMaxQuantity) {
        if (promotion.getApplyScope() == PromotionScope.COFFEE) {
            int totalSold = 0;
            int totalMax = 0;

            if (promotion.getPromotionItems() != null) {
                for (PromotionItem item : promotion.getPromotionItems()) {
                    totalSold += item.getSoldQuantity() != null ? item.getSoldQuantity() : 0;
                    totalMax += item.getMaxQuantity() != null ? item.getMaxQuantity() : 0;
                }
            }

            promotion.setQuantity(totalSold);
            promotion.setMaxQuantity(totalMax);
            return;
        }

        promotion.setQuantity(Math.max(0, requestedQuantity));
        promotion.setMaxQuantity(Math.max(0, requestedMaxQuantity));
    }

    private LocalDateTime parseFromDate(String fromStr) {
        return (fromStr != null && !fromStr.isEmpty())
                ? LocalDate.parse(fromStr).atStartOfDay()
                : LocalDateTime.now().minusDays(30);
    }

    private LocalDateTime parseToDate(String toStr) {
        return (toStr != null && !toStr.isEmpty())
                ? LocalDate.parse(toStr).atTime(23, 59, 59)
                : LocalDateTime.now();
    }

    private List<PromotionStat> buildPromotionStats(LocalDateTime fromDate, LocalDateTime toDate) {
        Set<PromotionStatus> allowedStatuses = Set.of(
                PromotionStatus.ACTIVE,
                PromotionStatus.PAUSED,
                PromotionStatus.ENDED
        );

        return promotionRepository.findAll().stream()
                .filter(promo -> allowedStatuses.contains(promo.getStatus()))
                .map(promo -> calculateSinglePromotionStat(promo, fromDate, toDate))
                .collect(Collectors.toList());
    }

    private PromotionStat calculateSinglePromotionStat(
            Promotion promo,
            LocalDateTime fromDate,
            LocalDateTime toDate
    ) {
        Long rawOrders = orderRepository.countOrdersByPromotion(promo.getId(), fromDate, toDate);
        BigDecimal rawRevenue = orderRepository.sumRevenueByPromotion(promo.getId(), fromDate, toDate);
        BigDecimal rawDiscount = orderRepository.sumDiscountAmountByPromotion(promo.getId(), fromDate, toDate);

        long orders = (rawOrders != null) ? rawOrders : 0L;
        BigDecimal revenue = (rawRevenue != null) ? rawRevenue : BigDecimal.ZERO;
        BigDecimal discountTotal = (rawDiscount != null) ? rawDiscount : BigDecimal.ZERO;

        BigDecimal avgOrderValue = orders > 0
                ? revenue.divide(BigDecimal.valueOf(orders), 2)
                : BigDecimal.ZERO;

        BigDecimal roi = BigDecimal.ZERO;
        if (discountTotal.compareTo(BigDecimal.ZERO) > 0) {
            roi = revenue.subtract(discountTotal)
                    .divide(discountTotal, 4)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2);
        }

        return PromotionStat.builder()
                .id(promo.getId())
                .name(promo.getName())
                .status(promo.getStatus())
                .orders(orders)
                .revenue(revenue)
                .discountTotal(discountTotal)
                .avgOrderValue(avgOrderValue)
                .roi(roi)
                .build();
    }

    private VoucherStat buildVoucherStat(LocalDateTime fromDate, LocalDateTime toDate) {
        long issued = voucherDetailRepository.countByStatus(VoucherStatus.ISSUED);
        long used = voucherDetailRepository.countByStatus(VoucherStatus.USED);
        long expired = voucherDetailRepository.countByStatus(VoucherStatus.EXPIRED);

        BigDecimal voucherDiscountTotal = orderRepository.sumVoucherDiscount(fromDate, toDate);
        double usageRate = issued > 0 ? ((double) used / issued) * 100.0 : 0.0;

        return VoucherStat.builder()
                .issued(issued)
                .used(used)
                .expired(expired)
                .usageRate(Math.round(usageRate * 10.0) / 10.0)
                .discountTotal(voucherDiscountTotal != null ? voucherDiscountTotal : BigDecimal.ZERO)
                .build();
    }

    private BaselineStat buildBaselineStat(LocalDateTime fromDate, LocalDateTime toDate) {
        BigDecimal avgVoucher = orderRepository.avgOrderValueWithVoucher(fromDate, toDate);

        return BaselineStat.builder()
                .avgOrderValue(avgVoucher != null ? avgVoucher : BigDecimal.ZERO)
                .ordersPerDay(new BigDecimal("25"))
                .build();
    }

    @Transactional
    public void delete(Long id) {
        Promotion promotion = findPromotionById(id);
        for (PromotionItem item : promotion.getPromotionItems()) {
            item.setDelFlag(true);
        }
        promotionRepository.delete(promotion);
    }

    private Promotion findPromotionById(Long id) {
        return promotionRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Promotion not found with id: " + id));
    }

    private Coffee findCoffeeById(Long coffeeId) {
        return coffeeRepository.findById(coffeeId)
                .orElseThrow(() -> new RuntimeException("Coffee not found with id: " + coffeeId));
    }

    @Transactional
    public void tinhToanGiaTri(Promotion promotion) {
        PromotionType type = promotion.getDiscountType();

        for (PromotionItem item : promotion.getPromotionItems()) {
            Coffee coffee = item.getCoffee();
            if (coffee == null || coffee.getPrice() == null) {
                continue;
            }

            BigDecimal giaGoc = coffee.getPrice();
            BigDecimal giaBan = giaGoc;
            BigDecimal discountValue = item.getCustomDiscount();
            BigDecimal salePercentage = BigDecimal.ZERO;

            if (discountValue == null && type != PromotionType.SPECIAL) {
                continue;
            }

            switch (type) {
                case PERCENTAGE:
                    salePercentage = discountValue;
                    BigDecimal percentFactor = discountValue.multiply(new BigDecimal("0.01"));
                    giaBan = giaGoc.multiply(BigDecimal.ONE.subtract(percentFactor));
                    break;

                case FIXED_AMOUNT:
                    giaBan = giaGoc.subtract(discountValue);
                    salePercentage = BigDecimal.ZERO;
                    break;

                case SPECIAL:
                    BigDecimal specialPrice = item.getSalePrice() != null ? item.getSalePrice() : discountValue;
                    if (specialPrice != null) {
                        giaBan = specialPrice;
                    }
                    salePercentage = BigDecimal.ZERO;
                    break;
            }

            if (giaBan.compareTo(BigDecimal.ZERO) < 0) {
                giaBan = BigDecimal.ZERO;
            }
            if (giaBan.compareTo(giaGoc) > 0) {
                giaBan = giaGoc;
            }

            coffee.updatePricing(giaBan, salePercentage);
        }
    }

    @Transactional
    public PromotionResponse setAutoActivation(Long id, boolean enabled) {
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() != PromotionStatus.DRAFT) {
            throw new RuntimeException("Chỉ có thể đổi cấu hình kích hoạt tự động khi chương trình ở trạng thái DRAFT");
        }
        if (enabled && promotion.getStartDate() == null) {
            throw new RuntimeException("Cần có ngày bắt đầu để bật kích hoạt tự động");
        }

        promotion.setAutoActivationStatus(enabled ? AutoActivationStatus.ENABLED : AutoActivationStatus.DISABLED);
        Promotion saved = promotionRepository.save(promotion);
        return new PromotionResponse(saved);
    }

    @Transactional
    public void activePromotion(Long id) {
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() != PromotionStatus.DRAFT && promotion.getStatus() != PromotionStatus.PAUSED) {
            throw new RuntimeException("Chỉ có thể kích hoạt chương trình ở trạng thái DRAFT và PAUSED");
        }

        LocalDateTime now = LocalDateTime.now();
        if (promotion.getStartDate() == null || promotion.getEndDate() == null) {
            throw new RuntimeException("Chưa thiết lập thời gian bắt đầu hoặc kết thúc cho chương trình");
        }

        if (now.isBefore(promotion.getStartDate()) || now.isAfter(promotion.getEndDate())) {
            throw new RuntimeException("Không thể kích hoạt: Chương trình không nằm trong thời gian hiệu lực hiện tại");
        }

        promotion.setStatus(PromotionStatus.ACTIVE);

        if (promotion.getApplyScope() == PromotionScope.COFFEE) {
            tinhToanGiaTri(promotion);
        }

        promotionRepository.save(promotion);
    }

    @Transactional
    public void pausePromotion(Long id) {
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() != PromotionStatus.ACTIVE) {
            throw new RuntimeException("Chỉ có thể tạm ngừng chương trình khuyến mãi đang ở trạng thái ACTIVE");
        }

        LocalDateTime now = LocalDateTime.now();
        if (promotion.getStartDate() == null || promotion.getEndDate() == null) {
            throw new RuntimeException("Chưa thiết lập thời gian bắt đầu hoặc kết thúc cho chương trình");
        }

        if (now.isBefore(promotion.getStartDate()) || now.isAfter(promotion.getEndDate())) {
            throw new RuntimeException("Không thể tạm ngừng: Chương trình không nằm trong khoảng thời gian hiệu lực (startDate - endDate)");
        }

        promotion.setStatus(PromotionStatus.PAUSED);

        if (promotion.getApplyScope() == PromotionScope.COFFEE && promotion.getPromotionItems() != null) {
            for (PromotionItem item : promotion.getPromotionItems()) {
                Coffee coffee = item.getCoffee();
                if (coffee != null) {
                    coffee.resetSalePrice();
                    coffeeRepository.save(coffee);
                }
            }
        }

        promotionRepository.save(promotion);
    }

    @Transactional
    public void endPromotion(Long id) {
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() != PromotionStatus.ACTIVE && promotion.getStatus() != PromotionStatus.PAUSED) {
            throw new RuntimeException("Chỉ có thể kết thúc chương trình khuyến mãi đang ở trạng thái ACTIVE hoặc PAUSED");
        }

        if (promotion.getStartDate() == null || promotion.getEndDate() == null) {
            throw new RuntimeException("Chưa thiết lập thời gian bắt đầu hoặc kết thúc cho chương trình");
        }

        promotion.setStatus(PromotionStatus.ENDED);

        if (promotion.getApplyScope() == PromotionScope.COFFEE && promotion.getPromotionItems() != null) {
            for (PromotionItem item : promotion.getPromotionItems()) {
                Coffee coffee = item.getCoffee();
                if (coffee != null) {
                    coffee.resetSalePrice();
                }
            }
        }

        promotionRepository.save(promotion);
    }

    @Transactional
    public PromotionResponse clonePromotion(Long id) {
        Promotion promotion = findPromotionById(id);



        Promotion clonedPromotion = Promotion.builder()
                .code(resolvePromotionCode(null))
                .name(promotion.getName())
                .description(promotion.getDescription())
                .applyScope(promotion.getApplyScope())
                .discountType(promotion.getDiscountType())
                .discountPercent(promotion.getDiscountPercent())
                .quantity(0)
                .maxQuantity(Math.max(0, promotion.getMaxQuantity()))
                .minOrderAmount(promotion.getMinOrderAmount())
                .maxOrderAmount(promotion.getMaxOrderAmount())
                .startDate(promotion.getStartDate())
                .endDate(promotion.getEndDate())
                .status(PromotionStatus.DRAFT)
                .autoActivationStatus(AutoActivationStatus.DISABLED)
                .build();

        if (promotion.getPromotionItems() != null) {
            for (PromotionItem originalItem : promotion.getPromotionItems()) {
                PromotionItem clonedItem = PromotionItem.builder()
                        .coffee(originalItem.getCoffee())
                        .customDiscount(originalItem.getCustomDiscount())
                        .salePrice(originalItem.getSalePrice())
                        .maxQuantity(originalItem.getMaxQuantity() != null ? originalItem.getMaxQuantity() : 0)
                        .soldQuantity(0)
                        .build();

                clonedPromotion.addPromotionItem(clonedItem);
            }
        }

        recalculateQuantitiesByScope(clonedPromotion, 0, clonedPromotion.getMaxQuantity());

        Promotion savedPromotion = promotionRepository.save(clonedPromotion);
        return new PromotionResponse(savedPromotion);
    }

    @Transactional
    public void removePromotion(Long id) {
        Promotion promotion = findPromotionById(id);

        if (promotion.getStatus() != PromotionStatus.DRAFT) {
            throw new RuntimeException("Chỉ có thể xóa chương trình khuyến mãi đang ở trạng thái DRAFT");
        }

        if (promotion.getPromotionItems() != null) {
            for (PromotionItem item : promotion.getPromotionItems()) {
                item.setDelFlag(true);
            }
        }

        promotionRepository.delete(promotion);
    }

    @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void autoActivePromotion() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        List<Promotion> draftPromotions = promotionRepository.findByStatusIn(List.of(PromotionStatus.DRAFT));

        List<Promotion> toActivate = new ArrayList<>();
        for (Promotion promo : draftPromotions) {
            boolean autoEnabled = promo.getAutoActivationStatus() == AutoActivationStatus.ENABLED;
            boolean inRange = promo.getStartDate() != null
                    && !now.isBefore(promo.getStartDate())
                    && (promo.getEndDate() == null || !now.isAfter(promo.getEndDate()));

            if (autoEnabled && inRange) {
                promo.setStatus(PromotionStatus.ACTIVE);
                if (promo.getApplyScope() == PromotionScope.COFFEE) {
                    tinhToanGiaTri(promo);
                }
                toActivate.add(promo);
            }
        }

        if (!toActivate.isEmpty()) {
            promotionRepository.saveAll(toActivate);
        }
    }

    @Scheduled(cron = "1 * * * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void autoEndExpiredPromotions() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        List<Promotion> activeOrPausedPromotions = promotionRepository.findByStatusIn(
                List.of(PromotionStatus.ACTIVE, PromotionStatus.PAUSED)
        );

        List<Promotion> expiredPromotions = new ArrayList<>();
        for (Promotion promo : activeOrPausedPromotions) {
            if (promo.getEndDate() != null && now.isAfter(promo.getEndDate())) {
                promo.setStatus(PromotionStatus.ENDED);
                resetCoffeeSalePricesIfNeeded(promo);
                expiredPromotions.add(promo);
            }
        }

        if (!expiredPromotions.isEmpty()) {
            promotionRepository.saveAll(expiredPromotions);
        }
    }

    private void resetCoffeeSalePricesIfNeeded(Promotion promo) {
        if (promo.getApplyScope() == PromotionScope.COFFEE && promo.getPromotionItems() != null) {
            for (PromotionItem item : promo.getPromotionItems()) {
                Coffee coffee = item.getCoffee();
                if (coffee != null) {
                    coffee.resetSalePrice();
                }
            }
        }
    }

    private String resolvePromotionCode(String requestedCode) {
        String normalized = normalizeCode(requestedCode);

        if (normalized != null && !normalized.isEmpty()) {
            if (!promotionRepository.existsByCodeIgnoreCase(normalized)) {
                return normalized;
            }
            return nextAvailableCodeWithBase(normalized);
        }

        int maxNumber = 0;
        List<Promotion> existing = promotionRepository.findByCodeStartingWithIgnoreCase(PROMOTION_CODE_PREFIX);
        for (Promotion promo : existing) {
            String code = promo.getCode();
            if (code == null) continue;
            String upper = code.trim().toUpperCase();
            if (upper.startsWith(PROMOTION_CODE_PREFIX)) {
                String suffix = upper.substring(PROMOTION_CODE_PREFIX.length());
                if (suffix.matches("\\d+")) {
                    int num = Integer.parseInt(suffix);
                    if (num > maxNumber) {
                        maxNumber = num;
                    }
                }
            }
        }

        int next = maxNumber + 1;
        String candidate = String.format("%s%03d", PROMOTION_CODE_PREFIX, next);
        while (promotionRepository.existsByCodeIgnoreCase(candidate)) {
            next++;
            candidate = String.format("%s%03d", PROMOTION_CODE_PREFIX, next);
        }
        return candidate;
    }

    private String nextAvailableCodeWithBase(String baseCode) {
        if (baseCode.matches("^([A-Z]+_?)(\\d+)$")) {
            int lastDigitIdx = baseCode.length();
            while (lastDigitIdx > 0 && Character.isDigit(baseCode.charAt(lastDigitIdx - 1))) {
                lastDigitIdx--;
            }
            String prefix = baseCode.substring(0, lastDigitIdx);
            String digits = baseCode.substring(lastDigitIdx);
            int width = Math.max(3, digits.length());
            int current = Integer.parseInt(digits);

            int next = current + 1;
            String candidate = String.format("%s%0" + width + "d", prefix, next);
            while (promotionRepository.existsByCodeIgnoreCase(candidate)) {
                next++;
                candidate = String.format("%s%0" + width + "d", prefix, next);
            }
            return candidate;
        }

        int suffix = 1;
        String candidate = baseCode + "_" + suffix;
        while (promotionRepository.existsByCodeIgnoreCase(candidate)) {
            suffix++;
            candidate = baseCode + "_" + suffix;
        }
        return candidate;
    }

    private AutoActivationStatus resolveAutoActivationStatus(AutoActivationStatus status) {
        return status != null ? status : AutoActivationStatus.DISABLED;
    }

    private String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase();
    }

    private static void validatePeriod(PromotionRequest request) {
        if (request.getStartDate() == null || request.getEndDate() == null) {
            throw new IllegalArgumentException("Vui lòng nhập thời gian bắt đầu và kết thúc của đợt giảm giá");
        }
        if (!request.getEndDate().isAfter(request.getStartDate())) {
            throw new IllegalArgumentException("Thời gian kết thúc phải sau thời gian bắt đầu");
        }
    }

    @Transactional(readOnly = true)
    public List<Object[]> exportRows(
            PromotionScope applyScope,
            PromotionType discountType,
            PromotionStatus status,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String keyword) {

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy");
        String normalizedKeyword = keyword == null ? "" : keyword.trim().toLowerCase();

        return promotionRepository.findAll().stream()
                .sorted(Comparator.comparingInt((Promotion p) -> getStatusPriority(p.getStatus())))
                .filter(p -> applyScope == null || applyScope.equals(p.getApplyScope()))
                .filter(p -> discountType == null || discountType.equals(p.getDiscountType()))
                .filter(p -> status == null || status.equals(p.getStatus()))
                .filter(p -> matchesPromotionDateRange(p, startDate, endDate))
                .filter(p -> normalizedKeyword.isEmpty()
                        || containsIgnoreCase(p.getCode(), normalizedKeyword)
                        || containsIgnoreCase(p.getName(), normalizedKeyword)
                        || containsIgnoreCase(p.getDescription(), normalizedKeyword))
                .map(p -> new Object[]{
                        p.getId(),
                        p.getCode(),
                        p.getName(),
                        p.getDescription(),
                        p.getApplyScope() != null ? p.getApplyScope().name() : null,
                        p.getDiscountType() != null ? p.getDiscountType().name() : null,
                        p.getDiscountPercent(),
                        p.getMinOrderAmount(),
                        p.getMaxOrderAmount(),
                        p.getQuantity(),
                        p.getMaxQuantity(),
                        p.getStartDate() != null ? p.getStartDate().format(formatter) : null,
                        p.getEndDate() != null ? p.getEndDate().format(formatter) : null,
                        p.getStatus() != null ? p.getStatus().name() : null,
                        p.getAutoActivationStatus() != null ? p.getAutoActivationStatus().name() : null
                })
                .toList();
    }

    private boolean matchesPromotionDateRange(Promotion p, LocalDateTime from, LocalDateTime to) {
        if (from == null && to == null) {
            return true;
        }
        if (p.getStartDate() == null || p.getEndDate() == null) {
            return false;
        }
        boolean notBeforeFrom = from == null || !p.getEndDate().isBefore(from);
        boolean notAfterTo = to == null || !p.getStartDate().isAfter(to);
        return notBeforeFrom && notAfterTo;
    }

    private boolean containsIgnoreCase(String value, String keyword) {
        return value != null && value.toLowerCase().contains(keyword);
    }

}
