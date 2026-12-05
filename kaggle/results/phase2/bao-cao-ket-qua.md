# Báo cáo benchmark ByteMe — các mốc tối ưu phase 2

## Trạng thái

**Đã hoàn thành đo mốc `base` trên Kaggle (`r1`, ngày 2026-12-02 UTC).** Các mốc `db`, `db-cache`, `db-cache-concurrency` chưa triển khai và chưa đo (các ô “chưa đo” không phải số 0).

## Khóa baseline

| Mục | Ghi nhận |
|---|---|
| Commit nền | `510f6415b6af535ceec77213f0b0c7d5082123f7` |
| Working tree ứng dụng | Sạch (chỉ dùng script benchmark từ `kaggle/benchmark/` và `byteme_kaggle_benchmark.ipynb`) |
| Java thực tế | OpenJDK `21.0.13.1` (Ubuntu 24.04) |
| Spring Boot | `3.5.16` |
| MySQL thực tế | `8.4.13` (Oracle `mysql-8.4-lts` cùng máy với app và k6) |
| k6 thực tế | `v2.4.0` (`linux/amd64`) |
| Kaggle thực tế | CPU (`Accelerator: None`), `4 vCPU` (`Intel(R) Xeon(R) CPU @ 2.20GHz`), `~31.35 GiB RAM` (`31Gi` theo `free -h`) |
| Backend benchmark | `-Xms2g -Xmx6g`, Hikari `50`, Tomcat `200` |
| Dataset benchmark | `schema.sql` (`eff58721...`) + `seed.sql` từ commit nền (`b7d75021...`) + `benchmark-foods.sql` (`0b6fcbfe...`): tổng **6.000** món (`5.399` `ACTIVE`); `validate-foods.py` PASS (`foods-correctness-r1.json`) |
| Dữ liệu checkout | Fixture 50 customer (`bench_checkout_01..50`), 50 giỏ hàng (mỗi giỏ 1 món `id=1`), `stock_quantity=10`; restore snapshot trước mỗi lượt |
| Raw archive (`base`) | `byteme-base-r1-benchmark-results (1).tar.gz` (37.4 MB; lưu cục bộ tại `D:\Download1\byteme-base-r1-benchmark-results (1)\results\`) |

## Bảng kết quả đọc — điền từ summary/raw sau khi chạy

Mỗi hàng là một lượt 5 phút (`50 VU`, `0.1s` pacing, `2m` warm-up, `2m` cooldown). Throughput là RPS; lỗi là tỷ lệ lỗi HTTP/hạ tầng. CPU tiến trình từ `pidstat` (trên thang 4 vCPU = tối đa 400%), CPU máy từ `mpstat` (0–100%), RAM RSS từ `pidstat` và RAM dùng toàn máy từ `vmstat` (avg/peak).

| Mốc | Cache | Endpoint | Lượt | p50 ms | p95 ms | p99 ms | RPS | HTTP lỗi % | Java CPU % (avg/pk) / RSS MiB | MySQL CPU % (avg/pk) / RSS MiB | k6 CPU % (avg/pk) / RSS MiB | Máy CPU % (avg/pk) / RAM MiB | Raw artifact |
|---|---|---|---:|---:|---:|---:|---:|---:|---|---|---|---|---|
| base | N/A | GET /api/foods?categoryId=1 | 1 | 102.00 | 148.31 | 180.09 | 242.92 | 0.00% | 186.6 / 216.0% \| 1698 / 1701 | 185.6 / 199.0% \| 529 / 529 | 21.1 / 30.7% \| 64 / 77 | 99.2 / 100.0% \| 2977 / 2990 | `base-na-foods-r1-r1/` |
| base | N/A | GET /api/foods?categoryId=1 | 2 | 103.19 | 150.68 | 181.15 | 241.49 | 0.00% | 188.4 / 213.0% \| 1707 / 1718 | 184.1 / 196.0% \| 531 / 531 | 21.0 / 31.7% \| 64 / 74 | 99.2 / 100.0% \| 2954 / 2972 | `base-na-foods-r1-r2/` |
| base | N/A | GET /api/foods?categoryId=1 | 3 | 103.09 | 151.10 | 181.72 | 241.58 | 0.00% | 188.9 / 216.8% \| 1703 / 1705 | 184.5 / 197.0% \| 533 / 533 | 21.1 / 28.7% \| 64 / 74 | 99.3 / 100.0% \| 2955 / 2972 | `base-na-foods-r1-r3/` |
| base | N/A | GET /api/foods/1 | 1 | 3.06 | 6.13 | 9.98 | 479.99 | 0.00% | 58.2 / 91.0% \| 1649 / 1661 | 34.9 / 38.0% \| 533 / 533 | 30.2 / 52.0% \| 70 / 86 | 31.7 / 48.4% \| 2911 / 2944 | `base-na-food_detail-r1-r1/` |
| base | N/A | GET /api/foods/1 | 2 | 3.21 | 6.68 | 11.64 | 478.86 | 0.00% | 61.7 / 148.0% \| 1671 / 1673 | 36.3 / 69.0% \| 533 / 533 | 31.6 / 69.0% \| 69 / 89 | 33.6 / 73.4% \| 2820 / 2849 | `base-na-food_detail-r1-r2/` |
| base | N/A | GET /api/foods/1 | 3 | 3.15 | 6.30 | 9.95 | 479.59 | 0.00% | 60.4 / 80.0% \| 1677 / 1688 | 35.9 / 44.0% \| 535 / 535 | 31.4 / 41.0% \| 70 / 88 | 33.0 / 41.9% \| 2822 / 2851 | `base-na-food_detail-r1-r3/` |

| Mốc | Cache | Endpoint | Số lượt | p50/p95/p99 ms (median lượt) | RPS (median lượt) | HTTP lỗi % (median lượt) | CPU/RAM (median lượt) | Raw artifact |
|---|---|---|---:|---|---:|---:|---|---|
| base | N/A | GET /api/foods?categoryId=1 | 3 | 103.09 / 150.68 / 181.15 | 241.58 | 0.00% | Host CPU 99.2% \| Java 188.4% / 1703 MiB \| MySQL 184.5% / 531 MiB | `base-na-foods-r1-r1..r3/` |
| base | N/A | GET /api/foods/1 | 3 | 3.15 / 6.30 / 9.98 | 479.59 | 0.00% | Host CPU 33.0% \| Java 60.4% / 1671 MiB \| MySQL 35.9% / 533 MiB | `base-na-food_detail-r1-r1..r3/` |
| db | N/A | GET /api/foods | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db/` |
| db | N/A | GET /api/foods/1 | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db/` |
| db-cache | lạnh | GET /api/foods | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache/cold/` |
| db-cache | ấm | GET /api/foods | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache/warm/` |
| db-cache | lạnh | GET /api/foods/1 | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache/cold/` |
| db-cache | ấm | GET /api/foods/1 | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache/warm/` |
| db-cache-concurrency | lạnh | GET /api/foods | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache-concurrency/cold/` |
| db-cache-concurrency | ấm | GET /api/foods | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache-concurrency/warm/` |
| db-cache-concurrency | lạnh | GET /api/foods/1 | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache-concurrency/cold/` |
| db-cache-concurrency | ấm | GET /api/foods/1 | 3 | chưa đo | chưa đo | chưa đo | chưa đo | `raw/db-cache-concurrency/warm/` |

Ghi mỗi lượt vào [`run-summary-template.csv`](run-summary-template.csv), sau đó báo cáo median của ba lượt ở bảng tổng hợp. Không chỉ lưu giá trị gộp vì cần phát hiện độ dao động giữa các lượt.

## Tham khảo từ baseline cũ trong repo (không thay cho kết quả mới)

`kaggle/results/phase1-baseline/k6-summary.txt` ghi một workload **hỗn hợp** cũ: 500 VU tối đa, gọi menu/search/cart/login. Summary có 18.029 request, khoảng 99,48 RPS, median 1,15 s, p95 8,55 s, p99 10,02 s và HTTP failure 0%. CPU/RAM không được lưu; CSV thô không có trong repo. Báo cáo cũ ghi commit `ed8be73`, không phải commit nền hiện tại. Vì endpoint, commit, schema và workload khác nhau, các số này chỉ là bối cảnh.

## EXPLAIN và thay đổi DB

### Truy vấn đã rà từ mã nguồn

| API | Repository/service hiện tại | Lọc và sắp xếp |
|---|---|---|
| GET /api/foods | FoodRepository.findActive(categoryId) | status = ACTIVE; categoryId tùy chọn qua `(:categoryId is null OR categoryId = :categoryId)`; `ORDER BY id` tăng dần; không phân trang. |
| GET /api/foods/{id} | FoodService.getFoodById → JpaRepository.findById(id) | Tra theo khóa chính id; sau khi đọc, service kiểm tra status ACTIVE và trả 404 nếu món inactive. |
| GET /api/foods/search | FoodRepository.searchActive(keyword, categoryId) | status = ACTIVE; categoryId tùy chọn; `LOWER(name)` hoặc `LOWER(description)` chứa `%keyword%`; `ORDER BY id` tăng dần; không phân trang. |
| GET /api/orders | OrderService.list → OrderRepository.findPage/search | Customer lọc theo `user_id`; status/type tùy chọn; sắp xếp `created_at DESC, id DESC`; phân trang. Employee mặc định lấy hàng đợi PENDING/CONFIRMED/PROCESSING/SHIPPING. |

`FoodDto.fromEntity` chỉ đọc các cột trực tiếp từ Food; endpoint detail không cần join category theo mapping hiện tại. Query list trả toàn bộ món thỏa điều kiện. Source of truth là `src/main/java/org/example/repository/FoodRepository.java` và `src/main/java/org/example/service/FoodService.java`.

| Mốc | Query | Access/type | Rows ước tính / thực tế | Index dùng | Extra | Bằng chứng |
|---|---|---|---:|---|---|---|
| base | Foods list không category (`6.000` món) | `index` (quét toàn bộ PK) | `5.898` ước tính / `6.000` đọc, `5.399` trả | `PRIMARY(id)` | Không filesort; lọc `status = 'ACTIVE'` sau khi đọc (`cost=614`) | [`explain-foods.txt`](explain/base/explain-foods.txt) |
| base | Foods list `categoryId=1` | `ref` | `1.001` đọc, `901` trả | `fk_foods_category(category_id)` | Không filesort; đọc cả `INACTIVE` rồi mới lọc `status` (`actual time ~3.3ms`) | [`explain-foods.txt`](explain/base/explain-foods.txt) |
| base | Food detail `id=1` | `const` | `1` / `1` | `PRIMARY(id)` | Tra cứu 1 dòng theo PK (`actual time ~0.00017ms`) | [`explain-foods.txt`](explain/base/explain-foods.txt) |
| base | Foods search `categoryId=1, q='pho'` | `ref` | `1.001` ước tính | `fk_foods_category(category_id)` | Không filesort; `LOWER(...) LIKE '%pho%'` lọc tuần tự sau lookup | [`explain-foods.txt`](explain/base/explain-foods.txt) |
| base | Orders list (employee queue, `8` dòng seed) | `ALL` (table scan) | `8` đọc, `5` trả | Không có | `using_filesort=true` (`ORDER BY created_at DESC, id DESC`); `sort_cost=4.00/5.05` | [`explain-orders.txt`](explain/base/explain-orders.txt) |
| base | Orders list (customer `user_id=4`, `8` dòng seed) | `ref` | `3` / `3` | `fk_orders_user(user_id)` | `using_filesort=true` (`ORDER BY created_at DESC, id DESC`) | [`explain-orders.txt`](explain/base/explain-orders.txt) |
| db | Cùng queries sau thay đổi DB | chưa chạy | chưa chạy | chưa xác minh | chưa chạy | `explain/db/` |

## Checkout: latency, throughput và correctness

| Mốc | Lượt | VU | p50/p95/p99 (ms) | RPS (checkout iter/s) | HTTP/transport lỗi | 201 thành công | 409 thiếu kho | Lỗi bất ngờ (409 Deadlock 1213) | Correctness invariants | Snapshot restore |
|---|---:|---:|---|---:|---:|---:|---:|---:|---|---|
| base | 1 | 50 | 1148.20 / 1168.48 / 1169.24 | 6.97 | 0.00% (k6 coi 409 là expected) | 2 | 0 | 48 | **FAIL** — 2 đơn tạo (`qty=2`) nhưng `final_stock=9` (Lost Update); 48 lỗi Deadlock 1213 | PASS (`50/50/50/10`) |
| base | 2 | 50 | 1116.87 / 1139.15 / 1140.06 | 7.06 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (còn 9 tồn kho không bán được) | PASS (`50/50/50/10`) |
| base | 3 | 50 | 1130.92 / 1157.41 / 1164.91 | 7.01 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (còn 9 tồn kho không bán được) | PASS (`50/50/50/10`) |
| db | 1 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db | 2 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db | 3 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache | 1 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache | 2 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache | 3 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache-concurrency | 1 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache-concurrency | 2 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |
| db-cache-concurrency | 3 | 50 | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa đo | chưa kiểm tra | chưa chạy |

Kỳ vọng fixture mỗi lượt: 50 customer riêng, mỗi giỏ một đơn vị cùng món, stock đầu=10; 10 checkout hợp lệ và 40 bị từ chối thiếu hàng. Ở `base`, `checkout_unexpected_status` phản ánh 48–49 request trả HTTP 409 từ `GlobalErrors` do InnoDB `SQL Error: 1213, SQLState: 40001` (`Deadlock found when trying to get lock`), không phải `409 INSUFFICIENT_STOCK`.

## Thay đổi và sai khác môi trường

| Mốc/lượt | Thay đổi app/DB/cache/concurrency | Commit/schema/data hash | CPU/RAM Kaggle thực tế | Java/MySQL/k6 | Sai khác và ảnh hưởng |
|---|---|---|---|---|---|
| base (`r1`) | Không đổi app/schema/query (`BASE_COMMIT`) | `510f6415b6af535ceec77213f0b0c7d5082123f7`; schema `eff58721...`; seed `b7d75021...`; foods `0b6fcbfe...` | 4 vCPU (`Xeon 2.20GHz`), 31.35 GiB RAM | Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0` | Notebook sửa khởi động trực tiếp `mysqld` trên Ubuntu 24.04 và cú pháp CTE `checkout-fixture.sql`; không ảnh hưởng ứng dụng hay dataset |
| db | Chưa chạy | chưa thu thập | chưa thu thập | chưa thu thập | cần ghi migration/DDL |
| db-cache | Chưa chạy | chưa thu thập | chưa thu thập | chưa thu thập | cần ghi TTL, eviction và cách reset/prime |
| db-cache-concurrency | Chưa chạy | chưa thu thập | chưa thu thập | chưa thu thập | cần ghi loại khóa/transaction control |

## Nhận định hiện tại

1. **Nghẽn CPU khi đọc danh sách món (`GET /api/foods?categoryId=1`)**: Với 50 VU / 100 ms pacing và ~901 món trả về mỗi lần gọi, toàn bộ 4 vCPU Kaggle bị bão hòa ở **99.2%–100%** (Java ~188%, MySQL ~185%, k6 ~21%), kéo độ trễ lên **p50 ~103 ms / p95 ~151 ms / p99 ~182 ms** (~241.6 RPS). Nguyên nhân chính gồm query kiểm tra `categoryRepository.existsById` dư thừa trước mỗi lần đọc, trả full entity/JSON ~901 món mỗi request và chưa có cache ứng dụng.
2. **Đọc chi tiết (`GET /api/foods/1`) đã rất nhanh ở PK lookup**: Độ trễ **p50 ~3.15 ms / p95 ~6.30 ms**, đạt **~479.6 RPS**, CPU toàn máy chỉ ~33% (giới hạn hiện tại chủ yếu do `0.1s` pacing ở 50 VU).
3. **EXPLAIN trên 6.000 món**: `foods` thiếu composite index cho `(category_id, status, id)` và `(status, id)` nên phải đọc cả dòng `INACTIVE` rồi mới lọc, hoặc quét toàn bộ 6.000 dòng khi không có `categoryId`. `orders` bị `ALL` (table scan) + `using_filesort` ở hàng đợi nhân viên và `using_filesort` ở lịch sử đơn khách hàng.
4. **Lỗi đồng thời nghiêm trọng ở Checkout (`POST /api/orders`)**: Khi 50 VU cùng đặt món `id=1` (`stock=10`), mô hình đọc-trước-ghi-sau trong `FoodService.reserveStock` gây **Deadlock 1213 hàng loạt** (48–49/50 request thất bại) và **Lost Update** ở lượt 1 (`2` đơn thành công nhưng tồn kho cuối vẫn là `9` thay vì `8`). Mốc `db-cache-concurrency` cần dùng atomic conditional update (hoặc pessimistic lock theo thứ tự `foodId`) để đạt đúng 10 đơn `201`, 40 đơn `409 INSUFFICIENT_STOCK` và `final_stock = 0`.
