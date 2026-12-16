package org.example;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.example.common.BusinessException;
import org.example.common.ConcurrencyControl;
import org.example.dto.FoodDto;
import org.example.dto.FoodRequest;
import org.example.entity.Food;
import org.example.repository.CategoryRepository;
import org.example.repository.FoodRepository;
import org.example.service.FoodService;
import org.junit.jupiter.api.Test;

class FoodServiceTest {
    private final FoodRepository foods = mock(FoodRepository.class);
    private final CategoryRepository categories = mock(CategoryRepository.class);
    private final FoodService service = new FoodService(foods, categories, ConcurrencyControl.ENABLED);
    private final FoodService phase1 = new FoodService(foods, categories, ConcurrencyControl.DISABLED);

    private static FoodRequest request(String name) {
        return request(1L, name);
    }

    private static FoodRequest request(long categoryId, String name) {
        return new FoodRequest(categoryId, name, null, new BigDecimal("50000"), null, null, null);
    }

    private static Food food(long id, int stock, String status) {
        return Food.builder().id(id).categoryId(1L).name("Phở").price(new BigDecimal("40000.00"))
                .stockQuantity(stock).status(status).build();
    }

    private static FoodDto foodDto(long id, int stock, String status) {
        return new FoodDto(id, 1L, "Phở", null, new BigDecimal("40000.00"), null, stock, status);
    }

    private void stubStockRead(long id, int stock, String status) {
        var row = mock(FoodRepository.FoodSnapshot.class);
        when(row.getName()).thenReturn("Phở");
        when(row.getStatus()).thenReturn(status);
        when(row.getStockQuantity()).thenReturn(stock);
        when(row.toDto()).thenReturn(FoodDto.fromEntity(food(id, stock, status)));
        when(foods.readForStockUpdate(id)).thenReturn(Optional.of(row));
    }

    private static void assertError(BusinessException.Type type, String code, org.junit.jupiter.api.function.Executable action) {
        var error = assertThrows(BusinessException.class, action);
        assertEquals(type, error.type());
        assertEquals(code, error.code());
    }

    @Test void updateWithoutStockOrStatusKeepsCurrentValues() {
        var food = food(7, 25, "INACTIVE");
        when(foods.findByIdForUpdate(7L)).thenReturn(Optional.of(food));
        when(categories.existsById(1L)).thenReturn(true);

        var result = service.updateFood(7L, request("Phở bò"));

        assertEquals(25, result.stockQuantity());
        assertEquals("INACTIVE", result.status());
        assertEquals(new BigDecimal("50000"), result.price());
        assertEquals("Phở bò", food.getName());
    }

    @Test void updateChecksFoodCategoryAndNameOfOtherFoods() {
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.updateFood(7L, request("Phở")));
        when(foods.findByIdForUpdate(7L)).thenReturn(Optional.of(food(7, 25, "ACTIVE")));
        assertError(BusinessException.Type.NOT_FOUND, "CATEGORY_NOT_FOUND", () -> service.updateFood(7L, request(2L, "Phở")));
        when(categories.existsById(1L)).thenReturn(true);
        when(foods.existsByNameAndIdNot("Phở Gà", 7L)).thenReturn(true);
        assertError(BusinessException.Type.CONFLICT, "FOOD_NAME_CONFLICT", () -> service.updateFood(7L, request(" Phở Gà ")));
        assertEquals("Phở", service.updateFood(7L, request("Phở")).name());
    }

    @Test void deleteOnlyStopsSelling() {
        var food = food(7, 25, "ACTIVE");
        when(foods.findByIdForUpdate(7L)).thenReturn(Optional.of(food));
        service.deleteFood(7L);
        assertEquals("INACTIVE", food.getStatus());
        verify(foods, never()).delete(any());
    }

    @Test void createUsesDefaultsAndChecksNameAcrossWholeMenu() {
        when(categories.existsById(1L)).thenReturn(true);
        when(foods.save(any())).thenAnswer(call -> call.getArgument(0));

        var created = service.createFood(request("  Cơm Gà "));
        assertEquals("Cơm Gà", created.name());
        assertEquals(0, created.stockQuantity());
        assertEquals("ACTIVE", created.status());
        verify(foods).existsByName("Cơm Gà");

        when(foods.existsByName("CƠM GÀ")).thenReturn(true);
        assertError(BusinessException.Type.CONFLICT, "FOOD_NAME_CONFLICT", () -> service.createFood(request("CƠM GÀ")));
    }

    @Test void activeFoodsByCategorySkipsCategoryLookupWhenFoodsExist() {
        when(foods.findActiveDtosByCategoryId(1L)).thenReturn(List.of(foodDto(1, 10, "ACTIVE")));
        var result = service.getActiveFoods(1L);
        assertEquals(1, result.size());
        verify(categories, never()).existsById(any());
    }

    @Test void missingCategoryOrFoodIsNotFound() {
        assertError(BusinessException.Type.NOT_FOUND, "CATEGORY_NOT_FOUND", () -> service.createFood(request("Phở")));
        when(foods.findActiveDtosByCategoryId(9L)).thenReturn(List.of());
        assertError(BusinessException.Type.NOT_FOUND, "CATEGORY_NOT_FOUND", () -> service.getActiveFoods(9L));
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.getFoodById(9L));
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.deleteFood(9L));
        when(foods.findActiveDtoById(8L)).thenReturn(Optional.empty());
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.getFoodById(8L));
    }

    @Test void searchEscapesLikeWildcardsAndRejectsBadKeywords() {
        service.searchFoods(" 50%_off! ", null);
        verify(foods).searchAllActiveDtos("50!%!_off!!");
        for (String keyword : new String[]{null, " ", "x".repeat(101)}) {
            assertError(BusinessException.Type.INVALID, "VALIDATION_ERROR", () -> service.searchFoods(keyword, null));
        }
    }

    @Test void cartCanOnlyAddExistingActiveFood() {
        when(foods.findDtoById(1L)).thenReturn(Optional.of(foodDto(1, 0, "ACTIVE")));
        when(foods.findDtoById(2L)).thenReturn(Optional.of(foodDto(2, 5, "INACTIVE")));
        assertEquals(1L, service.getAvailableFood(1).id());
        assertError(BusinessException.Type.CONFLICT, "FOOD_UNAVAILABLE", () -> service.getAvailableFood(2));
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.getAvailableFood(3));
    }

    @Test void lockAvailableFoodForCartLocksAndReturnsOnlyActiveFood() {
        var active = food(7, 12, "ACTIVE");
        when(foods.findByIdForUpdate(7L)).thenReturn(Optional.of(active));
        when(foods.findByIdForUpdate(8L)).thenReturn(Optional.of(food(8, 4, "INACTIVE")));

        assertEquals(foodDto(7, 12, "ACTIVE"), service.lockAvailableFoodForCart(7));
        assertError(BusinessException.Type.CONFLICT, "FOOD_UNAVAILABLE", () -> service.lockAvailableFoodForCart(8));
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.lockAvailableFoodForCart(9));
        verify(foods).findByIdForUpdate(7L);
        verify(foods).findByIdForUpdate(8L);
        verify(foods).findByIdForUpdate(9L);
        verify(foods, never()).findDtoById(anyLong());
    }

    @Test void lockAvailableFoodForCartUsesReadOnlyPathWhenConcurrencyControlIsDisabled() {
        when(foods.findDtoById(7L)).thenReturn(Optional.of(foodDto(7, 12, "ACTIVE")));

        assertEquals(foodDto(7, 12, "ACTIVE"), phase1.lockAvailableFoodForCart(7));
        verify(foods).findDtoById(7L);
        verify(foods, never()).findByIdForUpdate(anyLong());
    }

    @Test void findByIdsReturnsDisplayInfoKeyedById() {
        assertTrue(service.findByIds(List.of()).isEmpty());
        verify(foods, never()).findDtosByIds(any());
        when(foods.findDtosByIds(List.of(1L, 2L))).thenReturn(List.of(foodDto(1, 5, "ACTIVE"), foodDto(2, 0, "INACTIVE")));
        var result = service.findByIds(List.of(1L, 2L));
        assertEquals(2, result.size());
        assertEquals("INACTIVE", result.get(2L).status());
    }

    @Test void reserveStockChecksAndDecrements() {
        when(foods.decreaseStock(1, 5)).thenReturn(1);
        stubStockRead(1, 0, "ACTIVE");
        var snapshot = service.reserveStock(1, 5);
        assertEquals(0, snapshot.stockQuantity());
        assertEquals("Phở", snapshot.name());
        assertEquals(new BigDecimal("40000.00"), snapshot.price());
        assertError(BusinessException.Type.CONFLICT, "INSUFFICIENT_STOCK", () -> service.reserveStock(1, 1));

        stubStockRead(2, 5, "INACTIVE");
        assertError(BusinessException.Type.CONFLICT, "FOOD_UNAVAILABLE", () -> service.reserveStock(2, 1));
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.reserveStock(3, 1));
    }

    @Test void checkoutErrorsNameTheFood() {
        stubStockRead(1, 0, "ACTIVE");
        stubStockRead(2, 5, "INACTIVE");
        assertEquals("Món \"Phở\" không đủ tồn kho.",
                assertThrows(BusinessException.class, () -> service.reserveStock(1, 1)).getMessage());
        assertEquals("Món \"Phở\" đã ngừng bán.",
                assertThrows(BusinessException.class, () -> service.reserveStock(2, 1)).getMessage());
    }

    @Test void releaseStockRestoresEvenForInactiveFood() {
        when(foods.increaseStock(2, 3, Integer.MAX_VALUE - 3)).thenReturn(1);
        service.releaseStock(2, 3);
        verify(foods).increaseStock(2, 3, Integer.MAX_VALUE - 3);
        assertError(BusinessException.Type.NOT_FOUND, "FOOD_NOT_FOUND", () -> service.releaseStock(3, 1));
    }

    @Test void disabledConcurrencyControlUsesPhaseOneReadThenWrite() {
        var food = food(4, 3, "ACTIVE");
        when(foods.findById(4L)).thenReturn(Optional.of(food));

        assertEquals(1, phase1.reserveStock(4, 2).stockQuantity());
        assertEquals(1, food.getStockQuantity());
        assertError(BusinessException.Type.CONFLICT, "INSUFFICIENT_STOCK", () -> phase1.reserveStock(4, 2));
        phase1.releaseStock(4, 2);
        assertEquals(3, food.getStockQuantity());
        verify(foods, never()).decreaseStock(anyLong(), anyInt());
        verify(foods, never()).increaseStock(anyLong(), anyInt(), anyInt());
    }
}
