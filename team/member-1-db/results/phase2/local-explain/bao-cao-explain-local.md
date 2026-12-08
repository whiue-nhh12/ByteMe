# Báo cáo EXPLAIN local — truy vấn món và đơn hàng

## Mục đích và phạm vi

Báo cáo ghi lại query plans trên MySQL local để nhóm dùng khi xem xét cải thiện DB/query trong giai đoạn phát triển. Đây **không phải kết quả benchmark hiệu năng** và chưa chứng minh index mới sẽ làm hệ thống nhanh hơn.

## Môi trường và dữ liệu

| Thuộc tính | Ghi nhận |
|---|---|
| MySQL server | 8.4.13 |
| Database | `starter` |
| Foods | 18 dòng, 17 `ACTIVE` |
| Orders | 8 dòng |
| Output gốc món | [`explain-foods.txt`](explain-foods.txt) |
| Output gốc đơn | [`explain-orders.txt`](explain-orders.txt) |
| SQL đã chạy | [`explain-foods.sql`](../../../../../kaggle/benchmark/explain-foods.sql), [`explain-orders.sql`](../../../../../kaggle/benchmark/explain-orders.sql) |

> Dữ liệu rất nhỏ. Estimates, lựa chọn index và thời gian `actual time` có thể đổi đáng kể trên dữ liệu lớn hơn. Không dùng thời gian local này để so sánh các mốc tối ưu.

## Truy vấn thực đơn

### JPQL hiện tại

`FoodRepository.findActive(categoryId)`:

```sql
select f from Food f
where f.status = 'ACTIVE'
  and (:categoryId is null or f.categoryId = :categoryId)
order by f.id
```

`FoodRepository.searchActive(keyword, categoryId)`:

```sql
select f from Food f
where f.status = 'ACTIVE'
  and (:categoryId is null or f.categoryId = :categoryId)
  and (lower(f.name) like lower(concat('%', :keyword, '%')) escape '!'
       or lower(f.description) like lower(concat('%', :keyword, '%')) escape '!')
order by f.id
```

Chi tiết dùng `JpaRepository.findById(id)`; sau đó `FoodService` kiểm tra `status == ACTIVE` và trả 404 nếu không active. Nguồn: [FoodRepository.java](../../../../../src/main/java/org/example/repository/FoodRepository.java), [FoodService.java](../../../../../src/main/java/org/example/service/FoodService.java).

### Plan và kết quả

| Truy vấn | Type/access | Rows ước tính | Rows thực tế | Key | Extra / quan sát |
|---|---|---:|---:|---|---|
| Danh sách ACTIVE, không category | `index` — quét index | 18 examined; JSON dự đoán 1 dòng sau lọc | 18 đọc, 17 trả về | `PRIMARY(id)` | Không filesort; lọc `status` sau khi đọc. Khóa chính đáp ứng `ORDER BY id`. |
| Danh sách ACTIVE, `categoryId=1` | `ref` — lookup category | 4 examined; dự đoán 0 dòng sau lọc (`filtered=10%`) | 4 đọc, 4 trả về | `fk_foods_category(category_id)` | Không filesort; lọc status sau lookup. |
| Chi tiết `id=1` | `const` — một dòng theo PK | 1 | 1 | `PRIMARY(id)` | Không filesort. Status được kiểm tra ở service, không nằm trong SQL lookup. |
| Search category 1, keyword `pho` | `ref` — lookup category | 4 | Chưa có `EXPLAIN ANALYZE` | `fk_foods_category(category_id)` | Không filesort. `LOWER(...) LIKE '%...%'` là điều kiện lọc; wildcard đầu chuỗi không hỗ trợ lookup B-tree theo chuỗi. |

Index hiện có của `foods`: `PRIMARY(id)`, `uq_foods_name(name)`, `fk_foods_category(category_id)`.

### Diễn giải

- Query không category đọc 18 dòng để trả 17 món ACTIVE. Đây là scan nhỏ; chưa có bằng chứng cần index `status`.
- Query category dùng index khóa ngoại và không filesort để sắp theo ID.
- Ước tính lọc status lệch so với dữ liệu thực: plan dự đoán 10% còn kết quả là 17/18; với category 1 dự đoán khoảng 0,4 dòng còn thực tế 4. Trên 18 dòng, chênh lệch này chưa đủ để kết luận cần index hay sửa query.
- Search có thể phải kiểm tra từng dòng trong category do `LOWER` và wildcard đầu chuỗi. Chỉ nghiên cứu full-text hoặc cách tìm khác nếu dữ liệu lớn và benchmark cho thấy đây là điểm nghẽn.

## Truy vấn danh sách đơn

### JPQL và điều kiện

`OrderRepository.search`:

```sql
select o
from Order o
where (:userId is null or o.userId = :userId)
  and (:type is null or o.orderType = :type)
  and o.status in :statuses
order by o.createdAt desc, o.id desc
```

`OrderService.list` dùng `userId` cho customer. Employee mặc định truy vấn các status `PENDING`, `CONFIRMED`, `PROCESSING`, `SHIPPING`. Trang mặc định có 20 dòng. Nguồn: [OrderRepository.java](../../../../../src/main/java/org/example/repository/OrderRepository.java), [OrderService.java](../../../../../src/main/java/org/example/service/OrderService.java).

SQL EXPLAIN đã thay bind parameters bằng giá trị cụ thể để mô phỏng employee queue và customer `user_id=4`; đây chưa phải SQL đã capture từ Hibernate. `countMatching` là query riêng và chưa có plan trong output này.

### Plan và kết quả

Index hiện có của `orders`: `PRIMARY(id)`, `fk_orders_user(user_id)`, `fk_orders_confirmed_by(confirmed_by)`.

| Trường hợp | Type/access | Rows ước tính | Rows thực tế | Key | Extra / quan sát |
|---|---|---:|---:|---|---|
| Employee queue, không owner/type, bốn status, limit 20 | `ALL` — table scan | 8 đọc, 4 dự đoán qua filter | 8 đọc, 5 qua filter/trả về | Không có | `using_filesort=true`; sort theo `created_at DESC, id DESC`. |
| Customer `user_id=4`, mọi status, type không lọc, limit 20 | `ref` — index lookup | 3 | 3 | `fk_orders_user(user_id)` | `using_filesort=true`; sort theo `created_at DESC, id DESC`. |

### Diễn giải

- Employee query quét 8 đơn vì không lọc owner; customer query dùng index user và đọc 3 đơn. Cả hai đều sort kết quả. Với dữ liệu hiện có chi phí rất nhỏ; cần đo lại khi bảng có nhiều đơn.
- Customer plan cho thấy index hiện tại thu hẹp đúng theo `user_id`, nhưng không cung cấp thứ tự `created_at, id`.
- Employee queue lọc nhiều status nhưng không có index phù hợp được chọn trong plan hiện tại. Không thể suy ra index mới sẽ cải thiện khi chỉ có 8 dòng.

## Hướng phát triển dựa trên bằng chứng

1. **Chưa thêm index hoặc sửa query.** Quy mô local (18 foods, 8 orders) quá nhỏ để chứng minh lợi ích hiệu năng.
2. Chạy lại EXPLAIN trên bộ dữ liệu lớn, cố định; giữ cả JSON estimates và `EXPLAIN ANALYZE`. Nếu có thể, bật SQL/bind logging để đối chiếu SQL thực tế của Hibernate với câu mô phỏng.
3. Nếu order list còn tốn thời gian và filesort đáng kể, thử index ứng viên trên bản DB riêng; ví dụ index bắt đầu bằng `user_id` cho truy vấn customer rồi sắp theo `created_at, id`. Với employee status `IN (...)`, cần kiểm tra plan và đo, không áp dụng theo phỏng đoán.
4. Sau mỗi thay đổi, so sánh plan, p50/p95/p99, throughput, tỷ lệ lỗi và ảnh hưởng ghi. Giữ lại kết quả không cải thiện hoặc lượt lỗi.

## Kết luận

Plan hiện tại dùng đúng `PRIMARY` cho chi tiết, `fk_foods_category` cho lọc món và `fk_orders_user` cho danh sách đơn của customer. Những điểm cần theo dõi khi dữ liệu tăng là scan/filter danh sách món không category, tìm kiếm chứa chuỗi và filesort của order list. Đây là giả thuyết cần benchmark, chưa phải kết luận cần sửa schema.
