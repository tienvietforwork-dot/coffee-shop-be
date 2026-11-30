package com.coffeeshop.service;

import com.coffeeshop.dto.request.CategoryRequest;
import com.coffeeshop.dto.response.CategoryResponse;
import com.coffeeshop.entity.Category;
import com.coffeeshop.entity.enums.CoffeeStatus;
import com.coffeeshop.exception.BadRequestException;
import com.coffeeshop.exception.ResourceNotFoundException;
import com.coffeeshop.repository.CategoryRepository;
import com.coffeeshop.repository.CoffeeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final CoffeeRepository coffeeRepository;

    @Transactional(readOnly = true)
    public List<CategoryResponse> findAll() {
        Map<Long, Map<CoffeeStatus, Long>> counts = coffeeCounts();
        return categoryRepository.findAllByOrderByDisplayOrderAscNameAsc().stream()
                .map(c -> CategoryResponse.from(c, counts.getOrDefault(c.getId(), Map.of()))).toList();
    }

    private Map<Long, Map<CoffeeStatus, Long>> coffeeCounts() {
        Map<Long, Map<CoffeeStatus, Long>> counts = new HashMap<>();
        for (Object[] row : coffeeRepository.countByCategoryAndStatus()) {
            counts.computeIfAbsent((Long) row[0], k -> new EnumMap<>(CoffeeStatus.class))
                    .put((CoffeeStatus) row[1], (Long) row[2]);
        }
        return counts;
    }

    private CategoryResponse toResponse(Category category) {
        return CategoryResponse.from(category, coffeeCounts().getOrDefault(category.getId(), Map.of()));
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        if (categoryRepository.existsByNameIgnoreCase(request.name())) {
            throw new BadRequestException("Danh mục đã tồn tại: " + request.name());
        }
        Category category = Category.builder().build();
        apply(category, request);
        return toResponse(categoryRepository.save(category));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = get(id);
        if (!category.getName().equalsIgnoreCase(request.name()) && categoryRepository.existsByNameIgnoreCase(request.name())) {
            throw new BadRequestException("Danh mục đã tồn tại: " + request.name());
        }
        apply(category, request);
        return toResponse(category);
    }

    @Transactional
    public void delete(Long id) {
        if (coffeeRepository.existsByCategoryId(id)) {
            throw new BadRequestException("Không thể xóa danh mục đang có cà phê");
        }
        get(id).softDelete();
    }

    Category get(Long id) {
        return categoryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục: " + id));
    }

    private void apply(Category category, CategoryRequest request) {
        category.setName(request.name().trim());
        category.setDescription(request.description());
        category.setProductType(request.productType());
        category.setDisplayOrder(request.displayOrder() == null ? 0 : request.displayOrder());
    }
}
