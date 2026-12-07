package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.common.BusinessException;
import org.example.common.ConcurrencyControl;
import org.example.dto.FoodDto;
import org.example.dto.FoodRequest;
import org.example.entity.Food;
import org.example.repository.CategoryRepository;
import org.example.repository.FoodRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class FoodService {

    private static final String ACTIVE = "ACTIVE";

    private final FoodRepository foodRepository;
    private final CategoryRepository categoryRepository;
    private final ConcurrencyControl concurrency;

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = "active-foods", key = "#categoryId == null ? 'all' : #categoryId")
    public List<FoodDto> getActiveFoods(Long categoryId) {
        if (categoryId == null) {
            return foodRepository.findAllActiveDtos();
        }
        List<FoodDto> foods = foodRepository.findActiveDtosByCategoryId(categoryId);
        if (foods.isEmpty()) {
            requireCategory(categoryId);
        }
        return foods;
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = "active-food-details", key = "#id", unless = "#result == null")
    public FoodDto getFoodById(Long id) {
        return foodRepository.findActiveDtoById(id).orElseThrow(FoodService::foodNotFound);
    }

    @Transactional(readOnly = true)
    public List<FoodDto> searchFoods(String keyword, Long categoryId) {
        if (keyword == null || keyword.trim().isEmpty() || keyword.trim().length() > 100) {
            throw BusinessException.invalid("VALIDATION_ERROR", "Từ khóa phải có từ 1 đến 100 ký tự.");
        }

        String escaped = escapeLike(keyword.trim());
        if (categoryId == null) {
            return foodRepository.searchAllActiveDtos(escaped);
        }
        List<FoodDto> foods = foodRepository.searchActiveDtosByCategoryId(escaped, categoryId);
        if (foods.isEmpty()) {
            requireCategory(categoryId);
        }
        return foods;
    }

    @Transactional
    @CacheEvict(cacheNames = "active-foods", allEntries = true)
    public FoodDto createFood(FoodRequest request) {
        requireCategory(request.categoryId());

        String name = request.name().trim();
        if (foodRepository.existsByName(name)) {
            throw duplicateName();
        }

        Food food = Food.builder()
                .categoryId(request.categoryId())
                .name(name)
                .description(request.description())
                .price(request.price())
                .imageUrl(request.imageUrl())
                .stockQuantity(request.stockQuantity() != null ? request.stockQuantity() : 0)
                .status(request.status() != null ? request.status() : ACTIVE)
                .build();
        return FoodDto.fromEntity(foodRepository.save(food));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = "active-foods", allEntries = true),
            @CacheEvict(cacheNames = "active-food-details", key = "#id")
    })
    public FoodDto updateFood(Long id, FoodRequest request) {
        Food food = foodRepository.findByIdForUpdate(id).orElseThrow(FoodService::foodNotFound);
        requireCategory(request.categoryId());

        String name = request.name().trim();
        if (foodRepository.existsByNameAndIdNot(name, id)) {
            throw duplicateName();
        }

        food.setCategoryId(request.categoryId());
        food.setName(name);
        food.setDescription(request.description());
        food.setPrice(request.price());
        food.setImageUrl(request.imageUrl());
        if (request.stockQuantity() != null) food.setStockQuantity(request.stockQuantity());
        if (request.status() != null) food.setStatus(request.status());
        return FoodDto.fromEntity(food);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = "active-foods", allEntries = true),
            @CacheEvict(cacheNames = "active-food-details", key = "#id")
    })
    public void deleteFood(Long id) {
        foodRepository.findByIdForUpdate(id).orElseThrow(FoodService::foodNotFound).setStatus("INACTIVE");
    }

    @Transactional(readOnly = true)
    public FoodDto getAvailableFood(long id) {
        FoodDto food = foodRepository.findDtoById(id).orElseThrow(FoodService::foodNotFound);
        requireActive(food);
        return food;
    }

    @Transactional
    public FoodDto lockAvailableFoodForCart(long id) {
        if (!concurrency.enabled()) return getAvailableFood(id);
        Food food = foodRepository.findByIdForUpdate(id).orElseThrow(FoodService::foodNotFound);
        requireActive(food);
        return FoodDto.fromEntity(food);
    }

    @Transactional(readOnly = true)
    public Map<Long, FoodDto> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return foodRepository.findDtosByIds(ids).stream()
                .collect(Collectors.toMap(FoodDto::id, Function.identity()));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = "active-foods", allEntries = true),
            @CacheEvict(cacheNames = "active-food-details", key = "#id")
    })
    public FoodDto reserveStock(long id, int quantity) {
        requirePositiveQuantity(quantity);
        if (!concurrency.enabled()) return reserveStockReadThenWrite(id, quantity);
        int updated = foodRepository.decreaseStock(id, quantity);
        var food = foodRepository.readForStockUpdate(id).orElseThrow(FoodService::foodNotFound);
        if (updated == 1) return food.toDto();
        requireActive(food.getStatus(), food.getName());
        if (food.getStockQuantity() < quantity) {
            throw BusinessException.conflict("INSUFFICIENT_STOCK", "Món \"" + food.getName() + "\" không đủ tồn kho.");
        }
        throw BusinessException.conflict("CONCURRENT_UPDATE", "Tồn kho vừa được cập nhật, vui lòng thử lại.");
    }

    @Caching(evict = {
            @CacheEvict(cacheNames = "active-foods", allEntries = true),
            @CacheEvict(cacheNames = "active-food-details", key = "#id")
    })
    @Transactional
    public void releaseStock(long id, int quantity) {
        requirePositiveQuantity(quantity);
        if (!concurrency.enabled()) {
            // Pha 1 (lượt A): đọc-rồi-ghi qua entity, không khóa.
            Food food = findFood(id);
            food.setStockQuantity(food.getStockQuantity() + quantity);
            return;
        }
        if (foodRepository.increaseStock(id, quantity, Integer.MAX_VALUE - quantity) == 1) return;
        foodRepository.readForStockUpdate(id).orElseThrow(FoodService::foodNotFound);
        throw BusinessException.conflict("STOCK_RESTORE_CONFLICT", "Không thể hoàn số lượng món vào tồn kho.");
    }

    // Pha 1 (lượt A benchmark): đọc entity, kiểm tra rồi ghi lại tồn kho khi commit; hai request đồng thời có thể
    // cùng đọc một giá trị và ghi đè nhau (lost update / bán vượt kho).
    private FoodDto reserveStockReadThenWrite(long id, int quantity) {
        Food food = findFood(id);
        requireActive(food);
        if (food.getStockQuantity() < quantity) {
            throw BusinessException.conflict("INSUFFICIENT_STOCK", "Món \"" + food.getName() + "\" không đủ tồn kho.");
        }
        food.setStockQuantity(food.getStockQuantity() - quantity);
        return FoodDto.fromEntity(food);
    }

    private static void requirePositiveQuantity(int quantity) {
        if (quantity <= 0) throw BusinessException.invalid("VALIDATION_ERROR", "Số lượng phải lớn hơn 0.");
    }

    private Food findFood(long id) {
        return foodRepository.findById(id).orElseThrow(FoodService::foodNotFound);
    }

    private void requireCategory(Long categoryId) {
        if (!categoryRepository.existsById(categoryId)) {
            throw BusinessException.notFound("CATEGORY_NOT_FOUND", "Không tìm thấy danh mục.");
        }
    }

    private static void requireActive(Food food) {
        requireActive(food.getStatus(), food.getName());
    }

    private static void requireActive(String status, String name) {
        if (!ACTIVE.equals(status)) {
            throw BusinessException.conflict("FOOD_UNAVAILABLE", "Món \"" + name + "\" đã ngừng bán.");
        }
    }

    private static void requireActive(FoodDto food) {
        if (!ACTIVE.equals(food.status())) {
            throw BusinessException.conflict("FOOD_UNAVAILABLE", "Món \"" + food.name() + "\" đã ngừng bán.");
        }
    }

    private static BusinessException foodNotFound() {
        return BusinessException.notFound("FOOD_NOT_FOUND", "Không tìm thấy món ăn.");
    }

    private static BusinessException duplicateName() {
        return BusinessException.conflict("FOOD_NAME_CONFLICT", "Tên món ăn đã tồn tại trong thực đơn.");
    }

    private static String escapeLike(String keyword) {
        return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
