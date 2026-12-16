package org.example;

import org.example.repository.FoodRepository;
import org.example.repository.CategoryRepository;
import org.example.service.FoodService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.mockito.Mockito.*;

@SpringJUnitConfig(FoodCacheIntegrationTest.TestConfiguration.class)
@TestPropertySource(properties = "app.cache.enabled=false")
class FoodCacheDisabledTest {
    @Autowired FoodService foods;
    @Autowired FoodRepository foodRepository;
    @Autowired CategoryRepository categoryRepository;

    @BeforeEach
    void resetRepositories() {
        reset(foodRepository, categoryRepository);
    }

    @Test
    void disabledCacheExecutesTheReadQueryEveryTime() {
        when(foodRepository.findActiveDtosByCategoryId(1L)).thenReturn(List.of());
        when(categoryRepository.existsById(1L)).thenReturn(true);

        foods.getActiveFoods(1L);
        foods.getActiveFoods(1L);

        verify(foodRepository, times(2)).findActiveDtosByCategoryId(1L);
    }
}
