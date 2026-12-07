package com.coffeeshop.service;

import com.coffeeshop.dto.request.CoffeeRequest;
import com.coffeeshop.dto.response.CoffeeResponse;
import com.coffeeshop.dto.response.MenuResponse;
import com.coffeeshop.entity.Coffee;
import com.coffeeshop.entity.enums.CoffeeStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.CategoryRepository;
import com.coffeeshop.repository.CoffeeRepository;
import com.coffeeshop.repository.PromotionRepository;
import com.coffeeshop.repository.RecipeRepository;
import com.coffeeshop.security.CurrentUser;
import com.coffeeshop.security.Perm;
import org.springframework.security.access.AccessDeniedException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CoffeeService {

    private final CoffeeRepository coffeeRepository;
    private final CategoryService categoryService;
    private final CategoryRepository categoryRepository;
    private final PromotionRepository promotionRepository;
    private final PricingService pricingService;
    private final ImageService imageService;
    private final RecipeRepository recipeRepository;
    private final JdbcTemplate jdbc;

    @Transactional(readOnly = true)
    public List<CoffeeResponse> findAll() {
        Set<Long> withRecipe = recipeRepository.findAllActiveWithMaterials().stream()
                .map(r -> r.getCoffee().getId()).collect(Collectors.toSet());
        return coffeeRepository.findAllByOrderByNameAsc().stream()
                .map(c -> CoffeeResponse.from(c, withRecipe.contains(c.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public CoffeeResponse findById(Long id) {
        return toResponse(get(id));
    }

    @Transactional
    public CoffeeResponse create(CoffeeRequest request) {
        Coffee coffee = Coffee.builder().build();
        apply(coffee, request);
        coffee = coffeeRepository.save(coffee);
        ensureCode(coffee);
        return toResponse(coffee);
    }

    @Transactional
    public CoffeeResponse update(Long id, CoffeeRequest request) {
        Coffee coffee = get(id);
        var previousPrice = coffee.getPrice();
        apply(coffee, request);
        if (previousPrice == null || previousPrice.compareTo(coffee.getPrice()) != 0) {
            pauseActiveBundlesContainingCoffee(id);
        }
        ensureCode(coffee);
        return toResponse(coffee);
    }

    @Transactional
    public CoffeeResponse updateStatus(Long id, CoffeeStatus status) {
        Coffee coffee = get(id);
        if ((status == CoffeeStatus.DISCONTINUED || coffee.getStatus() == CoffeeStatus.DISCONTINUED)
                && !CurrentUser.principal().getPermissions().contains(Perm.MENU_EDIT)) {
            throw new AccessDeniedException("Cần quyền sửa thực đơn để ngừng bán / bán lại món");
        }
        coffee.setStatus(status);
        coffee.setAutoSoldOut(false); // nhân viên tự đổi: hệ thống không tự mở bán lại
        return toResponse(coffee);
    }

    @Transactional
    public void delete(Long id) {
        Coffee coffee = get(id);
        if (coffeeRepository.isReferenced(id)) {
            throw new BadRequestException("Không thể xóa \"" + coffee.getName()
                    + "\": món đã có trong đơn hàng, giỏ hàng, gói giao định kỳ hoặc đợt giảm giá. Hãy chuyển sang \"Ngừng bán\".");
        }
        coffee.softDelete();
    }

    /** Public menu: AVAILABLE and SOLD_OUT coffees are shown, HIDDEN / DISCONTINUED are not. */
    @Transactional(readOnly = true)
    public MenuResponse menu() {
        LocalDateTime now = LocalDateTime.now();
        Map<Long, List<Coffee>> byCategory = coffeeRepository
                .findByStatusInOrderByNameAsc(List.of(CoffeeStatus.AVAILABLE, CoffeeStatus.SOLD_OUT)).stream()
                .collect(Collectors.groupingBy(c -> c.getCategory().getId()));
        var coffeePromos = pricingService.runningCoffeePromotions(now);

        List<MenuResponse.MenuCategory> categories = new ArrayList<>();
        for (var category : categoryRepository.findAllByOrderByDisplayOrderAscNameAsc()) {
            List<Coffee> coffees = byCategory.getOrDefault(category.getId(), List.of());
            if (coffees.isEmpty()) continue;
            categories.add(new MenuResponse.MenuCategory(category.getId(), category.getName(),
                    category.getDescription(), coffees.stream().map(c -> {
                        var best = pricingService.bestCoffeePrice(c, 1, coffeePromos.getOrDefault(c.getId(), List.of()));
                        return new MenuResponse.MenuCoffee(c.getId(), c.getName(), c.imageSrc(), c.getDescription(),
                                c.getPrice(), best == null ? null : best.price(),
                                best == null ? null : best.item().getPromotion().getName(),
                                c.getStatus() == CoffeeStatus.AVAILABLE);
                    }).toList()));
        }
        var orderPromos = promotionRepository.findRunningOrderPromotions(now).stream()
                .map(p -> new MenuResponse.OrderPromotion(p.getId(), p.getName(), p.getDescription(),
                        p.getDiscountType() == null ? "PERCENTAGE" : p.getDiscountType().name(),
                        p.getDiscountPercent(), p.getMinOrderAmount(), p.getEndDate()))
                .toList();
        return new MenuResponse(categories, orderPromos);
    }

    Coffee get(Long id) {
        return coffeeRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cà phê: " + id));
    }

    /** Món chưa có mã: SP + id (SP001…); trùng với mã ai đó tự đặt thì thêm hậu tố -2, -3… */
    private void ensureCode(Coffee coffee) {
        if (coffee.getCode() != null) return;
        String code = "SP%03d".formatted(coffee.getId());
        for (int n = 2; coffeeRepository.existsByCodeIgnoreCase(code); n++) code = "SP%03d-%d".formatted(coffee.getId(), n);
        coffee.setCode(code);
    }

    private CoffeeResponse toResponse(Coffee coffee) {
        return CoffeeResponse.from(coffee, coffee.getId() != null && recipeRepository.existsByCoffeeIdAndActiveTrue(coffee.getId()));
    }

    /** Pause active bundles atomically when one of their component coffee prices changes. */
    private void pauseActiveBundlesContainingCoffee(Long coffeeId) {
        jdbc.update("""
                UPDATE public.product_bundles AS bundle
                SET status = 'PAUSED', updated_by = ?, updated_at = CURRENT_TIMESTAMP
                WHERE bundle.del_flag = false
                  AND bundle.status = 'ACTIVE'
                  AND EXISTS (
                      SELECT 1
                      FROM public.product_bundle_items AS item
                      WHERE item.bundle_id = bundle.id
                        AND item.coffee_id = ?
                        AND item.del_flag = false
                  )
                """, CurrentUser.username(), coffeeId);
    }

    private void apply(Coffee coffee, CoffeeRequest request) {
        coffee.setCategory(categoryService.get(request.categoryId()));
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(coffee.getName()) && coffeeRepository.existsByNameIgnoreCase(name)) {
            throw new BadRequestException("Món đã có trong thực đơn: " + name);
        }
        coffee.setName(name);
        // mã trống: giữ mã đang có (món mới thì tự sinh sau khi lưu)
        String code = request.code() == null || request.code().isBlank() ? null : request.code().trim().toUpperCase();
        if (code != null && !code.equalsIgnoreCase(coffee.getCode())) {
            if (coffeeRepository.existsByCodeIgnoreCase(code)) throw new BadRequestException("Mã sản phẩm đã dùng cho món khác: " + code);
            coffee.setCode(code);
        }
        Long oldImage = coffee.getImageId();
        if (request.imageId() != null) imageService.requireExists(request.imageId());
        coffee.setImageId(request.imageId());
        coffee.setImageUrl(request.imageId() != null ? null : request.imageUrl());
        if (oldImage != null && !oldImage.equals(request.imageId())) imageService.discardIfUnused(oldImage, coffee.getId());
        coffee.setPrice(request.price());
        coffee.setDescription(request.description());
        if (request.status() != null && request.status() != coffee.getStatus()) {
            coffee.setStatus(request.status());
            coffee.setAutoSoldOut(false);
        }
    }
}
