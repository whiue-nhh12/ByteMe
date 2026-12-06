# Nhật ký triển khai tối ưu DB — Mốc `db` thuần (Truy vết Trước / Sau sửa)

Tài liệu này lưu lại toàn bộ các thay đổi cho **mốc `db` thuần** (chỉ tối ưu schema index và truy vấn DB/JPQL).

> [!IMPORTANT]
> **Xác nhận ranh giới mốc `db`:**
> * **KHÔNG có cache ứng dụng** (Caffeine/Redis/`@Cacheable`) → dành cho mốc `db-cache`.
> * **KHÔNG có concurrency control / locking / atomic stock update** ở `reserveStock`, `releaseStock`, `OrderService.create` → giữ nguyên hành vi gốc của `base` để tách bạch rõ với mốc `db-cache-concurrency`.
> * **KHÔNG đổi API contract** (`GET /api/foods` vẫn trả toàn bộ danh sách `ACTIVE` theo `id ASC`, pass `validate-foods.py`).

Tham chiếu phân tích gốc: [`phan-tich-loi-db-va-explain.md`](phan-tich-loi-db-va-explain.md).

---

## Tổng quan các tệp đã thay đổi

| Nhóm tối ưu DB | Tệp | Mục đích thay đổi |
|---|---|---|
| `foods` + `orders` | [`src/main/resources/db/schema.sql`](../../../src/main/resources/db/schema.sql) | Thêm 3 composite index: `idx_foods_category_status`, `idx_orders_user_created_id`, `idx_orders_status_created_id`. |
| `foods` (A3, A4) | [`src/main/java/org/example/repository/FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java) | Chuyển truy vấn đọc sang JPQL DTO Projection (`select new org.example.dto.FoodDto(...)`) và tách catch-all `(:categoryId is null or ...)`. |
| `foods` (A1, A4) | [`src/main/java/org/example/service/FoodService.java`](../../../src/main/java/org/example/service/FoodService.java) | Bỏ query thừa `categoryRepository.existsById` trên happy path; dùng DTO Projection cho mọi truy vấn đọc. Giữ nguyên `reserveStock`/`releaseStock` như `base`. |
| `orders` (B1, B2, B3) | [`src/main/java/org/example/repository/OrderRepository.java`](../../../src/main/java/org/example/repository/OrderRepository.java) | Cài đặt 2-step fetch (`findIds...` + `findAllWithItemsByIdIn`) triệt tiêu N+1, thêm `findByIdWithItems`, tách query để dùng covering index và bỏ `status IN (6 values)`. |
| `orders` (B1, B3, B4) | [`src/main/java/org/example/service/OrderService.java`](../../../src/main/java/org/example/service/OrderService.java) | Bỏ `List.of(OrderStatus.values())` thừa, bỏ `countMatching` khi trang chưa đầy, dùng `findByIdWithItems`. Giữ nguyên luồng `create` (checkout) như `base`. |
| Kiểm thử | [`src/test/java/org/example/FoodServiceTest.java`](../../../src/test/java/org/example/FoodServiceTest.java) | Cập nhật mock cho DTO Projection và thêm test xác minh bỏ qua `existsById` khi danh mục có món. |
| Kiểm thử | [`src/test/java/org/example/OrderServiceTest.java`](../../../src/test/java/org/example/OrderServiceTest.java) | Cập nhật mock `findByIdWithItems` và kiểm tra bỏ qua `countMatching` ở trang chưa đầy. |

---

## Chi tiết từng sửa đổi (Trước sửa vs. Sau sửa)

### 1. [`src/main/resources/db/schema.sql`](../../../src/main/resources/db/schema.sql)

#### 1.1. Bảng `foods` — Thêm `idx_foods_category_status (category_id, status)` (A2)
* **Lý do:** Index cũ `fk_foods_category(category_id)` buộc MySQL đọc 1.001 dòng (gồm cả 100 dòng `INACTIVE`) về `PRIMARY` rồi mới lọc `status`. Composite index `(category_id, status)` (InnoDB tự gắn PK `id` ở cuối → `(category_id, status, id)`) vừa lọc đúng nhánh `ACTIVE`, vừa giữ thứ tự `ORDER BY id ASC`, vừa thay thế luôn index khóa ngoại `fk_foods_category`.

**Trước sửa:**
```sql
    PRIMARY KEY (`id`),
    CONSTRAINT `uq_foods_name` UNIQUE (`name`),
    CONSTRAINT `fk_foods_category` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
```

**Sau sửa:**
```sql
    PRIMARY KEY (`id`),
    CONSTRAINT `uq_foods_name` UNIQUE (`name`),
    KEY `idx_foods_category_status` (`category_id`, `status`),
    CONSTRAINT `fk_foods_category` FOREIGN KEY (`category_id`) REFERENCES `categories` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
```

#### 1.2. Bảng `orders` — Thêm `idx_orders_user_created_id` & `idx_orders_status_created_id` (B2, B3)
* **Lý do:**
  * `idx_orders_user_created_id (user_id, created_at DESC, id DESC)`: thay thế index đơn `fk_orders_user(user_id)`, loại bỏ hoàn toàn `using_filesort` ở lịch sử đơn khách hàng và hỗ trợ Index-Only Scan cho bước 1 của 2-step fetch.
  * `idx_orders_status_created_id (status, created_at DESC, id DESC)`: loại bỏ `ALL` table scan khi lọc trạng thái / hàng đợi nhân viên khỏi tập đơn lịch sử `COMPLETED`/`CANCELLED`.

**Trước sửa:**
```sql
    PRIMARY KEY (`id`),
    CONSTRAINT `fk_orders_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT `fk_orders_confirmed_by` FOREIGN KEY (`confirmed_by`) REFERENCES `users` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
```

**Sau sửa:**
```sql
    PRIMARY KEY (`id`),
    KEY `idx_orders_user_created_id` (`user_id`, `created_at` DESC, `id` DESC),
    KEY `idx_orders_status_created_id` (`status`, `created_at` DESC, `id` DESC),
    CONSTRAINT `fk_orders_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT `fk_orders_confirmed_by` FOREIGN KEY (`confirmed_by`) REFERENCES `users` (`id`) ON DELETE RESTRICT ON UPDATE RESTRICT
```

---

### 2. [`src/main/java/org/example/repository/FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java)

* **Lý do (A3, A4):** Chuyển từ trả `List<Food>` (Entity hydration + PersistenceContext tracking cho 901 dòng/request) sang JPQL Constructor DTO Projection (`select new org.example.dto.FoodDto(...)`) và tách catch-all `(:categoryId is null or ...)`.

**Trước sửa:**
```java
package org.example.repository;

import org.example.entity.Food;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FoodRepository extends JpaRepository<Food, Long> {
    @Query("""
            select f from Food f
            where f.status = 'ACTIVE' and (:categoryId is null or f.categoryId = :categoryId)
            order by f.id""")
    List<Food> findActive(Long categoryId);

    @Query("""
            select f from Food f
            where f.status = 'ACTIVE' and (:categoryId is null or f.categoryId = :categoryId)
              and (lower(f.name) like lower(concat('%', :keyword, '%')) escape '!'
                   or lower(f.description) like lower(concat('%', :keyword, '%')) escape '!')
            order by f.id""")
    List<Food> searchActive(String keyword, Long categoryId);

    boolean existsByName(String name);
    boolean existsByNameAndIdNot(String name, Long id);
}
```

**Sau sửa:**
```java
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
```

---

### 3. [`src/main/java/org/example/service/FoodService.java`](../../../src/main/java/org/example/service/FoodService.java)

* **Lý do (A1, A4):** Bỏ `requireCategory(categoryId)` trước truy vấn `foods`; chỉ kiểm tra danh mục khi danh sách kết quả rỗng (cắt 50% số SQL query/request trên `GET /api/foods?categoryId=1`), và đọc thẳng DTO ở `getActiveFoods`, `getFoodById`, `searchFoods`, `getAvailableFood`, `findByIds` (kèm short-circuit khi `ids` rỗng).
* **Ghi chú:** Các hàm `createFood`, `updateFood`, `deleteFood`, `reserveStock`, `releaseStock` **giữ nguyên 100% như bản `base`**.

**Trước sửa:**
```java
    @Transactional(readOnly = true)
    public List<FoodDto> getActiveFoods(Long categoryId) {
        if (categoryId != null) requireCategory(categoryId);
        return foodRepository.findActive(categoryId).stream().map(FoodDto::fromEntity).toList();
    }

    @Transactional(readOnly = true)
    public FoodDto getFoodById(Long id) {
        Food food = findFood(id);
        if (!ACTIVE.equals(food.getStatus())) {
            throw foodNotFound();
        }
        return FoodDto.fromEntity(food);
    }

    @Transactional(readOnly = true)
    public List<FoodDto> searchFoods(String keyword, Long categoryId) {
        if (keyword == null || keyword.trim().isEmpty() || keyword.trim().length() > 100) {
            throw BusinessException.invalid("VALIDATION_ERROR", "Từ khóa phải có từ 1 đến 100 ký tự.");
        }

        if (categoryId != null) requireCategory(categoryId);
        return foodRepository.searchActive(escapeLike(keyword.trim()), categoryId).stream()
                .map(FoodDto::fromEntity).toList();
    }
    // ...
    @Transactional(readOnly = true)
    public FoodDto getAvailableFood(long id) {
        Food food = findFood(id);
        requireActive(food);
        return FoodDto.fromEntity(food);
    }

    @Transactional(readOnly = true)
    public Map<Long, FoodDto> findByIds(Collection<Long> ids) {
        return foodRepository.findAllById(ids).stream()
                .map(FoodDto::fromEntity)
                .collect(Collectors.toMap(FoodDto::id, Function.identity()));
    }
```

**Sau sửa:**
```java
    @Transactional(readOnly = true)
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
    // ...
    @Transactional(readOnly = true)
    public FoodDto getAvailableFood(long id) {
        FoodDto food = foodRepository.findDtoById(id).orElseThrow(FoodService::foodNotFound);
        requireActive(food);
        return food;
    }

    @Transactional(readOnly = true)
    public Map<Long, FoodDto> findByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return foodRepository.findDtosByIds(ids).stream()
                .collect(Collectors.toMap(FoodDto::id, Function.identity()));
    }
```

---

### 4. [`src/main/java/org/example/repository/OrderRepository.java`](../../../src/main/java/org/example/repository/OrderRepository.java)

* **Lý do (B1, B2, B3):**
  * Thay truy vấn `select o from Order o ...` (gây N+1 từ 22–102 SQL/trang) bằng **2-step fetch** đóng gói gọn trong `findPage`:
    * Bước 1 chỉ `select o.id ...` theo đúng nhánh điều kiện (không catch-all `IS NULL`, không `status IN (6 values)` thừa) → tận dụng **Covering Index** (`idx_orders_user_created_id`, `idx_orders_status_created_id`).
    * Bước 2 chạy `select distinct o from Order o left join fetch o.items where o.id in :ids order by o.createdAt desc, o.id desc` → nạp toàn bộ `Order` + `OrderItem` trong 1 query, không gây `HHH90003004`.
  * Bổ sung `findByIdWithItems(Long id)` để nạp 1 đơn kèm danh sách món trong 1 SQL query.

**Trước sửa:**
```java
package org.example.repository;

import org.example.entity.OrderStatus;
import org.example.entity.OrderType;
import org.example.entity.Order;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface OrderRepository extends JpaRepository<Order, Long> {
    // Null owner or type disables that filter.
    String FILTER = """
            from Order o
            where (:userId is null or o.userId = :userId)
              and (:type is null or o.orderType = :type)
              and o.status in :statuses
            """;

    @Query("select o " + FILTER + " order by o.createdAt desc, o.id desc")
    List<Order> search(Long userId, Collection<OrderStatus> statuses, OrderType type, Pageable pageable);

    @Query("select count(o) " + FILTER)
    long countMatching(Long userId, Collection<OrderStatus> statuses, OrderType type);

    default List<Order> findPage(Long userId, Collection<OrderStatus> statuses, OrderType type, int page, int size) {
        return search(userId, statuses, type, PageRequest.of(page, size));
    }
}
```

**Sau sửa:**
```java
package org.example.repository;

import org.example.entity.Order;
import org.example.entity.OrderStatus;
import org.example.entity.OrderType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @Query("select distinct o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findByIdWithItems(@Param("id") Long id);

    @Query("""
            select distinct o from Order o
            left join fetch o.items
            where o.id in :ids
            order by o.createdAt desc, o.id desc""")
    List<Order> findAllWithItemsByIdIn(@Param("ids") Collection<Long> ids);

    // Step 1 (ID-only) queries avoid HHH90003004 in-memory pagination and enable covering index scans.
    @Query("select o.id from Order o where o.userId = :userId order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUser(@Param("userId") Long userId, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndType(@Param("userId") Long userId, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.status in :statuses order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndStatuses(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.status in :statuses and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndStatusesAndType(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o where o.status in :statuses order by o.createdAt desc, o.id desc")
    List<Long> findIdsByStatuses(@Param("statuses") Collection<OrderStatus> statuses, Pageable pageable);

    @Query("select o.id from Order o where o.status in :statuses and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByStatusesAndType(@Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o order by o.createdAt desc, o.id desc")
    List<Long> findAllIds(Pageable pageable);

    @Query("select o.id from Order o where o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findAllIdsByType(@Param("type") OrderType type, Pageable pageable);

    @Query("select count(o) from Order o where o.userId = :userId")
    long countByUser(@Param("userId") Long userId);

    @Query("select count(o) from Order o where o.userId = :userId and o.orderType = :type")
    long countByUserAndType(@Param("userId") Long userId, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.userId = :userId and o.status in :statuses")
    long countByUserAndStatuses(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses);

    @Query("select count(o) from Order o where o.userId = :userId and o.status in :statuses and o.orderType = :type")
    long countByUserAndStatusesAndType(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.status in :statuses")
    long countByStatuses(@Param("statuses") Collection<OrderStatus> statuses);

    @Query("select count(o) from Order o where o.status in :statuses and o.orderType = :type")
    long countByStatusesAndType(@Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.orderType = :type")
    long countByOrderType(@Param("type") OrderType type);

    default List<Order> findPage(Long userId, Collection<OrderStatus> statuses, OrderType type, int page, int size) {
        if (statuses != null && statuses.isEmpty()) {
            return List.of();
        }
        boolean filterStatuses = statuses != null && statuses.size() < OrderStatus.values().length;
        Pageable pageable = PageRequest.of(page, size);
        List<Long> ids;
        if (userId != null) {
            if (filterStatuses) {
                ids = type == null
                        ? findIdsByUserAndStatuses(userId, statuses, pageable)
                        : findIdsByUserAndStatusesAndType(userId, statuses, type, pageable);
            } else {
                ids = type == null
                        ? findIdsByUser(userId, pageable)
                        : findIdsByUserAndType(userId, type, pageable);
            }
        } else {
            if (filterStatuses) {
                ids = type == null
                        ? findIdsByStatuses(statuses, pageable)
                        : findIdsByStatusesAndType(statuses, type, pageable);
            } else {
                ids = type == null
                        ? findAllIds(pageable)
                        : findAllIdsByType(type, pageable);
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        return findAllWithItemsByIdIn(ids);
    }

    default long countMatching(Long userId, Collection<OrderStatus> statuses, OrderType type) {
        if (statuses != null && statuses.isEmpty()) {
            return 0L;
        }
        boolean filterStatuses = statuses != null && statuses.size() < OrderStatus.values().length;
        if (userId != null) {
            if (filterStatuses) {
                return type == null
                        ? countByUserAndStatuses(userId, statuses)
                        : countByUserAndStatusesAndType(userId, statuses, type);
            }
            return type == null ? countByUser(userId) : countByUserAndType(userId, type);
        }
        if (filterStatuses) {
            return type == null
                    ? countByStatuses(statuses)
                    : countByStatusesAndType(statuses, type);
        }
        return type == null ? count() : countByOrderType(type);
    }
}
```

---

### 5. [`src/main/java/org/example/service/OrderService.java`](../../../src/main/java/org/example/service/OrderService.java)

* **Lý do (B1, B3, B4):**
  * Truyền `statuses = null` thay vì `List.of(OrderStatus.values())` khi customer không lọc `status`.
  * Bỏ qua query `orders.countMatching(...)` khi trang trả về ít hơn `size` phần tử (trừ trường hợp `page > 0` mà rỗng).
  * Dùng `orders.findByIdWithItems(orderId)` ở `get`, `cancel`, `updateStatus` để nạp đơn + món trong 1 SQL query.
* **Ghi chú:** Hàm `create` (checkout) **giữ nguyên 100% như bản `base`**.

**Trước sửa:**
```java
        List<OrderStatus> statuses;
        if (status != null) statuses = List.of(status);
        else if (role == Role.EMPLOYEE) statuses = EMPLOYEE_QUEUE;
        else statuses = List.of(OrderStatus.values());
        // Customers only see their own orders.
        Long ownerId = role == Role.CUSTOMER ? userId : null;

        List<OrderDto> content = orders.findPage(ownerId, statuses, type, page, size).stream()
                .map(OrderDto::fromEntity).toList();
        return new OrderPage(content, page, size, orders.countMatching(ownerId, statuses, type));
```
và trong `get`, `cancel`, `updateStatus`:
```java
        Order order = orders.findById(orderId).orElseThrow(OrderService::orderNotFound);
```

**Sau sửa:**
```java
        List<OrderStatus> statuses;
        if (status != null) statuses = List.of(status);
        else if (role == Role.EMPLOYEE) statuses = EMPLOYEE_QUEUE;
        else statuses = null;
        // Customers only see their own orders.
        Long ownerId = role == Role.CUSTOMER ? userId : null;

        List<OrderDto> content = orders.findPage(ownerId, statuses, type, page, size).stream()
                .map(OrderDto::fromEntity).toList();
        long totalElements;
        if (page == 0 && content.size() < size) {
            totalElements = content.size();
        } else if (!content.isEmpty() && content.size() < size) {
            totalElements = (long) page * size + content.size();
        } else {
            totalElements = orders.countMatching(ownerId, statuses, type);
        }
        return new OrderPage(content, page, size, totalElements);
```
và trong `get`, `cancel`, `updateStatus`:
```java
        Order order = orders.findByIdWithItems(orderId).orElseThrow(OrderService::orderNotFound);
```

---

### 6. Cập nhật Unit Test

1. **[`FoodServiceTest.java`](../../../src/test/java/org/example/FoodServiceTest.java):**
   * Chuyển mock truy vấn đọc sang `findActiveDtosByCategoryId`, `findActiveDtoById`, `findDtoById`, `findDtosByIds`, `searchAllActiveDtos`.
   * Thêm test `activeFoodsByCategorySkipsCategoryLookupWhenFoodsExist()` xác minh `categories.existsById` không bị gọi khi danh mục có món.
   * Giữ nguyên test `reserveStockChecksAndDecrements`, `checkoutErrorsNameTheFood`, `releaseStockRestoresEvenForInactiveFood` như bản `base`.
2. **[`OrderServiceTest.java`](../../../src/test/java/org/example/OrderServiceTest.java):**
   * Cập nhật `customerListIsAlwaysScopedAndEmployeeDefaultsToActiveOrders()` kiểm tra truyền `statuses = null`, gọi `countMatching` khi trang đầy (`size = 1`) và bỏ qua `countMatching` khi trang chưa đầy (`size = 20`).
   * Đổi mock `orders.findById(1001L)` sang `orders.findByIdWithItems(1001L)`.
   * Giữ nguyên `checkoutUsesServerPricesInCartOrderAndClearsCartLast` như bản `base`.

---

## Kết quả kiểm thử sau khi chốt mốc `db` thuần

Lệnh chạy: `.\mvnw.cmd -o test` (toàn bộ dự án — không bỏ qua bài nào):

| Bộ test | Môi trường | Kết quả |
|---|---|---|
| Unit / Web / ArchUnit (`AdaptersTest`, `ArchitectureTest`, `AuthWebAndServiceTest`, `FoodCartSecurityTest`, `FoodServiceTest`, `LoginIpFilterTest`, `OrderServiceTest`, `OrderWebTest`, `RateLimiterTest`) | Maven + OpenJDK 24 (release 21) | **59 / 59 PASS** |
| `AuthIntegrationTest` | Testcontainers MySQL `8.4.13` | **8 / 8 PASS** |
| `DatabaseDesignTests` (gồm kiểm tra idempotency `schema.sql`) | Testcontainers MySQL `8.4.13` | **10 / 10 PASS** |
| `OrderIntegrationTest` | Testcontainers MySQL `8.4.13` | **14 / 14 PASS** |
| **Tổng cộng** | | **91 / 91 PASS** |
