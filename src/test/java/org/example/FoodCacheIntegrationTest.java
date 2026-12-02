package org.example;

import org.example.dto.FoodRequest;
import org.example.common.ConcurrencyControl;
import org.example.entity.Food;
import org.example.repository.CategoryRepository;
import org.example.repository.FoodRepository;
import org.example.service.FoodService;
import org.example.platform.config.FoodCacheConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(FoodCacheIntegrationTest.TestConfiguration.class)
@TestPropertySource(properties = "app.cache.enabled=true")
class FoodCacheIntegrationTest {
    @Configuration
    @Import({FoodService.class, FoodCacheConfiguration.class})
    static class TestConfiguration {
        @Bean FoodRepository foodRepository() { return mock(FoodRepository.class); }
        @Bean CategoryRepository categoryRepository() { return mock(CategoryRepository.class); }
        @Bean ConcurrencyControl concurrencyControl() { return ConcurrencyControl.DISABLED; }
    }

    @Autowired FoodService foods;
    @Autowired FoodRepository foodRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired CacheManager cacheManager;

    @BeforeEach
    void resetFixturesAndCaches() {
        reset(foodRepository, categoryRepository);
        cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).clear();
        cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).clear();
    }

    @Test
    void listIsCachedPerCategoryAndAdminMutationsEvictIt() {
        when(foodRepository.findActive(1L)).thenReturn(
                List.of(food(1, 10, "ACTIVE")),
                List.of(food(1, 10, "ACTIVE"), food(2, 4, "ACTIVE")));
        when(categoryRepository.existsById(1L)).thenReturn(true);
        when(foodRepository.save(any(Food.class))).thenAnswer(invocation -> {
            Food value = invocation.getArgument(0);
            value.setId(2L);
            return value;
        });

        assertEquals(1, foods.getActiveFoods(1L).size());
        assertEquals(1, foods.getActiveFoods(1L).size());
        verify(foodRepository, times(1)).findActive(1L);

        foods.createFood(new FoodRequest(1L, "Bún", null, new BigDecimal("35000"), null, 4, "ACTIVE"));
        assertEquals(2, foods.getActiveFoods(1L).size());
        verify(foodRepository, times(2)).findActive(1L);
    }

    @Test
    void detailCacheIsEvictedAfterUpdateAndStockMutation() {
        Food value = food(7, 10, "ACTIVE");
        when(foodRepository.findById(7L)).thenReturn(Optional.of(value));
        when(foodRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(value));
        when(categoryRepository.existsById(1L)).thenReturn(true);
        when(foodRepository.existsByNameAndIdNot("Bún", 7L)).thenReturn(false);

        assertEquals(10, foods.getFoodById(7L).stockQuantity());
        assertEquals(10, foods.getFoodById(7L).stockQuantity());
        verify(foodRepository, times(1)).findById(7L);

        foods.updateFood(7L, new FoodRequest(1L, "Bún", null, new BigDecimal("35000"), null, 10, "ACTIVE"));
        assertEquals("Bún", foods.getFoodById(7L).name());
        verify(foodRepository, times(2)).findById(7L);

        foods.reserveStock(7L, 3);
        assertEquals(7, foods.getFoodById(7L).stockQuantity());
        verify(foodRepository, times(4)).findById(7L);

        foods.deleteFood(7L);
        // Deleted/hidden food entries must not survive as a previously cached ACTIVE DTO.
        org.junit.jupiter.api.Assertions.assertThrows(
                org.example.common.BusinessException.class, () -> foods.getFoodById(7L));
    }

    private static Food food(long id, int stock, String status) {
        return Food.builder().id(id).categoryId(1L).name("Phở").price(new BigDecimal("40000.00"))
                .stockQuantity(stock).status(status).build();
    }
}
