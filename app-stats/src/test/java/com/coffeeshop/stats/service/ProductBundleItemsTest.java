package com.coffeeshop.stats.service;

import com.coffeeshop.stats.dto.request.ProductBundleItemRequest;
import com.coffeeshop.stats.entity.Coffee;
import com.coffeeshop.stats.entity.Category;
import com.coffeeshop.stats.entity.ProductBundle;
import com.coffeeshop.stats.entity.ProductBundleItem;
import com.coffeeshop.stats.entity.repository.CoffeeRepository;
import com.coffeeshop.stats.repository.ProductBundleItemRepository;
import com.coffeeshop.stats.repository.ProductBundleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductBundleItemsTest {
    @Test void reusesDeletedRowWhenCoffeeIsAddedAgain() {
        ProductBundleItemRepository items = mock(ProductBundleItemRepository.class);
        CoffeeRepository coffees = mock(CoffeeRepository.class);
        ProductBundleService service = new ProductBundleService(mock(ProductBundleRepository.class), items, coffees,
                mock(JdbcTemplate.class), mock(MerchandisingScheduleService.class), mock(MerchandisingChangeHistoryService.class));
        ProductBundle bundle = new ProductBundle();
        bundle.setId(33L);
        Coffee coffee = new Coffee();
        coffee.setId(6L);
        coffee.setCategory(new Category());
        ProductBundleItem old = new ProductBundleItem();
        old.setId(10L);
        old.setBundle(bundle);
        old.setCoffee(coffee);
        old.softDelete();
        when(items.findAllIncludingDeleted(33L)).thenReturn(List.of(old));
        when(coffees.findById(6L)).thenReturn(Optional.of(coffee));

        ReflectionTestUtils.invokeMethod(service, "replaceItems", bundle,
                List.of(new ProductBundleItemRequest(6L, 2, false, 0, null)));

        assertEquals(List.of(old), bundle.getItems());
        assertFalse(ReflectionTestUtils.getField(old, "delFlag") instanceof Boolean b && b);
        assertEquals(2, old.getQuantity());
    }
}
