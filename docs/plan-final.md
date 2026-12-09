# Kế hoạch công việc Pha 2 — ByteMe

Tối ưu hiệu năng đọc thực đơn và bảo đảm tính đúng đắn của checkout, hủy đơn và benchmark trên Kaggle CPU.

## 1. Mục tiêu, phạm vi và thuộc tính chất lượng

Pha 2 cải tiến hệ thống ByteMe (Java 21, Spring Boot 3.5.16, MySQL 8.x, kiến trúc phân tầng kiểm tra bằng ArchUnit) dựa trên hai lỗ hổng đã được ghi nhận ở Pha 1 (docs/architecture-single-restaurant.md, docs/database-design.md, team/member-1-db/results/phase1-baseline/).

## Công nghệ và kết quả đã có

### Công nghệ thống nhất theo dự án đã triển khai

- Ngôn ngữ/phiên bản biên dịch: Java 21; môi trường kiểm chứng hiện có dùng OpenJDK 21.0.13.1. Maven Wrapper 3.3.4 gọi Apache Maven 3.9.11; Maven Compiler Plugin 3.14.1; Spring Boot 3.5.16. Không nâng phiên bản chỉ để đồng nhất tài liệu nếu không có vấn đề tương thích.
- Cấu hình hiện hành: MySQL 8.4 LTS (local/Testcontainers pin `8.4.13`), InnoDB, `utf8mb4`/`utf8mb4_0900_as_ci`, `REPEATABLE-READ`, session timezone UTC và Hikari tối đa 50 kết nối. Các benchmark cũ giữ nguyên môi trường đã đo: Kaggle `base`/`db`/`db-cache` ghi MySQL 8.4.13; checkout A/B ngày 02/12/2026 dùng MySQL 8.0.46; benchmark cache `RATE=30` không lưu phiên bản MySQL.
- Máy Kaggle của ba mốc `base`/`db`/`db-cache`: CPU, 4 vCPU, khoảng 31.34–31.39 GiB RAM. Các lượt này dùng 50 VU và pacing 100 ms. Benchmark cache bật/tắt riêng dùng `RATE=30` theo hồ sơ; phần metadata môi trường của artifact đó chưa đủ để xác minh Kaggle, CPU/RAM hay commit. Không gộp hai bộ benchmark thành cùng workload.
- Cache: Caffeine in-process trên một backend instance. Kiểm thử hồi quy dùng Maven Wrapper và MySQL 8.4.13 qua Testcontainers.

### Kết quả đã ghi nhận

- **Đã triển khai:** tối ưu truy vấn/schema DB, cache thực đơn, kiểm soát checkout/hủy đơn và Idempotency-Key; các ca chính có integration test. Lần chạy `./mvnw.cmd test` gần nhất trên working tree hiện tại (08/12/2026, Testcontainers MySQL 8.4.13) đạt 128 test, 0 failure, 0 error, 0 skipped.
- **Benchmark cache bật/tắt:** 3 lượt mỗi cấu hình ở `RATE=30`, workload gồm 40% toàn menu, 30% danh mục và 30% chi tiết. Sáu lượt không có HTTP lỗi hoặc dropped iteration; median P95 giảm lần lượt 71,7%, 61,2% và 28,3%. ZIP có raw observations nhưng không ghi commit, MySQL, Kaggle hay CPU/RAM.
- **Benchmark Kaggle `base`/`db`/`db-cache`:** 3 lượt cho mỗi endpoint, 50 VU/pacing 100 ms, MySQL 8.4.13; riêng `db-cache` có 3 lượt cache lạnh và 3 lượt cache ấm. Mốc này chạy trên SHA `02635a5`; cơ chế cache-fill/invalidation đã thay đổi trong source hiện tại. Đây không phải benchmark source cuối hoặc benchmark `RATE=30`.
- **Checkout A/B:** có 3 lượt lặp cho từng cấu hình giỏ 1 món và 2 món trên commit `abfc0d9`, MySQL 8.0.46. Nhánh bật kiểm soát đạt các invariant correctness trong báo cáo; còn ghi nhận deadlock hiếm ở thao tác thêm món vào giỏ khi tranh chấp với checkout.
- **Còn thiếu theo phạm vi nghiệm thu rút gọn hiện được phân công:** ba lượt Final mới cho mỗi endpoint `GET /api/foods?categoryId=1` và `GET /api/foods/1`, dùng workload lịch sử 50 VU/pacing 100 ms, warm-up 2 phút, đo 5 phút. Ghép với ba lượt Base/endpoint đã có trong `run-summary-template.csv`; không đo lại Base nếu summary theo lượt đủ dùng. Hai batch khác thời điểm/session; raw Base và hash script gốc không có trong workspace nên phải công khai giới hạn này. Không thêm `GET /api/foods` toàn menu vì thiếu baseline tương ứng.
- `kaggle/results/phase2/bao-cao-ket-qua.md`, `team/member-3-cache/docs/menu-cache.md` và `kaggle/results/phase2/raw/README.md` ghi riêng từng bộ benchmark và metadata. Raw archive Kaggle được báo cáo ở `D:\Download1\...`; repository chưa có raw hoặc đường dẫn chia sẻ chung.

### Phạm vi nghiệm thu rút gọn phục vụ báo cáo/thuyết trình

Nhóm ưu tiên hoàn thành khoảng 70–80% phạm vi công việc ban đầu, tập trung chứng minh tác dụng của bản cuối so với Base Pha 1. Mục này điều chỉnh các nhiệm vụ benchmark, tiêu chí nghiệm thu và gói bàn giao bên dưới. Khi có khác biệt, phạm vi rút gọn này được ưu tiên; các phép đo chi tiết còn lại là tùy chọn, không chặn báo cáo/thuyết trình.

1. **Bằng chứng hiệu năng đọc Base → bản cuối:** giữ ba lượt Base mỗi endpoint đã có; chạy ba lượt Final cho từng endpoint có baseline trên cùng cấu hình workload đã ghi: 50 VU/pacing 100 ms, warm-up 2 phút, đo 5 phút. Dùng Java 21, MySQL 8.4.13 và dataset 6.000 món. Báo P50/P95/P99, RPS, HTTP error, drops, CPU/RAM nếu thu được; lưu raw CSV/JSON và metadata Final. Do Base và Final khác thời điểm/session, nêu rõ giới hạn; Base summary theo lượt có trong repo nhưng raw archive/script hash gốc không có trong workspace. Không đưa endpoint toàn menu vào so sánh nếu không có baseline.
2. **Bằng chứng correctness checkout/giỏ:** tái sử dụng Maven suite gần nhất (128 test đạt) nếu log xác nhận suite chạy trên Final sau thay đổi khóa giỏ; nếu không xác minh được SHA/thời điểm, chạy `./mvnw test` một lần trên Final và lưu kết quả. Chạy A/B mục tiêu trên Final cho nhiều add-to-cart cùng customer/food và add-to-cart đồng thời checkout cùng customer. Ghi request/status/SQLState/log/audit stock-cart-order. Không chạy lại toàn bộ tải checkout cũ. Benchmark A/B lịch sử thuộc commit `abfc0d9`/MySQL 8.0.46, không đại diện cho Final/MySQL 8.4.13.
3. **Báo cáo kết luận:** tổng hợp số đo Base–bản cuối, kết quả correctness, thay đổi đã làm, đánh đổi và giới hạn. Giữ đầy đủ các số liệu/raw metrics đã thu được trong phụ lục hoặc liên kết tới artifact gốc; không cần phát sinh metric phụ nếu không còn thời gian.

Các việc được chuyển sang **ngoài phạm vi nghiệm thu rút gọn**: benchmark riêng từng mốc DB và DB + Cache; đủ bốn giai đoạn trên cùng workload; cache lạnh riêng; sinh hàng trăm nghìn orders để khảo sát hiệu năng; tái chạy toàn bộ benchmark checkout chỉ để khớp commit cuối. Giữ T2/T3/EXPLAIN và cold/warm cũ như kết quả bổ sung với giới hạn đã ghi. Có thể đưa EXPLAIN/code vào phần mô tả kỹ thuật, nhưng không khẳng định riêng tối ưu DB tạo ra mức tăng hiệu năng nếu chưa đo tách biệt.

| Thuộc tính chất lượng | Vấn đề tồn đọng ở Pha 1 | Cải tiến Pha 2 | Cách chứng minh Trước / Sau trên Kaggle |

| --- | --- | --- | --- |

| Performance & Scalability (Hiệu năng API đọc) | Schema Pha 1 chưa có index tối ưu; mỗi request đọc thực đơn đều truy vấn MySQL. Benchmark Pha 1 gộp POST /api/auth/token (BCrypt) làm bão hòa CPU. | (1) Tối ưu truy vấn/chỉ mục MySQL dựa trên rà soát kỹ thuật. (2) Cache in-process Caffeine cho danh sách món và chi tiết món với TTL, giới hạn dung lượng, invalidation. | Bằng chứng chính: so sánh Base Pha 1 với bản cuối trên cùng workload đọc, máy, DB và dataset; báo cáo P50/P95/P99, RPS, lỗi và dropped iterations. Đo riêng từng mốc DB/cache, CPU/RAM là mở rộng. |

| Reliability & Data Consistency (Tính đúng đắn giao dịch) | Checkout đọc-rồi-ghi không khóa gây lost update (oversell); INSERT order_items lấy S-lock trước UPDATE foods (X-lock) dễ deadlock; double-checkout trên cùng giỏ; retry sau timeout tạo EMPTY_CART/đơn trùng; hủy đồng thời hoàn kho nhiều lần. | (3) Concurrency Control: cập nhật tồn kho nguyên tử có điều kiện + khóa giỏ hàng + chuyển trạng thái hủy đơn có điều kiện. (4) Idempotency-Key cho checkout (POST /api/orders) và quy tắc xử lý retry hủy đơn nhất quán. | Chạy A/B Checkout đồng thời trên cùng cấu hình DB + Cache (tắt vs bật kiểm soát đồng thời): số request thành công/lỗi, tổng đơn tạo ra, tồn kho đầu/cuối, oversell = 0, đơn trùng = 0, hoàn kho trùng = 0, tỷ lệ 409/deadlock, P95, RPS. |



Giới hạn phạm vi (Scope Guard)

•  Phạm vi vận hành là 1 backend instance + 1 MySQL. Chấp nhận MySQL 8.x như môi trường đã sử dụng; mỗi kết quả phải ghi phiên bản minor thực tế. Môi trường local/test chuẩn là 8.4.13; benchmark checkout đã lưu bằng chứng trên Kaggle/MySQL 8.0.46. Không so sánh trực tiếp số tuyệt đối giữa các phiên bản như thể cùng môi trường.

•  Không thêm Redis, Kafka/Message Queue, hay hệ thống giữ chỗ có thời hạn (reservation TTL) khi chưa có thống nhất của cả nhóm.

•  Không phá vỡ kiến trúc phân tầng Pha 1 (`ArchitectureTest.java`):

◦  Tầng service không được import org.springframework.web.., org.springframework.http.., jakarta.servlet.., org.springframework.data.., org.springframework.jdbc.., org.springframework.orm.., jakarta.persistence.., org.hibernate.., java.sql.. và không gọi thẳng các phương thức của JpaRepository (flush, saveAndFlush, ...).

◦  Mọi annotation HTTP (@RequestHeader) đặt ở controller; mọi truy vấn @Modifying / @Lock / xử lý persistence context đặt ở repository; cấu hình Caffeine cache đặt ở config/platform.

•  Cache chỉ phục vụ API đọc thực đơn. Luồng checkout luôn đọc giá/trạng thái/tồn kho và trừ kho trực tiếp trong transaction MySQL, tuyệt đối không lấy tồn kho từ cache.

2. Quy ước Kỹ thuật & Nghiệp vụ Thống nhất Trước khi Code

Các quyết định sau phải được chốt trong Tuần 1 và cập nhật vào README.md + openapi.yaml trước khi triển khai song song:

2.1. Quy tắc Tối ưu DB & Dữ liệu Benchmark

•  Chứng minh bằng `EXPLAIN`: Chỉ thêm chỉ mục hoặc sửa JPQL/SQL khi có đầu ra EXPLAIN (số dòng ước tính rows, kiểu truy cập type, Extra như Using filesort/Using temporary) và số đo xác nhận.

•  Dữ liệu benchmark: dùng bộ 6.000 foods đã có cho phép đo đọc Base–bản cuối và giữ `seed.sql` cho kiểm thử. Sinh 20.000–50.000 orders để kiểm tra EXPLAIN ở quy mô lớn là việc mở rộng, không thuộc điều kiện báo cáo rút gọn.

•  Lưu ý truy vấn tìm kiếm (`UC05`): FoodRepository.searchActive dùng LIKE '%keyword%' có escape !, %, _. B-tree index thông thường không tăng tốc wildcard đầu %; không thêm chỉ mục vô ích và giải thích rõ giới hạn này trong báo cáo. Tập trung workload đọc chính vào GET /api/foods?categoryId=... và GET /api/foods/{id}.

2.2. Quy tắc Cache Caffeine

•  Phạm vi cache:

◦  Danh sách món đang bán theo categoryId (bao gồm trường hợp categoryId = null / tất cả món nếu sử dụng, lưu ý giữ kích thước hợp lý khi test theo category).

◦  Chi tiết món đang bán theo foodId (GET /api/foods/{id}).

•  Cấu hình bắt buộc: Có TTL (ví dụ expireAfterWrite), giới hạn dung lượng (maximumSize), recordStats() để ghi nhận cache hit/miss, và cờ cấu hình bật/tắt (ví dụ thuộc tính cấu hình trong application.yml / biến môi trường) để chạy benchmark đối chiếu trên cùng một bản build JAR.

•  Invalidation bắt buộc (không ỷ lại TTL): Khi Admin thực hiện POST /api/foods, PUT /api/foods/{id}, hoặc DELETE /api/foods/{id} (kể cả ẩn món từ ACTIVE → INACTIVE hay mở bán lại), phải xóa/làm mới ngay toàn bộ cache danh sách món và cache chi tiết của foodId tương ứng. Thực hiện invalidation sau khi transaction DB cập nhật thành công (tránh ghi dữ liệu cũ ngược vào cache nếu transaction rollback).

2.3. Quy tắc Concurrency Control cho Checkout & Hủy đơn

1. Trừ kho nguyên tử có điều kiện (`FoodRepository` / `FoodService`):

◦  Thay cơ chế đọc-rồi-ghi bằng câu lệnh cập nhật nguyên tử có điều kiện ngay trong transaction: chỉ giảm stock_quantity = stock_quantity - :qty khi món tồn tại, status = 'ACTIVE' và stock_quantity >= :qty.

◦  Kiểm tra số dòng cập nhật (updatedRows == 1). Nếu updatedRows == 0, kiểm tra nguyên nhân để ném đúng mã lỗi nghiệp vụ theo spec (404 FOOD_NOT_FOUND, 409 FOOD_UNAVAILABLE, hoặc 409 INSUFFICIENT_STOCK) và rollback toàn bộ transaction.

◦  Thứ tự khóa chống deadlock: Trước khi gọi reserveStock, sắp xếp danh sách món trong giỏ theo `foodId` tăng dần. Việc chạy UPDATE foods theo thứ tự foodId trước khi INSERT order_items đảm bảo InnoDB lấy X-lock trực tiếp theo thứ tự cố định, triệt tiêu deadlock nâng cấp S-lock (FK) → X-lock của Pha 1.

◦  An toàn Persistence Context: Nếu cùng transaction có đọc lại entity sau @Modifying query, đảm bảo repository xử lý đồng bộ persistence context (flushAutomatically = true, clearAutomatically = true ở nơi phù hợp) để không làm đè giá trị cũ từ L1 cache.

2. Chống Double-Checkout trên cùng giỏ hàng:

◦  Hai request checkout khác Idempotency-Key (hoặc không có key) trên cùng một userId phải được tuần tự hóa ở mức hàng giỏ hàng (carts lock hoặc xóa có điều kiện cart_items trong transaction) để một giỏ chỉ tạo tối đa 1 đơn hàng, request đến sau nhận 400 EMPTY_CART.

3. Hủy đơn bằng chuyển trạng thái có điều kiện:

◦  Khi khách (DELETE /api/orders/{orderId}) hoặc nhân viên (PUT /api/orders/{orderId}/status sang CANCELLED) hủy đơn: khóa hàng đơn trong transaction, kiểm tra quyền và trạng thái hợp lệ, rồi cập nhật trạng thái và hoàn kho cùng transaction. Nếu bất kỳ bước nào lỗi, rollback cả hai.

◦  Hủy lặp sau khi đơn đã CANCELLED trả 200 cùng dữ liệu đơn đã lưu (sau khi kiểm tra quyền sở hữu); thao tác lặp không hoàn kho thêm lần nào. Request đồng thời được tuần tự hóa bằng khóa đơn và cùng trả kết quả CANCELLED.

2.4. Quy tắc Idempotency-Key cho Checkout (`POST /api/orders`)

•  Header: Idempotency-Key (chuẩn hóa độ dài/ký tự hợp lệ; quy ước rõ trong openapi.yaml là optional để giữ tương thích toàn bộ test Pha 1, hoặc cập nhật đồng bộ bộ test nếu bắt buộc).

•  Lưu trữ & Ràng buộc duy nhất: Tạo bảng lưu trữ khóa (ví dụ checkout_idempotency hoặc idempotency_records) với ràng buộc `UNIQUE (user_id, idempotency_key)`, lưu: request_hash (hash chuẩn hóa các trường tạo đơn trong CreateOrderRequest), trạng thái xử lý (IN_PROGRESS / COMPLETED hoặc lưu trực tiếp trong transaction tạo đơn), order_id / snapshot response_body (hoặc tái tạo OrderDto từ order_id đã lưu trong cùng transaction).

•  Quy tắc xử lý 4 tình huống:

1. Key mới: Khóa/chèn bản ghi key + thực hiện checkout (khóa giỏ, trừ kho, tạo Order/OrderItem, dọn giỏ, lưu order_id vào bản ghi idempotency) trong cùng 1 database transaction. Nếu checkout thất bại do lỗi nghiệp vụ (EMPTY_CART, INSUFFICIENT_STOCK, ...) hoặc lỗi hệ thống, transaction rollback toàn bộ (không để lại key treo hay đơn dở dang).

2. Retry cùng `user_id` + cùng `Idempotency-Key` + cùng `request_hash` (đã xong): Không tạo đơn mới, không trừ kho lại; trả về đúng kết quả OrderDto của đơn đã tạo (HTTP 201 hoặc 200 nhất quán theo đặc tả đã chốt).

3. Cùng `user_id` + cùng `Idempotency-Key` + khác `request_hash`: Từ chối rõ ràng bằng lỗi nghiệp vụ (ví dụ 409 IDEMPOTENCY_KEY_CONFLICT hoặc 422), tuyệt đối không tạo đơn và không thay đổi tồn kho.

4. Hai request cùng `user_id` + cùng `Idempotency-Key` đến đồng thời: Nhờ ràng buộc UNIQUE(user_id, idempotency_key), chỉ 1 request thắng quyền xử lý; request còn lại bắt DataIntegrityViolationException / xung đột khóa để trả 409 CONCURRENT_UPDATE (yêu cầu retry) hoặc đọc lại kết quả đã commit một cách an toàn — không được trả 500 INTERNAL_ERROR.

3. Phân công Nhiệm vụ & Đầu ra Theo Thành viên

Thành viên 1 — Baseline, Tối ưu DB (`EXPLAIN`) & Điều phối Benchmark Kaggle

•  Nhiệm vụ:

1. Dùng Final SHA đã chốt `8e27268c2ca49f76d2b2cb2f14199d8852bc7590`; chạy phía Final bằng Java 21, MySQL 8.4.13, dataset 6.000 món và workload lịch sử 50 VU/pacing 100 ms, warm-up 2 phút, đo 5 phút. Ghi chính xác DB, máy Kaggle, runner/hash và lệnh; không yêu cầu đo CPU/RAM.

2. Chạy 3 lượt cho mỗi endpoint có baseline (`GET /api/foods?categoryId=1`, `GET /api/foods/1`); giữ ba lượt Base đã ghi trong CSV. Thu thập raw data Final, P50/P95/P99, RPS, HTTP errors/drops. Không thêm toàn bộ menu.

3. Tóm tắt các truy vấn/schema đã thay đổi và dẫn chiếu EXPLAIN hiện có. EXPLAIN sau tối ưu, orders dataset lớn và phép đo tác động từng index là tùy chọn; không tuyên bố mức cải thiện riêng của DB khi chưa có số đo tách biệt.

4. Ghi nhận các thay đổi DB đã tích hợp và bảo đảm bộ test hiện có chạy đạt. Đo tách riêng mốc `DB` là tùy chọn, không phải điều kiện cho báo cáo rút gọn.

5. Điều phối so sánh Base lịch sử với Final mới theo endpoint/cấu hình. Ghi rõ các lượt khác session/thời điểm và thiếu raw/script hash Base; không mô tả chúng là cặp chạy cùng máy/phiên. Giữ benchmark cache bật/tắt làm bằng chứng bổ sung; không bắt buộc chạy lại đủ bốn mốc hay đo cache lạnh riêng.

•  Đầu ra bàn giao rút gọn: cấu hình/lệnh chạy Final; raw data các lượt Final; bảng Base–Final theo hai endpoint với P50/P95/P99, RPS và lỗi; metadata và giới hạn batch; danh sách ngắn thay đổi DB. EXPLAIN sau tối ưu là phần bổ sung, không chặn báo cáo rút gọn.

•  Tiêu chí hoàn thành rút gọn: chạy đủ ba lượt Final cho mỗi endpoint theo workload/cấu hình Base lịch sử, giữ Base summary theo lượt, lưu đủ artifact Final và công khai giới hạn khác session/thời điểm cùng thiếu raw/script hash Base. Không gọi đây là cặp đo cùng phiên. Không yêu cầu tái lập đủ các mốc trung gian.

Thành viên 2 — Concurrency Control Checkout, Idempotency-Key & Hủy đơn Có điều kiện

•  Nhiệm vụ:

1. Vẽ/rà soát luồng hiện tại (OrderService, FoodService, CartService, FoodRepository, CartRepository, OrderRepository); chỉ rõ các điểm race condition và nguyên nhân deadlock S→X của Pha 1.

2. Triển khai cập nhật tồn kho nguyên tử có điều kiện theo thứ tự foodId tăng dần, kết hợp khóa chống double-checkout cùng giỏ hàng; đảm bảo thiếu hàng hoặc lỗi lưu đơn rollback toàn bộ transaction.

3. Triển khai bảng + cơ chế Idempotency-Key cho POST /api/orders (ràng buộc UNIQUE, hash payload, xử lý retry & trùng request đồng thời) và đặt @RequestHeader tại OrderController đúng luật ArchUnit.

4. Triển khai hủy đơn bằng chuyển trạng thái có điều kiện (DELETE /api/orders/{orderId} và PUT /api/orders/{orderId}/status); chỉ hoàn kho khi chuyển trạng thái thành công.

5. Kiểm tra tác động của update trực tiếp lên JPA persistence context; với code đã chốt, chạy A/B có mục tiêu cho nhiều add-to-cart cùng customer/food và add-to-cart đồng thời checkout trên cùng customer. Không chạy lại toàn bộ checkout load benchmark.

•  Đầu ra bàn giao: Tài liệu thiết kế luồng khóa/idempotency/trạng thái; migration SQL (schema.sql) và mã nguồn đã pass ArchitectureTest; báo cáo A/B mục tiêu cho race giỏ (số request, status/SQLState, deadlock, rollback, audit tồn kho/giỏ/đơn).

•  Tiêu chí hoàn thành: oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, khác payload dùng lại key bị từ chối rõ ràng, lỗi giữa chừng rollback toàn bộ.

Thành viên 3 — Caffeine Cache, Bộ kiểm thử Tích hợp/Tranh chấp & Tổng hợp Báo cáo

•  Nhiệm vụ:

1. Thiết kế và triển khai Caffeine Cache cho GET /api/foods (theo categoryId) và GET /api/foods/{id} trong config/platform (TTL, maximumSize, recordStats(), cờ bật/tắt để benchmark), giữ phạm vi 1 backend instance.

2. Triển khai invalidation chính xác khi Admin tạo (POST), sửa (PUT) hoặc ẩn (DELETE) món ăn; kiểm tra phản hồi API ngay sau thao tác Admin với mọi tổ hợp categoryId/foodId.

3. Xác nhận tuyệt đối checkout không đọc tồn kho từ cache (thử tình huống cache đang giữ giá/tồn kho cũ hoặc vừa cập nhật, checkout vẫn đọc/trừ đúng dữ liệu DB).

4. Xây dựng bộ Integration Test tự động (Testcontainers MySQL + đa luồng `CountDownLatch`/`ExecutorService`) phủ toàn bộ 8 ca trong Ma trận kiểm thử bắt buộc (Mục 5) và cập nhật tài liệu openapi.yaml / README.md.

5. Tổng hợp benchmark cache bật/tắt và test suite hiện tại; không bắt buộc chạy thêm cache lạnh/hit ratio/CPU/RAM. Dùng Maven suite 128 test đã báo cáo nếu xác nhận được log gắn với Final SHA và chạy sau thay đổi khóa giỏ; nếu không, chạy suite một lần trên Final rồi lưu log. Phối hợp Thành viên 1 hoàn thiện T1 bằng ba lượt Final mỗi endpoint theo workload Kaggle lịch sử; giữ Base summary cũ và nêu giới hạn batch/session/raw.

•  Đầu ra bàn giao: Cấu hình Caffeine + danh sách cache key/TTL/invalidation + hướng dẫn bật/tắt cache; bộ Integration Test đa luồng cho 8 ca bắt buộc; log kiểm thử và phần phân tích/giới hạn trong báo cáo cuối pha.

•  Tiêu chí hoàn thành: API đọc ở trạng thái cache ấm nhanh hơn rõ rệt so với không cache; không bao giờ trả dữ liệu cũ sau thao tác Admin; toàn bộ 8 ca trong ma trận kiểm thử đều PASS ổn định và tái lập được.

4. Lộ trình Thực hiện & Thứ tự Tích hợp (3 Tuần)

| Quy tắc tránh xung đột file dùng chung: FoodRepository, FoodService, OrderService và schema.sql là các file nhiều người chạm tới. Nhóm bắt buộc tuân thủ thứ tự merge ở Tuần 2 và thông báo trước khi sửa file dùng chung; người tiếp theo phải rebase sau khi nhánh trước đã merge. |

| --- |



Tuần 1 — Khảo sát, Chốt Thiết kế & Đo Baseline Đọc

•  Thành viên 1: Chạy 3 lượt Final cho từng endpoint có baseline theo workload Kaggle lịch sử 50 VU/pacing 100 ms, warm-up 2 phút, đo 5 phút; ghi raw data và metadata. Cập nhật tiến độ: Base đã có ba lượt/endpoint trong summary CSV; Final SHA `8e27268c…` đã chốt; còn thiếu sáu lượt Final và A/B mục tiêu giỏ/checkout của Thành viên 2.

•  Thành viên 2: Lần theo luồng checkout/hủy đơn hiện tại; thiết kế chi tiết SQL atomic update, khóa giỏ, bảng idempotency, mã lỗi HTTP và quy tắc chuyển trạng thái.

•  Thành viên 3: Chốt danh sách cache key, TTL, maximumSize, điểm gọi invalidation, cờ bật/tắt cache và chuẩn bị kịch bản test tranh chấp/retry.

•  Mốc chốt cuối Tuần 1: Cả nhóm duyệt bản thiết kế DB/API/Cache, hợp đồng Idempotency-Key, danh sách file sẽ sửa, cách khôi phục DB giữa các lượt benchmark và tiêu chí nghiệm thu. Không code/merge giải pháp chưa thống nhất.

Tuần 2 — Triển khai & Merge Tuần tự

1. Nhánh 1 (Thành viên 1 — DB & `EXPLAIN`): Merge trước thay đổi index/query tối ưu (schema.sql, FoodRepository, OrderRepository) → chạy test + benchmark mốc `DB` riêng lẻ.

2. Nhánh 2 (Thành viên 2 — Concurrency, Idempotency & Hủy đơn): Rebase lên Nhánh 1, triển khai atomic stock update, khóa giỏ, Idempotency-Key, conditional cancel (schema.sql, FoodRepository, FoodService, CartRepository, CartService, OrderRepository, OrderService, OrderController, GlobalErrors) → chạy Unit/Integration Test + ArchitectureTest → merge.

3. Nhánh 3 (Thành viên 3 — Caffeine Cache & Bộ Test Tích hợp): Rebase lên Nhánh 2, thêm dependency Caffeine (pom.xml), cấu hình cache + invalidation (FoodService / config) và bộ Integration Test 8 ca bắt buộc → kiểm tra toàn bộ regression test → merge.

Nguyên tắc ưu tiên cuối Tuần 2: Nếu các ca giao dịch tranh chấp chưa ổn định, ưu tiên sửa correctness giao dịch trước mọi tối ưu phụ.

Tuần 3 — Benchmark Tổng thể trên Kaggle, Kiểm chứng & Báo cáo (lộ trình đầy đủ ban đầu; áp dụng phạm vi rút gọn ở trên)

1. Khôi phục DB về đúng trạng thái benchmark chuẩn trước mỗi lượt chạy.

2. Theo phạm vi rút gọn hiện hành, giữ Base summary lịch sử và chạy Final mới theo cùng workload/cấu hình đã ghi; hai batch khác session/thời điểm nên phải nêu giới hạn. Bốn mốc dưới đây là lộ trình đầy đủ ban đầu, không bắt buộc để hoàn thành báo cáo/thuyết trình:

◦  Mốc 1: Base (commit Pha 1)

◦  Mốc 2: DB (chỉ tối ưu truy vấn/index)

◦  Mốc 3: DB + Cache. Benchmark bật/tắt ở `RATE=30` thiếu commit/MySQL metadata. Benchmark Kaggle `db-cache` có cache lạnh/ấm, dùng 50 VU/pacing 100 ms, MySQL 8.4.13 và SHA `02635a5`; source cache hiện tại đã đổi sau SHA này. Giữ làm số liệu lịch sử/bổ sung.

◦  Mốc 4: DB + Cache + Concurrency Control (kiểm chứng không làm suy giảm hiệu năng đọc)

3. Benchmark A/B Checkout đồng thời trên cùng bản `DB + Cache` là phần mở rộng của lộ trình gốc. Có thể tái sử dụng kết quả lịch sử trên commit `abfc0d9`/MySQL 8.0.46; phải ghi rõ đó chưa phải benchmark hiệu năng trên commit cuối đã tích hợp tối ưu DB:

◦  Lượt A: tắt cơ chế concurrency control / idempotency (theo hành vi Pha 1)

◦  Lượt B: bật đầy đủ concurrency control + idempotency + conditional cancel

4. Tổng hợp báo cáo cuối pha: Thành viên 1 tổng hợp hiệu năng đọc & tài nguyên; Thành viên 2 tổng hợp kết quả tranh chấp/rollback; Thành viên 3 xác nhận cache hit, invalidation và ma trận test; cả nhóm rà soát tính tái lập và viết phần đánh đổi/giới hạn.

5. Ma trận Ca Kiểm thử Bắt buộc

Tất cả 8 ca dưới đây phải có bằng chứng kiểm thử tự động (Integration Test / script kiểm thử kèm khôi phục dữ liệu) và kết quả rõ ràng:

| # | Tên ca kiểm thử | Kịch bản thực hiện | Kết quả bắt buộc (Acceptance) |

| --- | --- | --- | --- |

| 1 | Cạnh tranh tồn kho món cuối | Tồn kho ban đầu = 1. Nhiều request (nhiều khách khác nhau) cùng gọi POST /api/orders đặt món đó đồng thời. | Tối đa 1 đơn thành công (201); tồn kho cuối = `0` (không âm); oversell = 0; các request thua nhận 409 INSUFFICIENT_STOCK. |

| 2 | Checkout retry cùng key & cùng payload | Gửi lặp nhiều lần (tuần tự và đồng thời) cùng Idempotency-Key và cùng payload từ 1 khách hàng. | Tạo tối đa 1 đơn hàng; tồn kho chỉ trừ 1 lần; các lần retry trả về cùng OrderDto của đơn đã lưu (không EMPTY_CART, không 500). |

| 3 | Key bị dùng lại sai payload | Gửi request với Idempotency-Key đã tồn tại nhưng đổi orderType, paymentMethod, tableNumber, shippingAddress hoặc note. | Request sau bị từ chối rõ ràng (409 / mã lỗi idempotency); đơn cũ và tồn kho không bị thay đổi. |

| 4 | Timeout không rõ kết quả | Mô phỏng server đã commit đơn thành công nhưng client không nhận được response và gửi lại đúng Idempotency-Key + payload cũ. | Không tạo đơn thứ hai; client nhận lại kết quả đơn đã xử lý trước đó. |

| 5 | Hủy đơn lặp lại | Hủy cùng một đơn nhiều lần (tuần tự hoặc đồng thời, hoặc retry sau timeout) qua DELETE /api/orders/{id} hoặc PUT .../status. | Đơn chỉ chuyển sang CANCELLED 1 lần; tồn kho chỉ hoàn đúng 1 lần (hoàn kho trùng = 0); yêu cầu lặp được quyền nhận 200 cùng dữ liệu CANCELLED đã lưu. |

| 6 | Checkout / Hủy đồng thời & Double-checkout cùng giỏ | (a) Một khách gửi 2 checkout đồng thời trên cùng 1 giỏ với key khác nhau. (b) Luồng checkout và luồng hủy đơn/admin sửa món tranh chấp cùng foodId. | Một giỏ chỉ tạo tối đa 1 đơn (request kia nhận 400 EMPTY_CART); tồn kho cuối khớp đúng tổng số lượng các đơn không hủy; không deadlock treo hay âm kho. |

| 7 | Rollback khi lỗi giữa chừng | Giả lập lỗi ở bước lưu đơn hoặc dọn giỏ (clearCart) sau khi đã trừ tồn kho của một hoặc nhiều món. | Transaction rollback đầy đủ; không tồn tại đơn/chi tiết đơn mồ côi; tồn kho và giỏ hàng trở về đúng trạng thái trước checkout. |

| 8 | Cache Invalidation & Độc lập tồn kho | Admin tạo/sửa giá/sửa mô tả/ẩn món (DELETE /api/foods/{id}) rồi gọi ngay GET /api/foods, GET /api/foods/{id} và thực hiện checkout. | API đọc trả dữ liệu mới ngay lập tức (không trả dữ liệu cũ); checkout đọc trạng thái/giá/tồn kho từ DB chứ không bị cache đánh lừa. |



6. Tiêu chí Nghiệm thu & Quy chuẩn Báo cáo

1. **Hiệu năng đọc:** so sánh Base–bản cuối với cùng môi trường, dữ liệu và workload; tối thiểu 3 lượt mỗi bên; báo cáo từng lượt và trung vị P50/P95/P99, RPS, HTTP error và dropped iterations. CPU/RAM, cache lạnh và hit ratio là metric tùy chọn.

2. **Checkout/correctness:** dùng benchmark A/B hiện có cùng test suite trên commit hiện tại. Báo cáo số request/status, đơn, tồn kho, oversell, đơn trùng, hoàn kho trùng, deadlock/timeout và P95/RPS nếu artifact có. Mọi giới hạn về commit, MySQL và lỗi cạnh tranh còn lại phải nêu rõ; không suy rộng A/B cũ thành kết quả hiệu năng của commit cuối.

3. **Tính trung thực và tái lập:** lưu commit, môi trường, workload và raw data cho phép đo Base–bản cuối; giữ nguyên đầy đủ số liệu đã thu. Kết luận cải thiện tổng thể chỉ trong phạm vi workload đã đo; không quy riêng mức tăng cho DB/cache nếu không có phép đo tách biệt.

7. Quy tắc Phối hợp & Sử dụng AI Có kiểm soát

•  Sở hữu rõ ràng: Mỗi PR/nhánh gắn với 1 người chịu trách nhiệm chính, nêu rõ danh sách file sửa, mục tiêu và bằng chứng test.

•  Sử dụng AI từng bước nhỏ: Giao AI từng thay đổi nhỏ với phạm vi file xác định. Người phụ trách bắt buộc phải đọc toàn bộ `diff`, rà soát đặc biệt: ranh giới @Transactional, rollback, ràng buộc UNIQUE, trạng thái đơn, luật ArchitectureTest và cache invalidation. Tuyệt đối không merge chỉ vì `./mvnw compile` hay build thành công.

•  Phát hiện sai lệch yêu cầu: Nếu phát hiện bất đồng giữa tài liệu Pha 1 (openapi.yaml, Project KTPM.md) và hành vi thực tế, ghi lại và thống nhất cả nhóm trước khi đổi hợp đồng API.

8. Danh mục Gói Bàn giao Cuối Pha 2

1. Mã nguồn và migration; kết quả test suite mới nhất. `scripts/test-endpoints.py` là bằng chứng bổ sung nếu đã chạy, không bắt buộc chạy lại cho phạm vi rút gọn.

2. Tài liệu thiết kế kỹ thuật Pha 2 (cập nhật docs/ và openapi.yaml / README.md): sơ đồ kiến trúc cập nhật, giải thích cơ chế concurrency/idempotency/hủy đơn, cấu hình cache và danh sách chỉ mục mới.

3. Tóm tắt các thay đổi DB; EXPLAIN trước/sau là phụ lục tùy chọn, không dùng để tuyên bố hiệu năng riêng nếu chưa đo lại.

4. Kịch bản và kết quả Kaggle: bảng/biểu đồ so sánh Base–bản cuối cho workload đọc và kết quả checkout A/B hiện có; ghi rõ commit và sai khác môi trường. Không bắt buộc đủ bốn mốc đọc.

5. Tóm tắt các ca correctness được test và danh sách giới hạn đã biết; có thể dẫn chiếu tên test thay vì viết lại từng kịch bản.
