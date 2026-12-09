# Báo cáo tổng kết Pha 2 — ByteMe

> Báo cáo này tách số đo theo workload và phiên bản mã nguồn được ghi trong từng artifact. Các kết quả kiểm thử/batch benchmark không có SHA trong log được ghi kèm giới hạn xác minh.

## Thông tin báo cáo

- Môn học / lớp: `[điền]`
- Nhóm / thành viên: `[điền tên và vai trò của thành viên 1, 2, 3]`
- Giảng viên: `[điền]`
- Ngày chốt báo cáo: `[điền]`
- Nhánh dùng cho bản cuối: `[ghi nhánh thực tế]`; SHA ứng dụng Final dùng cho benchmark: `8e27268c2ca49f76d2b2cb2f14199d8852bc7590`
- Môi trường demo: `[máy, Java, Docker, MySQL, phiên bản ứng dụng]`

## 1. Tóm tắt

Pha 2 thay đổi truy vấn và index của database, thêm Caffeine cache cho dữ liệu đọc thực đơn, đồng thời bổ sung kiểm soát đồng thời, cập nhật tồn kho an toàn và `Idempotency-Key` cho checkout.

Số đo hiện có cho endpoint danh mục ở mốc `db` ghi nhận p95 giảm từ 150,68 ms xuống 125,10 ms và RPS tăng từ 241,58 lên 268,83 so với Base. Endpoint chi tiết món gần như không đổi. Benchmark cache bật/tắt ở `RATE=30` ghi nhận p95 giảm 71,7%–28,3% tùy endpoint; ZIP thiếu SHA và metadata môi trường. Checkout A/B cũ cho thấy mode bật đạt các invariant đã kiểm tra, nhưng một số p95/p99 tăng. Các kết quả này thuộc workload và mốc mã nguồn riêng, không chứng minh mọi tính năng của bản Final đều tăng hiệu năng.

Surefire cục bộ ghi 128 test, 0 failure, 0 error, 0 skipped với MySQL Testcontainers 8.4.13. Theo xác nhận của nhóm, đây là lần chạy trên code Final; log không ghi SHA. Các kết quả Final và hạng mục còn thiếu được phân biệt trong mục 8.

## 2. Phạm vi và hệ thống

### 2.1. Phạm vi Pha 2

Ứng dụng là hệ thống một nhà hàng, chạy backend Spring Boot kết nối MySQL. Cache Caffeine nằm trong bộ nhớ từng backend instance, không chia sẻ giữa nhiều instance. Pha 2 tập trung vào truy vấn/index, cache đọc thực đơn và tính đúng đắn của giỏ hàng, checkout, hủy đơn, retry.

### 2.2. Kiến trúc và luồng chính

Request đi qua controller, service, repository và MySQL. Đọc thực đơn có thể trả từ cache; tìm kiếm và checkout đọc dữ liệu từ database. Checkout xử lý giỏ, tồn kho, order và idempotency key trong transaction. Hủy đơn khóa order, cập nhật trạng thái và hoàn kho trong transaction.

Nguồn: [sơ đồ kiến trúc](docs/architecture-single-restaurant.md), [thiết kế database](docs/database-design.md), [use case UC01–UC18](docs/Project%20KTPM.md).

### 2.3. Môi trường và cấu hình

Các batch Kaggle `base`, `db` và `db-cache` dùng Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0`, 4 vCPU và khoảng 31,3 GiB RAM; benchmark đọc dùng 6.000 món, trong đó 5.399 ACTIVE. Checkout A/B Kaggle cũ dùng MySQL `8.0.46`; cloud verification dùng 2 vCPU và MySQL `8.0.46`. Không gộp các số đo giữa các môi trường này.

Trong cấu hình ứng dụng hiện hành, MySQL dùng InnoDB, UTC và Hikari tối đa 50 kết nối. JVM, Tomcat, dữ liệu và SHA cụ thể được ghi theo từng batch trong các nguồn bên dưới; không suy rộng cấu hình một batch cho batch khác.

Nguồn: [cấu hình database](docs/database-design.md), [cấu hình benchmark](kaggle/benchmark/benchmark.yaml), [kế hoạch chạy Kaggle](docs/benchmark/ke-hoach-thuc-hien.md).

## 3. Vấn đề ở Pha 1 và thay đổi Pha 2

| Vấn đề | Thay đổi Pha 2 | Tiêu chí / bằng chứng |
| --- | --- | --- |
| Truy vấn thực đơn và danh sách đơn đọc nhiều dữ liệu hoặc sắp xếp dư thừa | Index, truy vấn có điều kiện, DTO projection, hai bước lấy đơn và item | `EXPLAIN`, correctness API, latency và tài nguyên |
| Đọc thực đơn lặp lại tạo tải DB | Caffeine cho danh sách và chi tiết món, có giới hạn, TTL, invalidation | So sánh cache bật/tắt; kiểm tra invalidation và dữ liệu checkout không lấy từ cache |
| Checkout đồng thời có thể gây sai tồn kho, double checkout, hoàn kho trùng hoặc deadlock | Cập nhật tồn kho có điều kiện, thứ tự khóa, kiểm soát giỏ/đơn và rollback | A/B correctness, integration test và audit DB |
| Client retry sau khi mất response có thể gửi lại ý định đặt hàng | `Idempotency-Key` tùy chọn, lưu fingerprint và response | Replay cùng payload, từ chối payload khác, không ghi trùng |

Nguồn baseline: [báo cáo tải Pha 1](team/member-1-db/results/phase1-baseline/README.md), [phân tích DB và EXPLAIN](team/member-1-db/docs/phan-tich-loi-db-va-explain.md), [khảo sát checkout trước cải tiến](team/member-2-checkout/docs/phase2/checkout-before.md).

## 4. Các cải tiến đã triển khai

### 4.1. Truy vấn và schema database

Mốc `db` thêm `idx_foods_category_status(category_id, status)`, `idx_orders_user_created_id(user_id, created_at DESC, id DESC)` và `idx_orders_status_created_id(status, created_at DESC, id DESC)`. Truy vấn thực đơn tách nhánh có/không có `categoryId`, dùng DTO projection và bỏ lần kiểm tra `existsById` dư trên nhánh có kết quả. Danh sách order dùng truy vấn theo trang và fetch item theo bước riêng.

Trong EXPLAIN trên 6.000 món, query danh mục Base dùng `fk_foods_category`, đọc 1.001 dòng rồi lọc còn 901 ACTIVE; mốc DB dùng index ghép, đọc/trả đúng 901 dòng và không filesort. `EXPLAIN ANALYZE` ghi khoảng 3,3 ms ở Base và 3,17 ms ở DB; đây là truy vấn đơn trên fixture, không thay cho benchmark API nhiều lượt. Query không lọc category vẫn quét 6.000 dòng theo PRIMARY.

Với bảng order chỉ có 8 dòng seed, query queue nhân viên chuyển từ table scan sang range scan nhưng vẫn filesort; query lịch sử khách hàng dùng index mới và bỏ filesort. Fixture này xác nhận lựa chọn plan, chưa chứng minh hiệu năng ở quy mô orders lớn.

- Kết quả EXPLAIN trước/sau cho `foods`: [base](team/member-1-db/results/phase2/explain/base/explain-foods.txt), [db](team/member-1-db/results/phase2/explain/db/explain-foods.txt), [db-cache](team/member-1-db/results/phase2/explain/db-cache/explain-foods.txt).
- Kết quả EXPLAIN trước/sau cho `orders`: [base](team/member-1-db/results/phase2/explain/base/explain-orders.txt), [db](team/member-1-db/results/phase2/explain/db/explain-orders.txt), [db-cache](team/member-1-db/results/phase2/explain/db-cache/explain-orders.txt).
- Đối chiếu API/dữ liệu: các file `foods-correctness-*.json` trong từng thư mục EXPLAIN.
- Phân tích và giới hạn: [phân tích lỗi DB và EXPLAIN](team/member-1-db/docs/phan-tich-loi-db-va-explain.md); [EXPLAIN local](team/member-1-db/results/phase2/local-explain/bao-cao-explain-local.md).

Kết quả API đọc của mốc `db` được tổng hợp ở mục 6.2. Chênh lệch đó đo cả thay đổi của mốc DB trong cùng workload; không thể quy toàn bộ mức giảm p95 cho riêng một index hoặc DTO projection.

### 4.2. Cache thực đơn

Caffeine giữ `active-foods` theo `categoryId` (hoặc key `all`) và `active-food-details` theo `foodId`. Mỗi cache có TTL 5 phút, giới hạn 1.000 entry và bật mặc định; `APP_CACHE_ENABLED=false` dùng `NoOpCacheManager`. Cache miss được tuần tự hóa trong service. Sau commit, các thao tác tạo/sửa/ẩn món và trừ/hoàn kho xóa cache danh sách; sửa/ẩn món và thay đổi tồn kho xóa detail tương ứng. Checkout luôn lấy giá, trạng thái và tồn kho từ database.

- Thiết kế, luồng invalidation và test: [menu-cache.md](team/member-3-cache/docs/menu-cache.md).
- So sánh cache bật/tắt ở `RATE=30`: [phân tích benchmark](team/member-3-cache/benchmark/cache-toggle/benchmark-analysis.md), [raw ZIP](team/member-3-cache/benchmark/cache-toggle/benchmark-results.zip), [script tải](team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js).
- Benchmark cache `base`/`db`/`db-cache`: [báo cáo tổng hợp](kaggle/results/phase2/bao-cao-ket-qua.md), [biểu đồ P95](kaggle/results/phase2/read-p95-comparison.svg), [bảng run](kaggle/results/phase2/run-summary-template.csv).

Benchmark cache bật/tắt được ghi riêng ở mục 6.3. Các số `base`/`db`/`db-cache` ở mục 6.2 có SHA theo CSV; chúng không tự đại diện cho code Final. ZIP bật/tắt không lưu source SHA, MySQL version, Kaggle CPU/RAM hoặc hash dataset đầy đủ.

### 4.3. Checkout, hủy đơn và idempotency

Concurrency control bật mặc định. Checkout cập nhật tồn kho có điều kiện và xử lý food theo `foodId` tăng dần; các thao tác trên cùng customer khóa hàng user trước khi đọc/sửa giỏ. Hủy đơn khóa order và hoàn kho theo thứ tự food ID. `Idempotency-Key` là tùy chọn, dài 1–64 ký tự ASCII trong `[A-Za-z0-9._-]`, có phạm vi theo user. Key thành công lưu fingerprint SHA-256 và response trong cùng transaction với order; cùng key/payload replay response, cùng key/payload khác trả `409 IDEMPOTENCY_KEY_REUSED`. Checkout lỗi rollback và không lưu key.

- Thiết kế và hành vi hiện tại: [checkout-design.md](team/member-2-checkout/docs/phase2/checkout-design.md).
- Hợp đồng và cách lưu/replay: [checkout-idempotency.md](team/member-2-checkout/docs/phase2/checkout-idempotency.md).
- OpenAPI hiện hành: [openapi.yaml](src/main/resources/static/openapi.yaml).
- Test tích hợp: [OrderIntegrationTest.java](src/test/java/org/example/OrderIntegrationTest.java); test unit/service và web được liệt kê trong các tài liệu checkout.

Các hợp đồng HTTP và invariant được mô tả trong tài liệu thiết kế/triển khai và các test tích hợp được dẫn ở mục 5. Bằng chứng benchmark tải A/B được ghi riêng ở mục 6.4–6.5; không dùng chúng để suy ra hiệu năng của mã Final.

#### Deadlock khi thêm món vào giỏ

Hai log lịch sử ghi nhận `409 CONCURRENT_UPDATE`, MySQL error `1213`, SQLState `40001`; transaction bị rollback. Audit cuối lượt không có stock drift, nhưng không có request-level audit/deadlock graph để xác định trạng thái từng cart row hoặc chu kỳ khóa. Code hiện khóa món trước khi ghi `cart_items`; hai scenario race mục tiêu trên Final vẫn cần kết quả riêng ở mục 8. Không suy ra từ hai lỗi lịch sử rằng dữ liệu tồn kho sai hoặc mọi thao tác ghi deadlock.

Nguồn: [README A/B Kaggle và log deadlock](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md), [test thêm giỏ đồng thời với checkout](src/test/java/org/example/OrderIntegrationTest.java), [thiết kế checkout](team/member-2-checkout/docs/phase2/checkout-design.md).

## 5. Kiểm thử và bằng chứng correctness

### 5.1. Maven suite

- Lệnh: `./mvnw test` (Windows: `./mvnw.cmd test`).
- Surefire cục bộ ngày 08/12/2026 ghi 14 XML suite, 128 test, 0 failure, 0 error, 0 skipped; Testcontainers dùng MySQL 8.4.13. Theo xác nhận của nhóm, suite chạy trên code Final. Log không lưu source SHA; cần giữ XML/text trong artifact bàn giao để người đọc kiểm tra kết quả.
- Nguồn test: [README kiểm thử](README.md), [plan-final.md](docs/plan-final.md), [Testcontainers checkout](src/test/java/org/example/OrderIntegrationTest.java), [test schema](src/test/java/org/example/DatabaseDesignTests.java), [test auth](src/test/java/org/example/AuthIntegrationTest.java).

### 5.2. Kiểm thử API và kiến trúc

Maven suite bao gồm `ArchitectureTest`, `DatabaseDesignTests`, các test web/service và Testcontainers. Kết quả tổng hợp là 128/128 test pass như mục 5.1; không có báo cáo smoke-test API riêng trong các artifact được dẫn ở đây.

### 5.3. Các invariant có test

Test tích hợp có ca tranh món cuối, checkout đua add-to-cart, double checkout, checkout đua hủy, replay cùng key, từ chối payload khác, rollback và cache invalidation. Các ca cache stale xác nhận checkout vẫn dùng stock/price/status từ database. Đây là bằng chứng kiểm thử chức năng; nó không thay cho benchmark nhiều lượt hoặc kết quả race có audit trên fixture Final.

Nguồn test bổ sung: [menu-cache.md](team/member-3-cache/docs/menu-cache.md), [OrderIntegrationTest.java](src/test/java/org/example/OrderIntegrationTest.java), [OrderServiceTest.java](src/test/java/org/example/OrderServiceTest.java), [OrderWebTest.java](src/test/java/org/example/OrderWebTest.java).

## 6. Benchmark và kết quả đo

Mỗi mục benchmark phải ghi source SHA/JAR, MySQL thực tế, Java/k6, cấu hình máy, dataset/hash, workload, số lần lặp, cách reset DB và vị trí raw data. Chỉ so sánh các lượt có cùng điều kiện; tách rõ correctness khỏi hiệu năng.

### 6.1. Baseline tải Pha 1

Chạy ngày 26/10/2026 trên Kaggle CPU: tối đa 500 VU; workload hỗn hợp gọi `GET /api/foods`, `GET /api/foods/search`, `GET /api/cart` và `POST /api/auth/token`; MySQL 8 cùng máy. `k6-summary.txt` ghi 18.029 request, 99,477 request/s (xấp xỉ 99,48), HTTP lỗi 0/18.029, checks 18.028/18.028, p50 1,15 s, p90 7,33 s, p95 8,55 s, p99 10,02 s và max 11,85 s. Ngưỡng p95 < 500 ms và p99 < 1.200 ms không đạt. CPU/RAM server và số liệu tách theo endpoint không được thu; vì vậy baseline này chỉ làm bối cảnh, không so trực tiếp với T1 đọc thực đơn.

**Khác biệt nguồn:** README baseline ghi p50/p95 là 1,16/8,56 s, còn `k6-summary.txt` ghi 1,15/8,55 s. Dùng số trong `k6-summary.txt` ở đây; không gộp hai bộ số.

Nguồn: [README baseline](team/member-1-db/results/phase1-baseline/README.md), [k6 summary](team/member-1-db/results/phase1-baseline/k6-summary.txt), [biểu đồ](team/member-1-db/results/phase1-baseline/load_test_report.png).

### 6.2. Kaggle `base` → `db` → `db-cache`

Các số dưới đây là median của ba lượt, endpoint chạy riêng, 50 VU/pacing 100 ms, MySQL 8.4.13, 6.000 món; HTTP lỗi là 0% ở mọi hàng. `db-cache` cold/warm dùng SHA `02635a5…`, không phải Final. Số liệu per-run, CPU/RAM và hash đầy đủ có trong [báo cáo benchmark phase 2](kaggle/results/phase2/bao-cao-ket-qua.md) và [CSV](kaggle/results/phase2/run-summary-template.csv).

| Mốc / trạng thái cache | Endpoint | p50 (ms) | p95 (ms) | p99 (ms) | RPS | Java CPU avg / RSS (MiB) | MySQL CPU avg / RSS (MiB) | Host CPU avg |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Base | Danh mục | 103.09 | 150.68 | 181.15 | 241.58 | 188.4% / 1,703 | 184.5% / 531 | 99.2% |
| DB | Danh mục | 82.01 | 125.10 | 157.95 | 268.83 | 165.1% / 1,678 | 202.2% / 530 | 99.2% |
| db-cache cold | Danh mục | 3.54 | 9.04 | 41.23 | 469.57 | 134.2% / 1,512 | 1.4% / 528 | 49.5% |
| db-cache warm | Danh mục | 3.66 | 7.53 | 11.80 | 475.83 | 124.3% / 1,630 | 1.3% / 534 | 48.3% |
| Base | Chi tiết món | 3.15 | 6.30 | 9.98 | 479.59 | 60.4% / 1,671 | 35.9% / 533 | 33.0% |
| DB | Chi tiết món | 3.47 | 6.33 | 10.14 | 477.78 | 67.6% / 1,713 | 40.0% / 532 | 37.3% |
| db-cache cold | Chi tiết món | 2.20 | 4.94 | 11.22 | 481.67 | 46.7% / 1,504 | 1.3% / 530 | 20.7% |
| db-cache warm | Chi tiết món | 2.17 | 4.35 | 6.74 | 484.08 | 34.5% / 1,633 | 1.3% / 534 | 17.3% |
| db-cache-concurrency cold | Danh mục | 3.35 | 7.89 | 37.47 | 471.15 | 132.2% / 1,510 | 1.4% / 529 | 47.8% |
| db-cache-concurrency warm | Danh mục | 3.42 | 6.87 | 11.01 | 477.35 | 122.4% / 1,655 | 1.3% / 534 | 46.7% |
| db-cache-concurrency cold | Chi tiết món | 1.90 | 4.08 | 10.77 | 483.42 | 46.3% / 1,493 | 1.3% / 531 | 20.0% |
| db-cache-concurrency warm | Chi tiết món | 1.87 | 3.70 | 5.29 | 485.89 | 33.7% / 1,655 | 1.3% / 536 | 16.7% |

CPU tiến trình Java/MySQL là phần trăm theo tiến trình (có thể vượt 100% trên máy nhiều lõi); host CPU là phần trăm toàn máy. RSS là mức trung bình. Các hàng `db-cache-concurrency` là batch ngày 08/12/2026, cùng commit ứng dụng `02635a579fb852c894929751167ef0cc393d171d` nhưng JAR SHA khác batch `db-cache` ngày 05/12. Không quy chênh lệch giữa hai batch cho một thay đổi code đơn lẻ. Các mốc Base/DB/db-cache cũng không phải phép đo Final.

Nguồn: [báo cáo phase 2](kaggle/results/phase2/bao-cao-ket-qua.md), [summary CSV](kaggle/results/phase2/run-summary-template.csv), [EXPLAIN](team/member-1-db/results/phase2/explain), [raw artifact và đường dẫn lưu](kaggle/results/phase2/raw/README.md).

### 6.3. Cache bật/tắt — `RATE=30`

Workload hỗn hợp: 40% toàn menu, 30% danh mục, 30% chi tiết; 3 lượt mỗi chế độ. Median p95 bật/tắt lần lượt là: toàn menu `12.169/42.960 ms` (giảm 71,7%), danh mục `4.089/10.532 ms` (giảm 61,2%), chi tiết `2.504/3.494 ms` (giảm 28,3%). Cả sáu lượt có checks pass, HTTP errors 0 và dropped iterations 0. Không gộp với T1 50 VU/pacing 100 ms. ZIP và báo cáo phân tích không xác định source SHA, MySQL version, cấu hình Kaggle/CPU/RAM hay hash dataset đầy đủ; các số này chỉ mô tả batch cache-toggle, không được gán cho Final.

Nguồn: [phân tích cache bật/tắt](team/member-3-cache/benchmark/cache-toggle/benchmark-analysis.md), [ZIP raw](team/member-3-cache/benchmark/cache-toggle/benchmark-results.zip), [quy trình đề xuất chạy lại có metadata](team/member-3-cache/benchmark/cache-toggle/am.md).

### 6.4. Checkout A/B — Kaggle CPU

Batch trên commit `abfc0d9`, MySQL 8.0.46, Kaggle 4 vCPU/30 GB, 100 customer/VU và 2.000 vòng mỗi cấu hình; mỗi cấu hình có ba lượt. A (control tắt) không đạt correctness: deadlock checkout 17.301/18.000 (96,1%) ở hai món và 16.142/17.997 (89,7%) ở một món; có 16 và 39 lỗi 5xx tương ứng. Ở một món, A ghi 392 lần hoàn kho trùng và stock drift `+190/+141/+172`. B (control bật) đạt các tiêu chí trong cả sáu lượt: không deadlock/5xx, oversell, duplicate order, duplicate restock hay stock drift. Đây là bằng chứng lịch sử trên cấu hình cũ, không phải hiệu năng Final/MySQL 8.4.13; số p50/p95/p99/RPS từng cấu hình nằm trong [README A/B](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md).

Nguồn tổng hợp: [README A/B Kaggle](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md). Raw từng lượt: [1 món](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item) và [2 món](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/2items). Log hai deadlock cart: [run 1](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item/run1/server-B.log), [run 3](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item/run3/server-B.log).

### 6.5. Checkout A/B — cloud 2 vCPU

Chỉ dùng làm kiểm chứng correctness/harness trên môi trường khác (2 vCPU, MySQL 8.0.46); không so latency/RPS với Kaggle. Báo cáo lượt 2 món ghi nhận oversell 15 đơn vị ở A; chi tiết invariant và các lượt còn lại ở [README cloud](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/README.md) và các báo cáo 1 món/2 món bên dưới.

Nguồn: [README cloud](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/README.md), báo cáo [1 món](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/1item/ab-report.md), [2 món](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/2items/ab-report.md).

### 6.6. Base lịch sử — Final đã chốt

Đây là phép so sánh chính cho hiệu năng đọc. Final SHA đã chốt là `8e27268c2ca49f76d2b2cb2f14199d8852bc7590`. Giữ ba lượt Base mỗi endpoint từ [summary CSV](kaggle/results/phase2/run-summary-template.csv); chỉ chạy mới ba lượt Final cho mỗi endpoint theo workload lịch sử: endpoint riêng, 50 VU, pacing 100 ms, warm-up 2 phút, đo 5 phút, Java 21, MySQL 8.4.13 và dataset 6.000 món. Cache Final bật theo cấu hình mặc định. Không đo lại Base và không đưa `GET /api/foods` toàn menu vào so sánh vì không có baseline tương ứng.

| Endpoint | Mốc | Lượt | Requests | p50 (ms) | p95 (ms) | p99 (ms) | RPS | HTTP lỗi | Dropped iterations | Artifact |
|---|---|---:|---:|---:|---:|---:|---:|---:|---|---|
| `/api/foods?categoryId=1` | Base | 1 | 72,918 | 102.00 | 148.31 | 180.09 | 242.92 | 0% | Không có trong summary CSV | `base-na-foods-r1-r1` |
| `/api/foods?categoryId=1` | Base | 2 | 72,487 | 103.19 | 150.68 | 181.15 | 241.49 | 0% | Không có trong summary CSV | `base-na-foods-r1-r2` |
| `/api/foods?categoryId=1` | Base | 3 | 72,508 | 103.09 | 151.10 | 181.72 | 241.58 | 0% | Không có trong summary CSV | `base-na-foods-r1-r3` |
| `/api/foods?categoryId=1` | Final | 1 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |
| `/api/foods?categoryId=1` | Final | 2 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |
| `/api/foods?categoryId=1` | Final | 3 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |
| `/api/foods/1` | Base | 1 | 144,031 | 3.06 | 6.13 | 9.98 | 479.99 | 0% | Không có trong summary CSV | `base-na-food_detail-r1-r1` |
| `/api/foods/1` | Base | 2 | 143,697 | 3.21 | 6.68 | 11.64 | 478.86 | 0% | Không có trong summary CSV | `base-na-food_detail-r1-r2` |
| `/api/foods/1` | Base | 3 | 143,923 | 3.15 | 6.30 | 9.95 | 479.59 | 0% | Không có trong summary CSV | `base-na-food_detail-r1-r3` |
| `/api/foods/1` | Final | 1 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |
| `/api/foods/1` | Final | 2 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |
| `/api/foods/1` | Final | 3 | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[điền]` | `[artifact / link]` |

| Endpoint | Base median p50 (ms) | Final median p50 (ms) | Base median p95 (ms) | Final median p95 (ms) | Thay đổi p95 (%) | Base median p99 (ms) | Final median p99 (ms) | Base median RPS | Final median RPS |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| `/api/foods?categoryId=1` | 103.09 | `[tính]` | 150.68 | `[tính]` | `[tính]` | 181.15 | `[tính]` | 241.58 | `[tính]` |
| `/api/foods/1` | 3.15 | `[tính]` | 6.30 | `[tính]` | `[tính]` | 9.98 | `[tính]` | 479.59 | `[tính]` |

Thay đổi p95 (%) = `(Base median p95 − Final median p95) / Base median p95 × 100%`. Báo cả ba lượt, median và độ phân tán; không kết luận nếu tải không hợp lệ hoặc biến động giữa các lượt chưa được giải thích. Summary Base có CPU/RSS và HTTP error rate, nhưng không có health, checks hay dropped iterations; raw Base không có trong workspace để bổ sung các trường này.

| Thuộc tính cần ghi cho Final | Giá trị / artifact |
|---|---|
| Commit SHA, JAR SHA-256, runner/script SHA-256 | `[điền]` |
| Java, MySQL `SELECT VERSION()`, k6 | `[điền]` |
| CPU/RAM máy; JVM, Hikari, Tomcat | `[điền]` |
| Dataset và seed SHA-256; schema SHA-256 theo Final | `[điền/xác nhận]` |
| Thời điểm, session, health, checks, dropped iterations | `[điền từ manifest/raw]` |
| Raw CSV/JSON, log, monitor và manifest từng lượt | `[link/path]` |

Base chạy ngày 2026-12-02 trong Kaggle session lịch sử; Final là batch mới nên không ghép thành phép đo cùng thời điểm. Raw Base và hash runner theo từng lượt không có trong workspace; runner trong repo phù hợp workload nhưng không đủ chứng minh byte-for-byte giống runner Base. Hai SHA có thể dùng schema khác nhau: giữ schema tương ứng từng mốc, đồng thời giữ cùng seed và dataset món. Nêu rõ các giới hạn này trong kết luận, không suy ra throughput tối đa từ cấu hình 50 VU/pacing 100 ms.

### 6.7. Kiểm tra race mục tiêu trên Final

Đây là hai phép A/B correctness/độ ổn định, không gộp latency vào T1. Mỗi ca chạy trên cùng Final JAR, schema và fixture ở hai mode `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false` và `true`; giữa A/B chỉ đổi cờ này. Restore cùng fixture trước từng lượt, ghi rõ số lượt đã chạy và lưu request, HTTP status/SQLState, log backend, rollback cùng audit DB.

**Nhiều request thêm cùng món vào cùng giỏ**

- Fixture: một customer, một food, tồn kho đủ; gửi đồng thời 20 request add quantity 1. Ghi số lượt và kết quả riêng cho từng mode.
- Ở mode bật, nếu cả 20 request được chấp nhận thì kỳ vọng đúng một cart row với tổng quantity 20. Lưu số request thành công/thất bại, deadlock/5xx, cart rows, tổng quantity và trạng thái DB sau lượt.
- Nếu chạy mode tắt, ghi kết quả quan sát được; không mặc định correctness tương đương.

**Add-to-cart đồng thời checkout cùng customer**

- Fixture ban đầu: cùng customer có một unit của food trong giỏ, tồn kho dư; ghi số lượt và mode concurrency control.
- Một kết quả hợp lệ phải tương đương một thứ tự tuần tự: add trước thì order quantity 2, cart rỗng, stock giảm 2; checkout trước thì order quantity 1, cart còn quantity 1, stock giảm 1.
- Ghi status/SQLState, deadlock/5xx, order/cart/stock trước-sau, rollback/partial write và artifact audit. Không xem “không gặp deadlock trong số lượt đã chạy” là chứng minh không thể deadlock.

**Bằng chứng hiện có, không thay thế hai ca trên:** batch `db-cache-concurrency` ngày 2026-12-08 có ba lượt checkout với 50 customer riêng, mỗi giỏ một unit, stock ban đầu 10; mỗi lượt tạo 10 đơn, từ chối 40 giỏ thiếu hàng, 100/100 checks pass, HTTP error 0%, stock cuối 0. Audit xác nhận 10 order items tổng quantity 10, giỏ khách thành công được xóa, giỏ bị từ chối được giữ và không có đơn trùng/thiếu item/snapshot sai. Batch dùng SHA `02635a579fb852c894929751167ef0cc393d171d`, không phải Final; `environment.txt` không ghi giá trị cờ concurrency. Chi tiết và nguồn: [báo cáo benchmark phase 2](kaggle/results/phase2/bao-cao-ket-qua.md).

**Maven suite:** Surefire cục bộ ghi 128 test, 0 failure/error/skipped với MySQL container 8.4.13 lúc 15:28 ngày 08/12/2026. Theo xác nhận của nhóm, đây là lần chạy trên code Final; log không ghi SHA. Giữ kết quả này làm bằng chứng test theo xác nhận của nhóm và lưu các file Surefire vào artifact bàn giao. Không cần chạy lại suite nếu code không thay đổi.

Hướng dẫn và artifact tham chiếu: [raw benchmark cần lưu](kaggle/results/phase2/raw/README.md), [cấu hình benchmark](kaggle/benchmark/benchmark.yaml), [test checkout/add](src/test/java/org/example/OrderIntegrationTest.java).

## 7. Phân tích tổng hợp

### 7.1. Hiệu năng đọc

Ở workload Kaggle 50 VU/pacing 100 ms, mốc `db` giảm p95 danh mục từ 150,68 xuống 125,10 ms (16,99%) và tăng RPS từ 241,58 lên 268,83 (11,28%). Chi tiết món không cho thấy lợi ích ở mốc này: p95 là 6,30 ms ở Base và 6,33 ms ở DB; RPS là 479,59 và 477,78. Đây là so sánh Base/DB lịch sử theo các SHA khác nhau, chưa phải phép đo Final.

Ở batch cache `db-cache` SHA `02635a5…`, p95 danh mục cold/warm là 9,04/7,53 ms; chi tiết món là 4,94/4,35 ms. Các con số này thấp hơn Base trong bảng 6.2, nhưng batch đổi cả mốc mã nguồn và trạng thái cache; vì thế không thể quy toàn bộ chênh lệch cho cache. Batch cache-toggle `RATE=30` là so sánh bật/tắt có kiểm soát hơn: median p95 giảm lần lượt 71,7% (toàn menu), 61,2% (danh mục), 28,3% (chi tiết), cả sáu lượt không có HTTP error hay dropped iteration. Thiếu SHA và metadata môi trường nên kết quả không xác định được phiên bản Final.

Chưa có số T1 trên Final để kết luận mức cải thiện hiệu năng đọc của bản cuối so với Base. Cấu hình T1 cũng chỉ đo hai endpoint riêng; không đo endpoint toàn menu, checkout dưới tải, hay tải đồng thời nhiều loại request. Pha 1 mixed workload có p95 8,55 giây nhưng dùng workload khác nên không so trực tiếp với T1.

### 7.2. Tính đúng đắn giao dịch

Maven suite trên code Final theo xác nhận của nhóm đạt 128/128 test, không failure/error/skip; có Testcontainers MySQL 8.4.13. Tài liệu test nêu các ca tranh món cuối, checkout đua add-to-cart, double checkout, checkout đua hủy, idempotency replay/từ chối payload khác và cache invalidation. Đây là bằng chứng kiểm thử chức năng trên Final, không phải benchmark tải và Surefire không ghi SHA.

Các batch tải giao dịch có artifact cụ thể đều là mốc lịch sử: A/B checkout commit `abfc0d9` cho thấy control tắt gặp deadlock, lỗi 5xx và sai lệch tồn kho; control bật đạt invariant đã audit trong sáu lượt nhưng một số latency đuôi tăng. Batch `db-cache-concurrency` SHA `02635a5…` ghi nhận 10 đơn hợp lệ trên 50 customer mỗi lượt, không có HTTP error và audit không thấy đơn trùng/thiếu item/snapshot sai. `environment.txt` của batch này không ghi giá trị cờ concurrency. Những kết quả đó không thay thế phép đo trên Final.

### 7.3. Đánh đổi và khả năng áp dụng

Cache đọc thực đơn có TTL 5 phút và giới hạn 1.000 entry trên từng backend instance; số đo bật/tắt cho thấy p95 thấp hơn trong workload lặp lại đã thử. Chưa có bằng chứng về hit ratio, hành vi khi nhiều backend instance, hoặc hiệu quả với lưu lượng và phân bố key khác.

Concurrency control bảo vệ invariant bằng khóa và cập nhật tồn kho có điều kiện; A/B lịch sử ghi nhận chi phí latency đuôi ở một số cấu hình. Không có T1 giao dịch Final để định lượng chi phí đó trên bản cuối. Kết luận phù hợp với bằng chứng hiện có là: bộ test Final đạt, còn mức cải thiện hiệu năng Final so với Base chưa được xác nhận bằng benchmark T1.

## 8. Dữ liệu còn thiếu và việc cần làm

Code đã chốt và bộ test Final đã chạy theo xác nhận của nhóm. Để kết luận bằng benchmark rằng hiệu năng Final tốt hơn Base, còn thiếu sáu lượt T1 và metadata/raw artifact tương ứng. Các mục race là phép đo bổ sung nếu nhóm muốn báo cáo benchmark giao dịch trên Final; chúng không phải điều kiện để khẳng định kết quả 128 test.

| Ưu tiên | Hạng mục còn thiếu | Cần bổ sung chính xác | Nguồn / điều kiện hoàn tất |
|---|---|---|---|
| 1 | Sáu lượt T1 trên Final SHA `8e27268c2ca49f76d2b2cb2f14199d8852bc7590` | Cho từng endpoint × 3 lượt: số request, p50/p95/p99 (ms), RPS, HTTP failure rate/count, checks pass/fail, dropped iterations; validity/health trước-sau. | Raw k6 CSV/JSON, log, manifest; giữ nguyên workload từng endpoint, 50 VU, pacing 0,1 s, warm-up 2 phút, đo 5 phút. Không thay bằng T2 RATE=30. |
| 2 | Môi trường và provenance của sáu lượt Final | JAR SHA-256, runner/script SHA-256, Java và k6 version, `SELECT VERSION()` MySQL, 4-vCPU/RAM thực tế, JVM flags, Hikari/Tomcat, cache flag; food count/ACTIVE count, seed SHA-256, foods SQL SHA-256, schema SHA-256; timestamp/session và đường dẫn artifact truy cập được. | Ghi trong manifest từng lượt. Mốc lịch sử ghi Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0`, 4 vCPU, khoảng 31,34–31,35 GiB RAM, 6.000/5.399 món; cần xác nhận lại trên Final, không tự chép các giá trị này sang batch mới. |
| 3 | CPU/RSS và tính hợp lệ của Final T1 | Java, MySQL, k6: CPU avg/peak và RSS avg/peak; host CPU avg/peak và RAM avg/peak; lỗi backend, restart/OOM nếu có. | Thu từ monitor/log nếu có. Không bắt buộc kết luận CPU/RAM nếu runner không thu được, nhưng phải ghi “không đo” thay vì để trống. Base summary có các số CPU/RSS; không có raw Base trong workspace. |
| Bổ sung | Nhiều request add cùng customer/food trên Final | Số lượt mỗi mode; request thành công/thất bại, HTTP status/SQLState, deadlock/5xx; số cart row và tổng quantity sau lượt; rollback/partial write. | Chỉ chạy nếu cần benchmark race trên Final. Dùng cùng app/schema/fixture ở cả `false` và `true`, chỉ đổi cờ. Mode bật, 20 request add quantity 1 được chấp nhận phải cho 1 cart row, quantity 20. Lưu request, backend log và audit DB. |
| Bổ sung | Add-to-cart đua checkout trên cùng customer trên Final | Số lượt mỗi mode; request/status/SQLState/deadlock/5xx; order quantity, cart quantity và stock trước-sau; rollback/partial write. | Chỉ chạy nếu cần benchmark race trên Final. Dùng cùng fixture có 1 unit trong giỏ và stock dư. Kết quả mode bật phải khớp thứ tự tuần tự: add trước → order 2, cart rỗng, stock −2; checkout trước → order 1, cart còn 1, stock −1. Lưu audit DB. |
| Bàn giao | Lưu bằng chứng Maven suite | Đưa Surefire XML/text hiện có vào artifact nhóm; ghi nhận source Final theo xác nhận của nhóm và chú thích rằng log không chứa SHA. | Log cục bộ ngày 08/12/2026 15:28 ghi 128 test, 0 failure/error/skipped, MySQL container 8.4.13. Theo xác nhận của nhóm suite chạy trên code Final; không cần chạy lại nếu code không đổi. |
| Báo cáo | Thông tin hành chính | Môn/lớp, tên và vai trò thành viên, giảng viên, ngày nộp, nhánh/SHA chốt, môi trường demo. | Điền mục “Thông tin báo cáo”; SHA Final nêu ở mục 6.6. |

**Giới hạn cần giữ trong kết luận:** Base T1 chạy ngày 02/12/2026, Final sẽ chạy ở batch/session khác; raw Base và hash runner theo từng lượt không có trong workspace. So sánh chỉ là đối chiếu theo cấu hình đã ghi, không phải cặp đo đồng thời. Cache-toggle ZIP thiếu source SHA, MySQL version và metadata Kaggle; checkout A/B lịch sử dùng commit `abfc0d9`/MySQL `8.0.46`; batch `db-cache-concurrency` dùng SHA `02635a…` và không ghi giá trị cờ concurrency trong `environment.txt`. Không gán các kết quả này cho Final.

## 9. Kế hoạch demo

### 9.1. Mục tiêu và chuẩn bị

- Mục tiêu: cho thấy thay đổi DB, cache, tính đúng đắn checkout và cách nhóm xác minh bằng test/benchmark.
- Chuẩn bị môi trường demo riêng, database có thể reset, tài khoản theo đúng role và tồn kho đủ để chạy các ca; không dùng secret/token thật.
- Chốt source SHA, `docker compose config`, health check và bộ dữ liệu trước buổi demo.
- Mở sẵn sơ đồ kiến trúc, OpenAPI, EXPLAIN trước/sau, kết quả benchmark và Maven test report.
- Nếu benchmark Kaggle không thể chạy trực tiếp, trình bày artifact đã lưu; không chạy tải nặng trong phần demo trực tiếp.

### 9.2. Kịch bản 15 phút

| Thời gian | Người dẫn | Nội dung | Bằng chứng / thao tác |
| --- | --- | --- | --- |
| 0:00–1:00 | Thành viên 1 | Bài toán Pha 1 và mục tiêu Pha 2 | Tóm tắt baseline và tiêu chí nghiệm thu |
| 1:00–4:00 | Thành viên 1 | Tối ưu DB | Sơ đồ schema; EXPLAIN `base` so với `db`; nêu giới hạn phép đo |
| 4:00–6:00 | Thành viên 3 | Cache thực đơn | Đọc danh sách/chi tiết; giải thích TTL, giới hạn, invalidation; mở bảng cache bật/tắt |
| 6:00–11:00 | Thành viên 2 | Checkout và idempotency | Tạo giỏ/đơn; gửi lại cùng key/payload; thử cùng key payload khác; hủy lặp và đối chiếu tồn kho |
| 11:00–13:00 | Thành viên 2 | Kiểm soát đồng thời | Trình bày A/B correctness, deadlock lịch sử ở thao tác thêm giỏ và test hiện có; phân biệt benchmark cũ với code hiện tại |
| 13:00–15:00 | Cả nhóm | Test, benchmark, giới hạn và kết luận | Maven test report, bảng môi trường/commit, phần còn thiếu và câu hỏi |

### 9.3. Các bước demo trực tiếp

1. Mở `/v3/api-docs` hoặc Swagger UI và xác nhận endpoint/hợp đồng cần trình diễn.
2. Gọi API thực đơn, sau đó chỉ ra cấu hình cache và số liệu cùng endpoint trong artifact; không suy luận cache hit ratio nếu không có metric hit/miss.
3. Dùng tài khoản customer thử nghiệm để thêm món và tạo checkout với một key demo duy nhất.
4. Gửi lại request cùng user/key/payload; đối chiếu response/order ID và tồn kho để chứng minh replay.
5. Gửi cùng key với payload khác; xác nhận `409 IDEMPOTENCY_KEY_REUSED` và đối chiếu order, stock, cart không đổi.
6. Hủy đơn một lần rồi gửi yêu cầu hủy lặp; xác nhận trả đơn đã lưu và tồn kho chỉ hoàn một lần.
7. Mở test report và kết quả A/B để chỉ ra những gì đã được đo, source SHA/MySQL của từng mốc và các giới hạn.

### 9.4. Phương án dự phòng

Nếu Docker/API không sẵn sàng, dùng ảnh chụp màn hình hoặc log đã lưu, EXPLAIN text, A/B reports và Maven Surefire output. Ghi rõ thao tác nào là demo trực tiếp và thao tác nào là phát lại bằng chứng.

## 10. Kết luận và hướng phát triển

Theo xác nhận của nhóm, code đã chốt; Maven suite chạy trên code Final đạt 128 test, không failure/error/skip. Kết quả này hỗ trợ kết luận về các hành vi được kiểm thử, nhưng log không ghi SHA và không đo hiệu năng.

Benchmark hiện có cho thấy cải thiện ở một số phép đo lịch sử: DB giảm p95 truy vấn danh mục trong workload T1; cache bật/tắt giảm p95 trên ba endpoint ở `RATE=30`; checkout A/B cho thấy concurrency control cải thiện các invariant được audit so với mode tắt trong batch cũ, kèm đánh đổi latency đuôi. Các artifact này thuộc SHA/môi trường/workload đã ghi ở từng mục và không đại diện cho hiệu năng code Final.

Vì vậy, hiện chưa đủ số liệu để khẳng định bằng benchmark rằng hiệu năng đọc của Final tốt hơn Pha 1. Hạng mục đo còn thiếu để đưa ra kết luận so sánh là sáu lượt T1 Final (hai endpoint, ba lượt mỗi endpoint) cùng manifest và raw artifact như mục 8. Các race benchmark mục tiêu ở mục 6.7 chỉ cần bổ sung nếu nhóm muốn báo cáo kết quả tải/audit race trên Final; Maven suite hiện có không thay cho các phép đo tải này.

## 11. Danh mục artifact đính kèm

- [README dự án](README.md)
- [Kế hoạch Pha 2](docs/plan-final.md)
- [Báo cáo benchmark Kaggle](kaggle/results/phase2/bao-cao-ket-qua.md)
- [README raw benchmark](kaggle/results/phase2/raw/README.md)
- [DB/EXPLAIN](team/member-1-db/docs/phan-tich-loi-db-va-explain.md)
- [Cache](team/member-3-cache/docs/menu-cache.md)
- [Checkout/idempotency](team/member-2-checkout/docs/phase2/checkout-design.md)
- [A/B checkout Kaggle](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md)
- [A/B checkout cloud](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/README.md)
- [Ma trận benchmark](kaggle/benchmark/benchmark.yaml)
