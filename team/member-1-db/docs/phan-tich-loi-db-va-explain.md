# Phân tích sâu các lỗi và nút thắt truy vấn Database (ByteMe)

Tài liệu này tổng hợp các vấn đề về thiết kế truy vấn, index và tương tác ORM/Hibernate được phát hiện từ kết quả `EXPLAIN` / `EXPLAIN ANALYZE`, benchmark mốc `base` trên Kaggle, và rà soát mã nguồn Java/Spring Boot.

**Nguồn bằng chứng:**
* [`explain-foods.txt`](../results/phase2/explain/base/explain-foods.txt) (MySQL `8.4.13`, `6.000` món / `5.399` `ACTIVE`)
* [`explain-orders.txt`](../results/phase2/explain/base/explain-orders.txt) (MySQL `8.4.13`, `8` dòng seed)
* [`bao-cao-ket-qua.md`](../../../kaggle/results/phase2/bao-cao-ket-qua.md) (Benchmark mốc `base`, 50 VU, 4 vCPU / ~31.35 GiB RAM)
* [`schema.sql`](../../../src/main/resources/db/schema.sql) và mã nguồn tầng `repository` / `service` / `entity`

---

## Nhóm A: Truy vấn Thực đơn (`foods`)

### A1. Query dư thừa `categoryRepository.existsById` trên mỗi request đọc

* **Vị trí code:** [`FoodService.java`](../../../src/main/java/org/example/service/FoodService.java#L29-L32) (`getActiveFoods`) và [`FoodService.java`](../../../src/main/java/org/example/service/FoodService.java#L44-L52) (`searchFoods`).
  ```java
  if (categoryId != null) requireCategory(categoryId); // Query 1: SELECT ... FROM categories
  return foodRepository.findActive(categoryId)...     // Query 2: SELECT ... FROM foods
  ```
* **Bằng chứng benchmark (`bao-cao-ket-qua.md`):**
  * `GET /api/foods?categoryId=1`: median **p50 = `103.09 ms`**, **p95 = `150.68 ms`**, **`241.58 RPS`**, CPU toàn máy bão hòa **`99.2%`–`100%`** (Java `188.4%`, MySQL `184.5%`).
  * `GET /api/foods/1` (chỉ 1 query theo PK, không gọi `requireCategory`): median **p50 = `3.15 ms`**, **`479.59 RPS`**, Host CPU chỉ **`33.0%`** (MySQL `35.9%`).
* **Giải thích sâu:**
  Trong [`schema.sql`](../../../src/main/resources/db/schema.sql#L57), bảng `foods` đã có khóa ngoại `CONSTRAINT fk_foods_category FOREIGN KEY (category_id) REFERENCES categories (id)`. Nếu câu truy vấn `foods` trả về $\ge 1$ món cho `categoryId`, danh mục đó **chắc chắn tồn tại** nhờ toàn vẹn tham chiếu. Việc luôn chạy trước `existsById` làm tăng gấp đôi số round-trip JDBC/MySQL cho 100% request hợp lệ. Chỉ khi `foods` trả về danh sách rỗng mới cần kiểm tra `requireCategory` để phân biệt "danh mục tồn tại nhưng chưa có món active" (`200 []`) và "danh mục không tồn tại" (`404 CATEGORY_NOT_FOUND`).

---

### A2. Thiếu composite index `(category_id, status)` trên `foods`

* **Bằng chứng `SHOW INDEX` & `EXPLAIN` (`explain-foods.txt`):**
  Bảng `foods` (`6.000` dòng, `5.399` `ACTIVE`) hiện chỉ có 3 index:
  * `PRIMARY (id)`
  * `uq_foods_name (name)`
  * `fk_foods_category (category_id)`

  Kế hoạch thực thi của `GET /api/foods?categoryId=1`:
  ```text
  -> Filter: (f.`status` = 'ACTIVE')  (cost=82.8 rows=100) (actual time=0.0291..3.3 rows=901 loops=1)
      -> Index lookup on f using fk_foods_category (category_id=1)  (cost=82.8 rows=1001) (actual time=0.0259..2.81 rows=1001 loops=1)
  ```
  JSON plan ghi nhận: `"filtered": "10.00"`, `"rows_examined_per_scan": 1001`, `"rows_produced_per_join": 100`.
* **Giải thích sâu (cơ chế InnoDB B-Tree):**
  * Trong InnoDB, mọi secondary index tự động gắn khóa chính `id` ở cuối, nên `fk_foods_category` thực chất lưu cặp `(category_id, id)` — **không chứa cột `status`**.
  * Khi lọc `category_id = 1 AND status = 'ACTIVE'`, MySQL phải quét toàn bộ **1.001** mục trong index `fk_foods_category`, thực hiện **1.001 lần lookup về Clustered Index (`PRIMARY`)** để đọc full row (gồm cả `TEXT description`, `VARCHAR(2048) image_url`), rồi mới chạy `Filter` ở tầng server để vứt bỏ 100 món `INACTIVE` và giữ lại **901** món.
  * Do thiếu index trên `status`, optimizer đoán sai độ chọn lọc xuống còn `10%` (`100` dòng thay vì `901` dòng).
  * Nếu thay bằng composite index `(category_id, status)`, cấu trúc vật lý trong InnoDB sẽ là `(category_id, status, id)`. MySQL nhảy thẳng tới nhánh `(1, 'ACTIVE')`, chỉ đọc đúng **901** dòng và giữ nguyên thứ tự `id ASC` (không cần `filesort`). Vì `category_id` là tiền tố trái nhất, index mới này thay thế luôn index `fk_foods_category`.

---

### A3. Catch-all JPQL `(:categoryId is null or f.categoryId = :categoryId)`

* **Vị trí code:** [`FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java#L10-L22) (`findActive` và `searchActive`).
  ```sql
  where f.status = 'ACTIVE' and (:categoryId is null or f.categoryId = :categoryId)
  ```
* **Giải thích sâu:**
  Trong [`explain-foods.sql`](../../../kaggle/benchmark/explain-foods.sql#L16), script phải tự thay bằng hằng số (`NULL IS NULL` và `1 IS NULL`) để mô phỏng. Nhưng khi chạy thật qua PreparedStatement (`? IS NULL OR f.category_id = ?`), một mẫu câu SQL phải gánh 2 kế hoạch truy vấn hoàn toàn khác nhau (quét toàn bảng vs lọc theo 1 category). Khi có thêm index mới, optimizer dễ chọn plan kém ổn định hơn so với việc tách thành 2 câu query tĩnh riêng biệt.

---

### A4. Overhead Entity Hydration & `PersistenceContext` cho 901 dòng/request

* **Vị trí code:** [`FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java#L14) trả về `List<Food>` (`@Entity`), rồi [`FoodService.java`](../../../src/main/java/org/example/service/FoodService.java#L31) map `.stream().map(FoodDto::fromEntity).toList()`.
* **Bằng chứng benchmark:** Ở `GET /api/foods?categoryId=1`, **Java CPU đạt `188.4%` (peak `216.8%`)** trên thang 400% (4 vCPU), RSS ~`1703 MiB`.
* **Giải thích sâu:**
  Mỗi request đọc 901 món, Hibernate phải cấp phát 901 `@Entity Food` và đăng ký 901 entry/snapshot trạng thái ban đầu vào `PersistenceContext` (Session cấp 1), rồi code Java mới chuyển đổi tiếp sang 901 `record FoodDto` trước khi Garbage Collector thu hồi 901 entity rác. Nếu dùng JPQL DTO Projection (`select new org.example.dto.FoodDto(...)`), Hibernate đọc thẳng từ `ResultSet` vào immutable `FoodDto` và bỏ qua hoàn toàn `PersistenceContext`.

---

### A5. `LOWER(...)` dư thừa trong `searchActive` & giới hạn B-Tree với `LIKE '%...%'`

* **Vị trí code & schema:**
  * [`schema.sql`](../../../src/main/resources/db/schema.sql#L3): `SET NAMES utf8mb4 COLLATE utf8mb4_0900_as_ci;` (`_ci` = Case-Insensitive).
  * [`FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java#L19-L20): `lower(f.name) like lower(concat('%', :keyword, '%'))`.
  * [`explain-foods.txt`](../results/phase2/explain/base/explain-foods.txt#L22): `"attached_condition": "... ((lower(starter.f.name) like <cache>(lower('%pho%')) escape '!') or (lower(starter.f.description) like ...))"`.
* **Giải thích sâu:**
  Collation `utf8mb4_0900_as_ci` đã so sánh không phân biệt hoa/thường sẵn ở mức MySQL. Việc bọc thêm `LOWER()` buộc MySQL chạy hàm chuyển chữ thường trên cột `name` và `description` (`TEXT`) của từng dòng ứng viên. Ngoài ra, wildcard `%` ở đầu chuỗi (`%pho%`) làm B-Tree trên `uq_foods_name` không thể seek.

---

### A6. `GET /api/foods` (không truyền `categoryId`) quét toàn bộ 6.000 dòng

* **Bằng chứng `EXPLAIN` (`explain-foods.txt`):**
  ```text
  -> Filter: (f.`status` = 'ACTIVE')  (cost=614 rows=590) (actual time=0.0246..9.88 rows=5399 loops=1)
      -> Index scan on f using PRIMARY  (cost=614 rows=5898) (actual time=0.0223..7.35 rows=6000 loops=1)
  ```
  `access_type: "index"`, `data_read_per_join: "5M"`, `cost: "614.05"`.
* **Giải thích sâu:**
  Quét toàn bộ `PRIMARY` (Clustered Index) đọc `5 MB` dữ liệu chỉ để lọc ra `5.399/6.000` món `ACTIVE`. Lưu ý rằng vì tỷ lệ `ACTIVE` chiếm tới ~90% bảng, nếu chỉ thêm index đơn `(status)` thì MySQL có thể vẫn bỏ qua index đó vì chi phí 5.399 random lookup đắt hơn quét tuần tự `PRIMARY` — cần kiểm chứng qua `EXPLAIN ANALYZE` nếu cân nhắc index này.

---

## Nhóm B: Truy vấn Đơn hàng (`orders` & `order_items`)

### B1. Lỗi N+1 query nghiêm trọng khi phân trang `GET /api/orders`

* **Vị trí code:**
  * [`Order.java`](../../../src/main/java/org/example/entity/Order.java#L71-L74): `@OneToMany(mappedBy = "order", cascade = CascadeType.ALL)` mặc định là `FetchType.LAZY`, không có `@BatchSize`.
  * [`application.yml`](../../../src/main/resources/application.yml#L18-L23): Không cấu hình `hibernate.default_batch_fetch_size`.
  * [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java#L84-L86): `orders.findPage(...)` chỉ load `Order`, sau đó gọi `.map(OrderDto::fromEntity)`.
  * [`OrderDto.java`](../../../src/main/java/org/example/dto/OrderDto.java#L19): `order.getItems().stream()...` kích hoạt lazy-load cho từng đơn.
* **Giải thích sâu:**
  * Với `size = 20` (mặc định): 1 HTTP request phát sinh `1 (orders) + 20 (order_items) + 1 (count) = 22 câu SQL`.
  * Với `size = 100` (tối đa): phát sinh tới **102 câu SQL** cho 1 HTTP request.
  * **Bẫy `JOIN FETCH` + `Pageable`:** Không thể chỉ thêm `JOIN FETCH o.items` vào cùng câu query có `LIMIT/OFFSET`, vì 1 `Order` có nhiều `OrderItem` sẽ nhân bản số dòng trong SQL, làm `LIMIT` bị cắt sai. Hibernate sẽ phát cảnh báo `HHH90003004` và kéo toàn bộ bảng `orders` về RAM Java để cắt trang. Giải pháp đúng là **2-step fetch** (lấy `List<Long> ids` theo trang trước, rồi `JOIN FETCH` theo `WHERE o.id IN :ids`).

---

### B2. Full Table Scan (`ALL`) + `using_filesort` ở Employee queue

* **Bằng chứng `EXPLAIN` (`explain-orders.txt`):**
  Bảng `orders` hiện chỉ có `PRIMARY(id)`, `fk_orders_user(user_id)`, `fk_orders_confirmed_by(confirmed_by)` — **không có index cho `status` hay `created_at`**.
  ```text
  JSON: "access_type": "ALL", "using_filesort": true, "sort_cost": "4.00", "query_cost": "5.05"
  ```
  ```text
  -> Limit: 20 row(s)  (cost=1.05 rows=8) (actual time=0.0495..0.0515 rows=5 loops=1)
      -> Sort: o.created_at DESC, o.id DESC, limit input to 20 row(s) per chunk
          -> Filter: (o.`status` in ('PENDING','CONFIRMED','PROCESSING','SHIPPING'))
              -> Table scan on o  (cost=1.05 rows=8) (actual time=0.0144..0.028 rows=8 loops=1)
  ```
* **Giải thích sâu:**
  Ngay trên 8 dòng seed, riêng `sort_cost` đã chiếm **~79% tổng cost** (`4.00 / 5.05`). Khi hệ thống tích lũy hàng chục nghìn đơn lịch sử (`COMPLETED`, `CANCELLED`), Employee queue chỉ cần 20 đơn đang xử lý mới nhất nhưng MySQL vẫn buộc phải quét toàn bộ bảng `orders`, lọc bỏ phần lớn đơn đã hoàn tất, rồi sort toàn bộ phần còn lại trước khi lấy `LIMIT 20`.

---

### B3. `using_filesort` ở lịch sử đơn Customer + predicate thừa `IN (6 statuses)`

* **Vị trí code & bằng chứng `EXPLAIN` (`explain-orders.txt`):**
  * [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java#L80): Khi customer không truyền `status`, code gán `statuses = List.of(OrderStatus.values())` (đưa cả 6 enum vào `IN`).
  * Plan ở [`explain-orders.txt`](../results/phase2/explain/base/explain-orders.txt#L14-L16):
    ```text
    JSON: "access_type": "ref", "key": "fk_orders_user", "using_filesort": true
    "attached_condition": "(`starter`.`o`.`status` in ('PENDING','CONFIRMED','PROCESSING','SHIPPING','COMPLETED','CANCELLED'))"
    ```
    ```text
    -> Limit: 20 row(s)
        -> Sort: o.created_at DESC, o.id DESC, limit input to 20 row(s) per chunk
            -> Filter: (o.`status` in ('PENDING','CONFIRMED','PROCESSING','SHIPPING','COMPLETED','CANCELLED'))
                -> Index lookup on o using fk_orders_user (user_id=4)
    ```
* **Giải thích sâu:**
  1. Index `fk_orders_user` chỉ chứa `(user_id, id)` nên không hỗ trợ thứ tự `created_at DESC`. Nếu một khách hàng có 500 đơn, MySQL phải đọc cả 500 đơn rồi chạy `filesort` mới lấy được 20 đơn mới nhất. Với composite index `(user_id, created_at DESC, id DESC)`, MySQL chỉ cần đọc đúng 20 dòng đầu tiên trên B-Tree và dừng ngay (`using_filesort = false`).
  2. Mệnh đề `IN (tất cả 6 status)` buộc MySQL kiểm tra `status` trên từng dòng dù thực chất là "không lọc theo status".

---

### B4. Luôn chạy `countMatching` dư thừa khi phân trang

* **Vị trí code:** [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java#L84-L86)
  ```java
  List<OrderDto> content = orders.findPage(...).stream().map(OrderDto::fromEntity).toList();
  return new OrderPage(content, page, size, orders.countMatching(ownerId, statuses, type));
  ```
* **Giải thích sâu:**
  `countMatching` luôn bắn thêm 1 câu `SELECT COUNT(*)` quét lại toàn bộ điều kiện lọc, ngay cả khi trang hiện tại có ít hơn `size` phần tử (ví dụ `page = 0, size = 20`, kết quả trả về `5` dòng). Khi `content.size() < size` (ở trang 0, hoặc trang > 0 có dữ liệu), tổng số phần tử đã tính được ngay bằng `(long) page * size + content.size()`.

---

### B5. Hạn chế của dữ liệu `orders` khi chạy EXPLAIN hiện tại

Tại [`explain-orders.txt`](../results/phase2/explain/base/explain-orders.txt#L7-L8), bảng `orders` chỉ có **`8` dòng**. Ở quy mô quá nhỏ, MySQL optimizer thường chọn `Table scan` thay vì index vì đọc 1 page dữ liệu rẻ hơn nhảy B-Tree. Do đó, các điểm B1–B4 là lỗi cấu trúc đã xác định rõ từ schema/code/plan, nhưng khi thêm index mới cho `orders` cần sinh thêm dữ liệu thử nghiệm lớn (ví dụ 20.000+ đơn) để chạy lại `EXPLAIN ANALYZE` kiểm chứng.

---

## Nhóm C: Các vấn đề phụ khác (`carts`, Hibernate config & Concurrency)

1. **`CartService` (`carts` & `cart_items`):**
   * [`CartService.java`](../../../src/main/java/org/example/service/CartService.java#L109-L116): `getCart` load `Cart` rồi lazy-load `cart_items` (2 query), và vẫn gọi `foodService.findByIds(emptyList)` khi giỏ rỗng.
   * `clearCart` ([`CartService.java`](../../../src/main/java/org/example/service/CartService.java#L102-L107)): `cart.getItems().clear()` khiến Hibernate xóa từng `cart_item` bằng N câu `DELETE` riêng lẻ thay vì 1 bulk `DELETE`.
2. **Thiếu cấu hình tối ưu Hibernate trong [`application.yml`](../../../src/main/resources/application.yml#L18-L23):**
   Chưa bật `hibernate.default_batch_fetch_size`, `hibernate.jdbc.batch_size`, `hibernate.order_inserts`, `hibernate.order_updates`, `hibernate.query.in_clause_parameter_padding`.
3. **Lỗi đồng thời ở Checkout (`POST /api/orders`) — thuộc phạm vi mốc `db-cache-concurrency`:**
   * [`FoodService.java`](../../../src/main/java/org/example/service/FoodService.java#L117-L125) dùng mô hình đọc-trước-ghi-sau (`findById` → kiểm tra `stockQuantity` trong Java → trừ tồn kho khi flush).
   * Bằng chứng tại [`bao-cao-ket-qua.md`](../../../kaggle/results/phase2/bao-cao-ket-qua.md#L84-L86): khi 50 VU cùng checkout món `id = 1` (`stock = 10`), có tới **48–49/50 request thất bại vì InnoDB Deadlock `SQL Error: 1213`** và xảy ra **Lost Update** ở lượt 1 (`2` đơn `201` nhưng `final_stock = 9` thay vì `8`).

---

## Đề xuất phương án cải thiện (Mốc `db`)

Mọi thay đổi dưới đây tuân thủ 4 ràng buộc cứng của dự án:
1. **Giữ nguyên API contract:** Pass [`validate-foods.py`](../../../kaggle/benchmark/validate-foods.py) (trả toàn bộ món `ACTIVE` sắp theo `id ASC`, chưa đổi sang phân trang bắt buộc).
2. **Tuân thủ kiến trúc:** Pass [`ArchitectureTest.java`](../../../src/test/java/org/example/ArchitectureTest.java) (tầng `service` không import `spring-data`, `jakarta.persistence`, `hibernate`, `java.sql`; mọi thao tác ORM gói trong `repository`).
3. **Schema idempotent:** Pass [`DatabaseDesignTests.java`](../../../src/test/java/org/example/DatabaseDesignTests.java) (chạy lại `schema.sql` không lỗi và không đổi dữ liệu).
4. **Không đổi thông số hạ tầng đã đóng băng:** Giữ nguyên Hikari `50`, Tomcat `200`, JVM `-Xms2g -Xmx6g` để so sánh công bằng với mốc `base`.

---

### 1. Phương án cho Nhóm A (`foods`) — Ưu tiên cao nhất

#### A1. Bỏ query dư `categoryRepository.existsById` trên happy path
* **File sửa:** [`FoodService.java`](../../../src/main/java/org/example/service/FoodService.java) (`getActiveFoods` và `searchFoods`).
* **Cách làm:** Truy vấn `foods` trước; chỉ gọi `requireCategory(categoryId)` khi kết quả trả về rỗng để phân biệt `404 CATEGORY_NOT_FOUND` với `200 []`:
  ```java
  List<FoodDto> result = (categoryId == null)
          ? foodRepository.findAllActiveDtos()
          : foodRepository.findActiveDtosByCategoryId(categoryId);
  if (categoryId != null && result.isEmpty()) {
      requireCategory(categoryId);
  }
  return result;
  ```
* **Tác động:** Giảm ngay **50% số câu SQL/request** trên `GET /api/foods?categoryId=1`.

#### A2 & A6. Thêm composite index cho bảng `foods`
* **File sửa:** [`schema.sql`](../../../src/main/resources/db/schema.sql#L44-L58).
* **Cách làm:**
  ```sql
  KEY `idx_foods_category_status` (`category_id`, `status`)
  ```
  * Trong InnoDB, PK `id` tự động gắn ở cuối → khóa vật lý là `(category_id, status, id)`, loại bỏ hoàn toàn 100 PK lookup của món `INACTIVE` và giữ sẵn thứ tự `ORDER BY id ASC`.
  * Leftmost prefix là `category_id` nên MySQL dùng luôn index này cho `CONSTRAINT fk_foods_category`, không sinh thêm index đơn dư thừa.
* **Với A6 (`GET /api/foods` không có `categoryId`):** Thử nghiệm `KEY idx_foods_status (status)` bằng `EXPLAIN ANALYZE` trên bộ 6.000 dòng trước khi quyết định giữ. Vì 90% bảng là `ACTIVE`, chỉ giữ nếu MySQL thực sự chọn và giảm thời gian thực thi.

#### A3 & A4. Tách catch-all JPQL & dùng DTO Projection
* **File sửa:** [`FoodRepository.java`](../../../src/main/java/org/example/repository/FoodRepository.java).
* **Cách làm:**
  * Tách `findActive(Long categoryId)` thành 2 method chuyên biệt trả thẳng `FoodDto` qua constructor expression:
    ```java
    @Query("""
            select new org.example.dto.FoodDto(
                f.id, f.categoryId, f.name, f.description,
                f.price, f.imageUrl, f.stockQuantity, f.status)
            from Food f
            where f.categoryId = :categoryId and f.status = 'ACTIVE'
            order by f.id""")
    List<FoodDto> findActiveDtosByCategoryId(Long categoryId);
    ```
    và tương tự cho `findAllActiveDtos()` (`where f.status = 'ACTIVE' order by f.id`).
  * Bổ sung `findActiveDtoById(Long id)` (`where f.id = :id and f.status = 'ACTIVE'`) cho `GET /api/foods/{id}` để bỏ qua Entity hydration và không kéo dữ liệu dòng `INACTIVE` về Java.
* **Tác động:** Loại bỏ hoàn toàn `PersistenceContext` tracking và cấp phát trung gian 901 `@Entity Food` mỗi request → giảm tải CPU Java và GC.

#### A5. Tối ưu `searchActive`
* Tách thành 2 method có/không `categoryId` kết hợp DTO projection.
* Thử bỏ hàm `lower(...)` nhờ collation `utf8mb4_0900_as_ci` đã case-insensitive sẵn, đồng thời kiểm thử kỹ với tiếng Việt có dấu và ký tự escape (`!%`, `!_`) trong `FoodServiceTest`.
* *(Tùy chọn giai đoạn sau)*: Chỉ cân nhắc `FULLTEXT INDEX (name, description) WITH PARSER ngram` nếu `/api/foods/search` có benchmark riêng và chấp nhận đổi ngữ nghĩa tìm chuỗi con.

---

### 2. Phương án cho Nhóm B (`orders` & `order_items`)

#### B1. Triệt tiêu N+1 query bằng 2-step fetch
* **File sửa:** [`OrderRepository.java`](../../../src/main/java/org/example/repository/OrderRepository.java), [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java).
* **Cách làm:** Gói gọn trong tầng `repository` (tuân thủ `ArchitectureTest`, tránh cảnh báo `HHH90003004`):
  1. Bước 1: Query chỉ lấy `List<Long> ids` của trang hiện tại (`ORDER BY o.createdAt DESC, o.id DESC`, `LIMIT/OFFSET`).
  2. Bước 2: Nếu `ids` không rỗng, chạy `select distinct o from Order o left join fetch o.items where o.id in :ids order by o.createdAt desc, o.id desc`.
  * Với `OrderService.get(orderId)`: thêm `findByIdWithItems(long orderId)` (`left join fetch o.items`) để giảm từ 2 query xuống 1 query.
* **Tác động:** Giảm từ **22–102 câu SQL** xuống còn **2–3 câu SQL** cho mỗi request phân trang `GET /api/orders`.

#### B2 & B3. Thêm composite index cho `orders` & bỏ `status IN (all 6)`
* **File sửa:** [`schema.sql`](../../../src/main/resources/db/schema.sql#L83-L103), [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java), [`OrderRepository.java`](../../../src/main/java/org/example/repository/OrderRepository.java).
* **Index đề xuất:**
  ```sql
  KEY `idx_orders_user_created_id` (`user_id`, `created_at` DESC, `id` DESC),
  KEY `idx_orders_status_created_id` (`status`, `created_at` DESC, `id` DESC)
  ```
  * `idx_orders_user_created_id` có leftmost prefix là `user_id` nên thay thế luôn index tự sinh của `fk_orders_user`, loại bỏ hoàn toàn `filesort` ở lịch sử đơn khách hàng.
  * `idx_orders_status_created_id` phục vụ lọc theo 1 status (`ref`, 0 filesort) và loại bỏ đơn lịch sử `COMPLETED`/`CANCELLED` khỏi Employee queue.
  * *(Mở rộng nếu cần)*: Nếu đo trên dataset `orders` lớn cho thấy `IN (4 statuses)` của Employee queue vẫn bị `filesort` nặng, có thể kiểm thử thêm `KEY idx_orders_created_id (created_at DESC, id DESC)` hoặc 4 nhánh `UNION ALL` có `LIMIT`.
* **Sửa query:** Khi customer không truyền `status`, truyền `null` thay vì `List.of(OrderStatus.values())` và tách điều kiện truy vấn động trong `OrderRepository` để không sinh predicate `IN (6 statuses)` thừa.

#### B4. Bỏ `countMatching` khi đã xác định được tổng số dòng
* **File sửa:** [`OrderService.java`](../../../src/main/java/org/example/service/OrderService.java#L84-L86).
* **Cách làm:**
  * Nếu `page == 0 && content.size() < size` → `totalElements = content.size()`.
  * Nếu `page > 0 && !content.isEmpty() && content.size() < size` → `totalElements = (long) page * size + content.size()`.
  * Chỉ gọi `orders.countMatching(...)` khi `content.size() == size` hoặc (`page > 0 && content.isEmpty()`).

#### B5. Bổ sung script sinh dữ liệu `orders` lớn để verify EXPLAIN
* Viết script riêng (ví dụ `kaggle/benchmark/make-benchmark-orders.py`, không sửa `seed.sql`) sinh 20.000–50.000 đơn (tỷ lệ ~85% `COMPLETED`/`CANCELLED`, ~15% đang hoạt động) trên DB thử nghiệm riêng để chạy `EXPLAIN ANALYZE` chứng minh hiệu quả index trước/sau.

---

### 3. Phương án cho Nhóm C (`carts` & cấu hình Hibernate)

* **`CartRepository` / `CartService`:**
  * Thêm `findByUserIdWithItems` (`left join fetch c.items`) để gộp query `carts` + `cart_items`.
  * Short-circuit `if (cart.getItems().isEmpty()) return new CartDto(cart.getId(), cart.getUserId(), List.of());` trong `toCartDto` để không gọi `foodService.findByIds(List.of())`.
  * Cân nhắc bulk delete `cart_items` theo `cart_id` trong `clearCart` (đảm bảo giữ pass toàn bộ test rollback & timestamp ở [`OrderIntegrationTest.java`](../../../src/test/java/org/example/OrderIntegrationTest.java)).
* **Cấu hình Hibernate trong [`application.yml`](../../../src/main/resources/application.yml#L18-L23):**
  ```yaml
  spring:
    jpa:
      properties:
        hibernate.default_batch_fetch_size: 50
        hibernate.jdbc.batch_size: 25
        hibernate.order_inserts: true
        hibernate.order_updates: true
        hibernate.query.in_clause_parameter_padding: true
  ```

---

### 4. Ranh giới phạm vi — Những việc KHÔNG làm ở mốc `db`

* **Chưa thêm cache ứng dụng** (Caffeine/Redis) → dành riêng cho mốc **`db-cache`**.
* **Chưa sửa cơ chế trừ tồn kho ở `FoodService.reserveStock`** (atomic conditional `UPDATE foods SET stock_quantity = stock_quantity - ? WHERE id = ? AND status = 'ACTIVE' AND stock_quantity >= ?` hoặc `SELECT ... FOR UPDATE` sắp theo `foodId ASC` để xử lý Deadlock 1213 & Lost Update) → dành riêng cho mốc **`db-cache-concurrency`**.
* **Chưa đổi `GET /api/foods` sang phân trang bắt buộc** → để giữ tương thích `validate-foods.py` và so sánh ngang hàng với mốc `base`.

---

### 5. Quy trình kiểm chứng sau khi triển khai mốc `db`

1. **Đối chiếu SQL thật của Hibernate:** Bật `logging.level.org.hibernate.SQL=DEBUG` cục bộ khi chạy test để xác nhận câu SQL sinh ra, sau đó cập nhật [`explain-foods.sql`](../../../kaggle/benchmark/explain-foods.sql) và [`explain-orders.sql`](../../../kaggle/benchmark/explain-orders.sql) cho khớp truy vấn mới.
2. **Chạy toàn bộ Test Suite:** `ArchitectureTest`, `DatabaseDesignTests`, `FoodServiceTest`, `OrderServiceTest`, `OrderIntegrationTest`, `FoodCartSecurityTest`.
3. **Kiểm chứng `EXPLAIN ANALYZE`:**
   * `foods` (`categoryId = 1`): dùng `idx_foods_category_status`, `rows_examined` giảm từ `1.001` → `901`, không còn bước lọc `status` sau lookup PK.
   * `orders` (trên DB test nhiều đơn): customer history hết `filesort`, lọc 1 status hết `ALL` scan.
   * Lưu raw output vào `team/member-1-db/results/phase2/explain/db/`.
4. **Chạy benchmark mốc `db` trên Kaggle:** Chạy `validate-foods.py` PASS, đo đủ 3 lượt `GET /api/foods?categoryId=1` và 3 lượt `GET /api/foods/1`, cập nhật số liệu vào [`bao-cao-ket-qua.md`](../../../kaggle/results/phase2/bao-cao-ket-qua.md).

> [!NOTE]
> **Kỳ vọng thực tế cho mốc `db`:** CPU MySQL và số lượng SQL query sẽ giảm rõ rệt nhờ bỏ `existsById`, thêm `idx_foods_category_status` và DTO projection. Tuy nhiên, vì `GET /api/foods?categoryId=1` vẫn trả JSON **901 món** mỗi response, chi phí serialize JSON + truyền tải vẫn sẽ là trần hiệu năng chính của mốc `db` — bước nhảy lớn tiếp theo sẽ đến ở mốc **`db-cache`**.
