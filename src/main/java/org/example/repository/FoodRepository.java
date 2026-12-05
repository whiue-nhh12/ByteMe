package org.example.repository;

import jakarta.persistence.LockModeType;
import org.example.dto.FoodDto;
import org.example.entity.Food;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FoodRepository extends JpaRepository<Food, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from Food f where f.id = :id")
    Optional<Food> findByIdForUpdate(long id);

    @Modifying
    @Query("""
            update Food f set f.stockQuantity = f.stockQuantity - :quantity
            where f.id = :id and f.status = 'ACTIVE' and f.stockQuantity >= :quantity
            """)
    int decreaseStock(long id, int quantity);

    @Modifying
    @Query("""
            update Food f set f.stockQuantity = f.stockQuantity + :quantity
            where f.id = :id and f.stockQuantity <= :maxBeforeRestore
            """)
    int increaseStock(long id, int quantity, int maxBeforeRestore);

    // Read the current row rather than a transaction snapshot or a managed Food entity.
    @Query(value = """
            SELECT id, category_id AS categoryId, name, description, price, image_url AS imageUrl,
                   stock_quantity AS stockQuantity, status
            FROM foods WHERE id = :id FOR UPDATE
            """, nativeQuery = true)
    Optional<FoodSnapshot> readForStockUpdate(long id);

    interface FoodSnapshot {
        Long getId();
        Long getCategoryId();
        String getName();
        String getDescription();
        BigDecimal getPrice();
        String getImageUrl();
        Integer getStockQuantity();
        String getStatus();

        default FoodDto toDto() {
            return new FoodDto(getId(), getCategoryId(), getName(), getDescription(), getPrice(),
                    getImageUrl(), getStockQuantity(), getStatus());
        }
    }

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.status = 'ACTIVE'
            order by f.id""")
    List<FoodDto> findAllActiveDtos();

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.categoryId = :categoryId and f.status = 'ACTIVE'
            order by f.id""")
    List<FoodDto> findActiveDtosByCategoryId(@Param("categoryId") Long categoryId);

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.id = :id and f.status = 'ACTIVE'""")
    Optional<FoodDto> findActiveDtoById(@Param("id") Long id);

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.id = :id""")
    Optional<FoodDto> findDtoById(@Param("id") Long id);

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.id in :ids""")
    List<FoodDto> findDtosByIds(@Param("ids") Collection<Long> ids);

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.status = 'ACTIVE'
              and (lower(f.name) like lower(concat('%', :keyword, '%')) escape '!'
                   or lower(f.description) like lower(concat('%', :keyword, '%')) escape '!')
            order by f.id""")
    List<FoodDto> searchAllActiveDtos(@Param("keyword") String keyword);

    @Query("""
            select new org.example.dto.FoodDto(
                    f.id, f.categoryId, f.name, f.description,
                    f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.categoryId = :categoryId and f.status = 'ACTIVE'
              and (lower(f.name) like lower(concat('%', :keyword, '%')) escape '!'
                   or lower(f.description) like lower(concat('%', :keyword, '%')) escape '!')
            order by f.id""")
    List<FoodDto> searchActiveDtosByCategoryId(@Param("keyword") String keyword, @Param("categoryId") Long categoryId);

    boolean existsByName(String name);
    boolean existsByNameAndIdNot(String name, Long id);
}
