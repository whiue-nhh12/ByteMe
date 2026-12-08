# Báo cáo tổng kết Pha 2 — ByteMe

> **Tài liệu khung.** Các mục trong ngoặc vuông là chỗ cần điền hoặc xác nhận khi chốt báo cáo. Số liệu chi tiết và log gốc được dẫn từ artifact của nhóm để tránh chép lại thiếu nhất quán.

## Thông tin báo cáo

- Môn học / lớp: `[điền]`
- Nhóm / thành viên: `[điền tên và vai trò của thành viên 1, 2, 3]`
- Giảng viên: `[điền]`
- Ngày chốt báo cáo: `[điền]`
- Nhánh và SHA source được dùng làm bản cuối: `[chốt SHA đầy đủ trước khi nộp]`
- Môi trường demo: `[máy, Java, Docker, MySQL, phiên bản ứng dụng]`

## 1. Tóm tắt

Nêu ngắn gọn bài toán Pha 2, ba hướng cải tiến của nhóm, kết quả chính, bằng chứng correctness, kết quả hiệu năng và các giới hạn còn lại.

- Vấn đề cần giải quyết: `[điền]`
- Các thay đổi đã tích hợp: tối ưu DB, cache thực đơn, kiểm soát checkout/hủy đơn và idempotency.
- Kết quả nổi bật: `[điền sau khi chốt các benchmark có thể so sánh trực tiếp]`
- Giới hạn quan trọng: các benchmark được chạy ở nhiều workload, commit và phiên bản MySQL khác nhau; không gộp chúng thành một phép so sánh duy nhất.

## 2. Phạm vi và hệ thống

### 2.1. Phạm vi Pha 2

Mô tả phần giữ nguyên từ Pha 1, phần được tối ưu trong Pha 2 và các tính năng không thuộc phạm vi. Nêu rõ ứng dụng chạy một backend instance với MySQL; cache Caffeine là cache trong bộ nhớ của backend.

### 2.2. Kiến trúc và luồng chính

Trình bày các tầng controller, service, repository, entity và database; luồng đọc thực đơn, thêm món vào giỏ, checkout, retry và hủy đơn.

Nguồn: [sơ đồ kiến trúc](docs/architecture-single-restaurant.md), [thiết kế database](docs/database-design.md), [use case UC01–UC18](docs/Project%20KTPM.md).

### 2.3. Môi trường và cấu hình chuẩn

Ghi SHA source, Java/Spring Boot, MySQL thực tế, charset/collation, isolation, engine, timezone, Hikari, JVM/Tomcat, phần cứng, dataset và công cụ tải cho **từng** lượt đo.

Cấu hình hiện hành trong repo: MySQL `8.4.13` cho local/Testcontainers; Kaggle dùng MySQL 8.4 LTS và ghi phiên bản patch thực tế; InnoDB, `utf8mb4`/`utf8mb4_0900_as_ci`, `REPEATABLE-READ`, UTC và Hikari 50. Các số liệu cũ phải giữ nguyên môi trường đã đo, gồm checkout A/B trên MySQL `8.0.46`.

Nguồn: [cấu hình database](docs/database-design.md), [cấu hình benchmark](kaggle/benchmark/benchmark.yaml), [kế hoạch chạy Kaggle](docs/benchmark/ke-hoach-thuc-hien.md).

## 3. Vấn đề ở Pha 1 và mục tiêu cải tiến

Lập bảng nối mỗi vấn đề với thay đổi, tiêu chí đạt và artifact chứng minh.

| Vấn đề | Thay đổi Pha 2 | Tiêu chí / bằng chứng |
| --- | --- | --- |
| Truy vấn thực đơn và danh sách đơn đọc nhiều dữ liệu hoặc sắp xếp dư thừa | Index, truy vấn có điều kiện, DTO projection, hai bước lấy đơn và item | `EXPLAIN`, correctness API, latency và tài nguyên |
| Đọc thực đơn lặp lại tạo tải DB | Caffeine cho danh sách và chi tiết món, có giới hạn, TTL, invalidation | So sánh cache bật/tắt; kiểm tra invalidation và dữ liệu checkout không lấy từ cache |
| Checkout đồng thời có thể gây sai tồn kho, double checkout, hoàn kho trùng hoặc deadlock | Cập nhật tồn kho có điều kiện, thứ tự khóa, kiểm soát giỏ/đơn và rollback | A/B correctness, integration test và audit DB |
| Client retry sau khi mất response có thể gửi lại ý định đặt hàng | `Idempotency-Key` tùy chọn, lưu fingerprint và response | Replay cùng payload, từ chối payload khác, không ghi trùng |

Nguồn baseline: [báo cáo tải Pha 1](team/member-1-db/results/phase1-baseline/README.md), [phân tích DB và EXPLAIN](team/member-1-db/docs/phan-tich-loi-db-va-explain.md), [khảo sát checkout trước cải tiến](team/member-2-checkout/docs/phase2/checkout-before.md).

## 4. Các cải tiến đã triển khai

### 4.1. Thành viên 1 — Truy vấn và schema database

Mô tả vấn đề của từng truy vấn, thay đổi index/schema, DTO projection, tách nhánh truy vấn có/không có filter, cách lấy danh sách đơn và xử lý N+1. Nêu rõ thay đổi nào đã đo, thay đổi nào mới có EXPLAIN hoặc phân tích thiết kế.

- Kết quả EXPLAIN trước/sau cho `foods`: [base](team/member-1-db/results/phase2/explain/base/explain-foods.txt), [db](team/member-1-db/results/phase2/explain/db/explain-foods.txt), [db-cache](team/member-1-db/results/phase2/explain/db-cache/explain-foods.txt).
- Kết quả EXPLAIN trước/sau cho `orders`: [base](team/member-1-db/results/phase2/explain/base/explain-orders.txt), [db](team/member-1-db/results/phase2/explain/db/explain-orders.txt), [db-cache](team/member-1-db/results/phase2/explain/db-cache/explain-orders.txt).
- Đối chiếu API/dữ liệu: các file `foods-correctness-*.json` trong từng thư mục EXPLAIN.
- Phân tích và giới hạn: [phân tích lỗi DB và EXPLAIN](team/member-1-db/docs/phan-tich-loi-db-va-explain.md); [EXPLAIN local](team/member-1-db/results/phase2/local-explain/bao-cao-explain-local.md).

Thông tin cần đưa vào phần kết quả: `[index/query nào thay đổi]`, `[plan trước/sau]`, `[số dòng/rows examined nếu có]`, `[ảnh hưởng API đo được]`. Không gán toàn bộ mức tăng hiệu năng cho DB nếu benchmark không tách riêng được tác động đó.

### 4.2. Thành viên 3 — Cache thực đơn

Mô tả cache `active-foods` và `active-food-details`, key, TTL, giới hạn entry, cờ bật/tắt, invalidation sau ghi và nguyên tắc checkout luôn đọc giá/trạng thái/tồn kho từ DB.

- Thiết kế, luồng invalidation và test: [menu-cache.md](team/member-3-cache/docs/menu-cache.md).
- So sánh cache bật/tắt ở `RATE=30`: [phân tích benchmark](team/member-3-cache/benchmark/cache-toggle/benchmark-analysis.md), [raw ZIP](team/member-3-cache/benchmark/cache-toggle/benchmark-results.zip), [script tải](team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js).
- Benchmark cache `base`/`db`/`db-cache`: [báo cáo tổng hợp](kaggle/results/phase2/bao-cao-ket-qua.md), [biểu đồ P95](kaggle/results/phase2/read-p95-comparison.svg), [bảng run](kaggle/results/phase2/run-summary-template.csv).

Thông tin cần đưa vào: `[workload, RATE/VU, thời lượng, số lượt, p50/p95/p99, throughput, lỗi/dropped iterations, cache lạnh/ấm]`. Ghi rõ ZIP cache bật/tắt chưa lưu source SHA, phiên bản MySQL, cấu hình Kaggle và đầy đủ dataset; không gán môi trường của benchmark khác cho ZIP này. Cặp Base–source cuối ở `RATE=30` hiện chưa có raw artifact.

### 4.3. Thành viên 2 — Checkout, hủy đơn và idempotency

Mô tả giao dịch checkout, cập nhật tồn kho có điều kiện, thứ tự xử lý/khóa, rollback, hủy lặp, phạm vi của Idempotency-Key và kết quả replay.

- Thiết kế và hành vi hiện tại: [checkout-design.md](team/member-2-checkout/docs/phase2/checkout-design.md).
- Hợp đồng và cách lưu/replay: [checkout-idempotency.md](team/member-2-checkout/docs/phase2/checkout-idempotency.md).
- OpenAPI hiện hành: [openapi.yaml](src/main/resources/static/openapi.yaml).
- Test tích hợp: [OrderIntegrationTest.java](src/test/java/org/example/OrderIntegrationTest.java); test unit/service và web được liệt kê trong các tài liệu checkout.

Điền ma trận theo tình huống: `[không gửi key]`, `[key sai định dạng]`, `[retry cùng user/key/payload]`, `[cùng key khác payload]`, `[khác user]`, `[hủy lặp]`, `[rollback sau lỗi]`; kèm HTTP status, mã lỗi và trạng thái order/stock/cart.

#### Deadlock hiếm ở `POST /api/cart/items`

Ghi riêng hai lần `409 CONCURRENT_UPDATE` trong benchmark lịch sử, MySQL error `1213`, SQLState `40001`, rollback transaction, dữ liệu audit cuối lượt và giới hạn vì không có request-level audit/deadlock graph. Mô tả thay đổi khóa món trước khi ghi `cart_items`, test tích hợp hiện có và việc chưa có A/B mới cho source chứa thay đổi này. Không kết luận hai lỗi đã làm sai tồn kho hoặc mọi thao tác ghi đều không deadlock.

Nguồn: [README A/B Kaggle và log deadlock](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md), [test thêm giỏ đồng thời với checkout](src/test/java/org/example/OrderIntegrationTest.java), [thiết kế checkout](team/member-2-checkout/docs/phase2/checkout-design.md).

## 5. Kiểm thử và bằng chứng correctness

### 5.1. Maven suite

- Lệnh: `./mvnw test` hoặc `./mvnw.cmd test`.
- Kết quả gần nhất: `[ghi số test, failures/errors/skipped, ngày, SHA hoặc trạng thái working tree, Java và MySQL]`.
- Lần chạy ngày 08/12/2026 trên working tree hiện tại đã đạt 128 test, 0 failure, 0 error, 0 skipped với Testcontainers MySQL 8.4.13; khi chốt báo cáo cần xác nhận SHA của source và lưu lại log Surefire.
- Nguồn test: [README kiểm thử](README.md), [plan-final.md](docs/plan-final.md), [Testcontainers checkout](src/test/java/org/example/OrderIntegrationTest.java), [test schema](src/test/java/org/example/DatabaseDesignTests.java), [test auth](src/test/java/org/example/AuthIntegrationTest.java).

### 5.2. Kiểm thử API và kiểm tra kiến trúc

Điền lệnh chạy, môi trường, số ca pass/fail, phiên bản source và log. Dẫn tới [script API](scripts/test-endpoints.py), [ArchitectureTest.java](src/test/java/org/example/ArchitectureTest.java), [DatabaseDesignTests.java](src/test/java/org/example/DatabaseDesignTests.java) và OpenAPI.

### 5.3. Ma trận correctness checkout/cache

Tóm tắt các ca cạnh tranh mua món cuối, cùng giỏ checkout hai lần, retry cùng key, key khác payload, hủy lặp/đồng thời, rollback, invalidation cache và checkout khi cache tồn kho cũ. Không chỉ ghi “test pass”; nêu invariant được kiểm tra và dữ liệu xác minh.

Nguồn test bổ sung: [menu-cache.md](team/member-3-cache/docs/menu-cache.md), [OrderIntegrationTest.java](src/test/java/org/example/OrderIntegrationTest.java), [OrderServiceTest.java](src/test/java/org/example/OrderServiceTest.java), [OrderWebTest.java](src/test/java/org/example/OrderWebTest.java).

## 6. Benchmark và kết quả đo

Mỗi mục benchmark phải ghi source SHA/JAR, MySQL thực tế, Java/k6, cấu hình máy, dataset/hash, workload, số lần lặp, cách reset DB và vị trí raw data. Chỉ so sánh các lượt có cùng điều kiện; tách rõ correctness khỏi hiệu năng.

### 6.1. Baseline tải Pha 1

Điền workload thực tế và giải thích giới hạn baseline, đặc biệt nếu endpoint đăng nhập/BCrypt chiếm CPU hoặc workload hỗn hợp không đại diện riêng cho đọc thực đơn.

Nguồn: [README baseline](team/member-1-db/results/phase1-baseline/README.md), [k6 summary](team/member-1-db/results/phase1-baseline/k6-summary.txt), [biểu đồ](team/member-1-db/results/phase1-baseline/load_test_report.png).

### 6.2. Kaggle `base` → `db` → `db-cache`

Trình bày riêng `GET /api/foods?categoryId=1` và `GET /api/foods/1`; điền số liệu từng lượt và trung vị, latency p50/p95/p99, RPS, HTTP errors, dropped iterations, CPU/RAM nếu artifact có. Cấu hình đã ghi trong báo cáo: 50 VU, pacing 100 ms, các lượt đọc riêng; MySQL 8.4.13, dataset 6.000 món. Ghi SHA khác nhau của từng mốc, không xem `db-cache` là source cuối vì cache-fill/invalidation đã thay đổi.

Nguồn: [báo cáo phase 2](kaggle/results/phase2/bao-cao-ket-qua.md), [summary CSV](kaggle/results/phase2/run-summary-template.csv), [EXPLAIN](team/member-1-db/results/phase2/explain), [raw artifact và đường dẫn lưu](kaggle/results/phase2/raw/README.md).

### 6.3. Cache bật/tắt — `RATE=30`

Điền latency từng endpoint và từng lượt, median p95, HTTP errors, dropped iterations, workload 40% toàn menu / 30% danh mục / 30% chi tiết, thời lượng và điều kiện warmup. Nêu metadata thiếu trong ZIP: source SHA, MySQL version, Kaggle runtime, CPU/RAM và dataset đầy đủ. Không gộp kết quả này với workload 50 VU/pacing 100 ms.

Nguồn: [phân tích cache bật/tắt](team/member-3-cache/benchmark/cache-toggle/benchmark-analysis.md), [ZIP raw](team/member-3-cache/benchmark/cache-toggle/benchmark-results.zip), [quy trình đề xuất chạy lại có metadata](team/member-3-cache/benchmark/cache-toggle/am.md).

### 6.4. Checkout A/B — Kaggle CPU

Trình bày riêng giỏ một món và hai món; A tắt, B bật concurrency control; điền đơn tạo, lỗi theo mã, deadlock, tồn kho đầu/cuối, oversell, stock drift, hoàn kho trùng, đơn trùng, p50/p95/p99 và RPS. Ghi rõ kết quả đo trên commit `abfc0d9`, MySQL `8.0.46`, Kaggle CPU theo README; đây không phải hiệu năng của source cuối hoặc MySQL 8.4.13.

Nguồn tổng hợp: [README A/B Kaggle](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/README.md). Raw từng lượt: [1 món](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item) và [2 món](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/2items). Log hai deadlock cart: [run 1](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item/run1/server-B.log), [run 3](team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/1item/run3/server-B.log).

### 6.5. Checkout A/B — cloud 2 vCPU

Chỉ dùng như lượt kiểm chứng correctness/chạy thử harness. Trình bày riêng oversell và các invariant; không đưa latency/RPS vào bảng so sánh Kaggle vì máy khác (2 vCPU, MySQL 8.0.46).

Nguồn: [README cloud](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/README.md), báo cáo [1 món](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/1item/ab-report.md), [2 món](team/member-2-checkout/results/phase2-checkout-ab/cloud-2vcpu/2items/ab-report.md).

### 6.6. Base — source cuối ở `RATE=30` (còn thiếu)

Để trống đến khi nhóm chốt SHA source cuối và chạy cặp Base/source cuối trên cùng Kaggle, MySQL, dataset, workload và thời lượng; tối thiểu ba lượt mỗi bên cho từng endpoint. Lưu raw CSV/JSON, manifest, SHA, phiên bản MySQL thực tế và kết quả correctness. Không dùng kết quả cũ khác workload thay thế.

Hướng dẫn: [phạm vi benchmark sau merge](docs/benchmark/kaggle-sau-khi-merge.md), [kế hoạch benchmark](docs/benchmark/ke-hoach-thuc-hien.md), [raw artifact cần lưu](kaggle/results/phase2/raw/README.md), [cấu hình benchmark](kaggle/benchmark/benchmark.yaml).

## 7. Phân tích tổng hợp

### 7.1. Hiệu năng đọc

So sánh từng endpoint trong cùng workload; nêu latency, throughput, errors, dropped iterations và mức sử dụng tài nguyên khi có đủ số liệu. Tách tác động DB khỏi cache nếu thiết kế benchmark cho phép.

### 7.2. Tính đúng đắn giao dịch

Tổng hợp oversell, stock drift, đơn trùng, replay, rollback, hủy lặp và deadlock theo đúng artifact. Nêu giới hạn của các log/audit.

### 7.3. Đánh đổi và khả năng áp dụng

Trình bày chi phí khóa/độ trễ đuôi của concurrency control, lợi ích cache ở workload lặp lại, giới hạn một backend instance và các vấn đề chưa được đo.

## 8. Giới hạn và việc cần hoàn tất

- Cặp benchmark Base–source cuối ở `RATE=30` chưa có artifact.
- Cache toggle ZIP thiếu metadata môi trường và source SHA; ghi đây là giới hạn, không suy diễn giá trị còn thiếu.
- Checkout A/B Kaggle hiện có thuộc commit `abfc0d9`/MySQL `8.0.46`; không đại diện cho performance source cuối hoặc MySQL 8.4.13.
- Deadlock `POST /api/cart/items` được quan sát hai lần ở lượt cũ; code hiện có khóa món trước khi ghi và test tích hợp đã chạy. Benchmark A/B sau thay đổi này chưa có.
- Raw Kaggle artifacts ở một số mốc nằm ngoài repo; điền đường dẫn chia sẻ chung và quyền truy cập trước khi nộp.
- `[bổ sung giới hạn dữ liệu, tải, phần cứng và phạm vi kiểm thử khác]`.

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

Tóm tắt tiêu chí nào đã đạt bằng test hoặc benchmark, phần nào mới có bằng chứng lịch sử, phần nào chưa đo. Đề xuất bước tiếp theo theo mức ưu tiên, chi phí và dữ liệu cần bổ sung.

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
