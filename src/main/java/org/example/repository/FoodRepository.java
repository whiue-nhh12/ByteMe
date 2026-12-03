package org.example.repository;

import org.example.dto.FoodDto;
import org.example.entity.Food;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FoodRepository extends JpaRepository<Food, Long> {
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
