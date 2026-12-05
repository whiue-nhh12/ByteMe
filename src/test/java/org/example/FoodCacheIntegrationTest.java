package org.example;

import org.example.dto.FoodRequest;
import org.example.dto.FoodDto;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(FoodCacheIntegrationTest.TestConfiguration.class)
@TestPropertySource(properties = "app.cache.enabled=true")
class FoodCacheIntegrationTest {
    @Configuration
    @Import({FoodService.class, FoodCacheConfiguration.class})
    static class TestConfiguration {
        @Bean FoodRepository foodRepository() { return mock(FoodRepository.class); }
        @Bean CategoryRepository categoryRepository() { return mock(CategoryRepository.class); }
        @Bean ConcurrencyControl concurrencyControl() { return ConcurrencyControl.ENABLED; }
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
    void listIsCachedPerCategoryAndAllAndAdminMutationsEvictLists() {
        when(foodRepository.findAllActiveDtos()).thenReturn(
                List.of(foodDto(1, "Phở", 10, "ACTIVE")),
                List.of(foodDto(1, "Phở", 10, "ACTIVE"), foodDto(2, "Bún", 4, "ACTIVE")),
                List.of(foodDto(1, "Phở", 10, "ACTIVE")));
        when(foodRepository.findActiveDtosByCategoryId(1L)).thenReturn(
                List.of(foodDto(1, "Phở", 10, "ACTIVE")),
                List.of(foodDto(1, "Phở", 10, "ACTIVE"), foodDto(2, "Bún", 4, "ACTIVE")));
        when(foodRepository.findActiveDtoById(1L)).thenReturn(Optional.of(foodDto(1, "Phở", 10, "ACTIVE")));
        when(categoryRepository.existsById(1L)).thenReturn(true);
        when(foodRepository.save(any(Food.class))).thenAnswer(invocation -> {
            Food value = invocation.getArgument(0);
            value.setId(2L);
            return value;
        });

        assertEquals(1, foods.getActiveFoods(null).size());
        assertEquals(1, foods.getActiveFoods(null).size());
        assertEquals(1, foods.getActiveFoods(1L).size());
        assertEquals(1, foods.getActiveFoods(1L).size());
        assertEquals("Phở", foods.getFoodById(1L).name());
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get("all"));
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get(1L));
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(1L));
        verify(foodRepository, times(1)).findAllActiveDtos();
        verify(foodRepository, times(1)).findActiveDtosByCategoryId(1L);

        foods.createFood(new FoodRequest(1L, "Bún", null, new BigDecimal("35000"), null, 4, "ACTIVE"));
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get("all"));
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get(1L));
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(1L));
        assertEquals(2, foods.getActiveFoods(null).size());
        assertEquals(2, foods.getActiveFoods(1L).size());
        verify(foodRepository, times(2)).findAllActiveDtos();
        verify(foodRepository, times(2)).findActiveDtosByCategoryId(1L);

        when(foodRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(food(2, "Bún", 4, "ACTIVE")));
        foods.deleteFood(2L);
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get("all"));
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_LIST_CACHE).get(1L));
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(1L));
        assertEquals(1, foods.getActiveFoods(null).size());
    }

    @Test
    void detailCacheIsEvictedOnlyForMutatedFoodAndUsesPhaseTwoStockUpdate() {
        when(categoryRepository.existsById(1L)).thenReturn(true);
        when(foodRepository.existsByNameAndIdNot("Bún", 7L)).thenReturn(false);
        when(foodRepository.findActiveDtoById(7L)).thenReturn(
                Optional.of(foodDto(7, "Phở", 10, "ACTIVE")),
                Optional.of(foodDto(7, "Bún", 10, "ACTIVE")),
                Optional.of(foodDto(7, "Bún", 7, "ACTIVE")),
                Optional.empty());
        when(foodRepository.findActiveDtoById(8L)).thenReturn(Optional.of(foodDto(8, "Cơm", 5, "ACTIVE")));
        when(foodRepository.findByIdForUpdate(7L)).thenReturn(
                Optional.of(food(7, "Phở", 10, "ACTIVE")),
                Optional.of(food(7, "Bún", 7, "ACTIVE")));

        var snapshot = mock(FoodRepository.FoodSnapshot.class);
        when(snapshot.toDto()).thenReturn(new FoodDto(7L, 1L, "Bún", null,
                new BigDecimal("35000.00"), null, 7, "ACTIVE"));
        when(foodRepository.decreaseStock(7L, 3)).thenReturn(1);
        when(foodRepository.readForStockUpdate(7L)).thenReturn(Optional.of(snapshot));

        assertEquals(10, foods.getFoodById(7L).stockQuantity());
        assertEquals(10, foods.getFoodById(7L).stockQuantity());
        assertEquals("Cơm", foods.getFoodById(8L).name());
        verify(foodRepository, times(1)).findActiveDtoById(7L);
        verify(foodRepository, times(1)).findActiveDtoById(8L);

        foods.updateFood(7L, new FoodRequest(1L, "Bún", null,
                new BigDecimal("35000"), null, 10, "ACTIVE"));
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(7L));
        assertNotNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(8L));
        assertEquals("Bún", foods.getFoodById(7L).name());
        assertEquals("Cơm", foods.getFoodById(8L).name());
        verify(foodRepository, times(2)).findActiveDtoById(7L);
        verify(foodRepository, times(1)).findActiveDtoById(8L);

        foods.reserveStock(7L, 3);
        assertEquals(7, foods.getFoodById(7L).stockQuantity());
        verify(foodRepository, times(3)).findActiveDtoById(7L);

        foods.deleteFood(7L);
        assertNull(cacheManager.getCache(FoodCacheConfiguration.FOOD_DETAIL_CACHE).get(7L));
        org.junit.jupiter.api.Assertions.assertThrows(
                org.example.common.BusinessException.class, () -> foods.getFoodById(7L));
        verify(foodRepository, times(4)).findActiveDtoById(7L);
    }

    private static Food food(long id, String name, int stock, String status) {
        return Food.builder().id(id).categoryId(1L).name(name).price(new BigDecimal("40000.00"))
                .stockQuantity(stock).status(status).build();
    }

    private static FoodDto foodDto(long id, String name, int stock, String status) {
        return new FoodDto(id, 1L, name, null, new BigDecimal("40000.00"), null, stock, status);
    }
}
