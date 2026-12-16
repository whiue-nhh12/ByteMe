# Báo cáo tổng kết Pha 2 ByteMe

## Thông tin báo cáo

- Phiên bản đo: Base và Final
- Môi trường: Kaggle CPU, 4 vCPU, 31 GiB RAM; Java 21.0.13.1, MySQL 8.4.13, k6 2.4.0
- Cấu hình tải hỗn hợp: tối đa 500 VU; JVM `-Xms2g -Xmx6g`, Hikari 50 kết nối, Tomcat 200 luồng; seed 18 món, trong đó 17 món ACTIVE

## Kết quả chung

Pha 2 cải thiện truy vấn thực đơn và đơn hàng, giảm tải đọc lặp lên MySQL, bảo vệ tồn kho khi checkout và hủy đơn, chống tạo đơn trùng khi client gửi lại yêu cầu, đồng thời giới hạn tải BCrypt khi đăng nhập.

Trong phép đo tải hỗn hợp, Base và Final chạy cùng cấu hình, seed và bốn API ở tối đa 500 VU. Median của ba lượt Final đạt 740,23 request/s, so với 101,60 ở Base. P95 tổng giảm từ 8.190,25 ms xuống 362,53 ms. Ba API đọc có 0 lỗi ngoài dự kiến; toàn bộ checks đều đạt. Bulkhead xử lý quá tải đăng nhập bằng phản hồi `503 AUTH_OVERLOADED`, chiếm 23,85% request Final theo thống kê `http_req_failed` của k6.

Pha 1 đặt ngưỡng P95 dưới 500 ms và P99 dưới 1.200 ms; kết quả baseline có P95 8,56 s và chưa xác định được nút thắt vì chỉ đo từ phía k6. Ở workload hỗn hợp Pha 2, số liệu tiến trình cho thấy Java dùng trung bình 369,83% CPU trên máy 4 vCPU khi xử lý đăng nhập BCrypt. Sau khi giới hạn số phép BCrypt chạy đồng thời, P95 tổng đạt 362,53 ms. Theo median ba lượt, ba API đọc đạt P95 254–293 ms và P99 352–392 ms, đều dưới ngưỡng Pha 1. P99 tổng vẫn là 2.669,57 ms; đuôi độ trễ này chịu ảnh hưởng lớn từ request đăng nhập phải chờ AuthBulkhead và xử lý BCrypt.

| Cải tiến | Vấn đề dẫn đến thay đổi | Thuộc tính chất lượng | Mẫu kiến trúc / cơ chế áp dụng |
|---|---|---|---|
| Index và tối ưu truy vấn | Truy vấn danh mục, lịch sử và hàng đợi đọc hoặc sắp xếp nhiều dòng; danh sách đơn có nguy cơ N+1 | Hiệu năng, khả năng chịu tải | Index ghép; DTO projection; truy vấn phân trang theo hai bước |
| Cache thực đơn | Request đọc lặp lại làm tăng tải MySQL | Hiệu năng, khả năng chịu tải | Cache-Aside với Caffeine; TTL 5 phút; làm mới entry liên quan sau cập nhật |
| Checkout, hủy đơn và idempotency | Tranh chấp có thể gây deadlock, sai lệch tồn kho hoặc hoàn kho lặp | Độ tin cậy, toàn vẹn dữ liệu | Cập nhật tồn kho có điều kiện; khóa theo thứ tự `foodId`; `Idempotency-Key` |
| AuthBulkhead | BCrypt tiêu thụ CPU và kéo dài độ trễ các API khác | Hiệu năng, chống suy giảm dây chuyền | Bulkhead với số phép xử lý đồng thời, hàng đợi và thời gian chờ có giới hạn |
| Retry lỗi khóa A4 | Xung đột khóa tạm thời làm transaction thất bại | Độ tin cậy, khả năng phục hồi | Bounded retry; exponential backoff và jitter; feature flag |
| Kiểm tra ranh giới kiến trúc | Cần ngăn tầng nghiệp vụ phụ thuộc trực tiếp vào web framework hoặc thư viện DB | Khả năng bảo trì, khả năng kiểm thử | Layered Architecture; ArchUnit |

Các mục dưới đây nêu vấn đề ở Base, cải tiến tương ứng và kết quả đạt được. Mỗi mục có liên kết tới tệp số liệu riêng với cấu hình, phân tích và đánh giá hiệu quả.

## Các cải tiến

### Tối ưu truy vấn và chỉ mục MySQL

**Hạn chế ở Base.** Với 6.000 món, truy vấn danh mục phải đọc 1.001 dòng qua index `category_id`, sau đó lọc còn 901 món ACTIVE. Benchmark API của Base ghi p95 150,68 ms và 241,58 request/s; CPU toàn máy ở mức 99,2%. Truy vấn lịch sử khách hàng sắp xếp lại đơn theo thời gian, còn truy vấn hàng đợi nhân viên quét và sắp xếp bảng. Việc đọc danh sách đơn cũng có nguy cơ N+1 khi nạp từng danh sách món.

**Thay đổi.** Mốc DB thêm index ghép cho danh mục và đơn hàng, tách truy vấn có/không có điều kiện lọc, dùng DTO projection cho dữ liệu món, và lấy trang đơn cùng các item theo hai bước để tránh N+1. Các truy vấn giữ nguyên hợp đồng API.

**Tác dụng và kết quả.** Trong workload đọc 50 VU, p95 danh mục giảm từ 150,68 xuống 125,10 ms, còn throughput tăng từ 241,58 lên 268,83 request/s. `EXPLAIN ANALYZE` cho thấy truy vấn dùng `idx_foods_category_status`, đọc đúng 901 dòng ACTIVE và không filesort. CPU host ở mức khoảng 99%. Bảng `orders` trong fixture có 8 dòng; kết quả truy vấn xác nhận kế hoạch thực thi trên bộ dữ liệu này.

**Số liệu chi tiết.** [Kết quả tối ưu truy vấn và chỉ mục MySQL](report-final-phase2-db.md).

### Cache Caffeine cho thực đơn

**Hạn chế ở Base.** Mỗi lần lấy danh sách hoặc chi tiết món đều truy vấn MySQL, kể cả khi nhiều request liên tiếp đọc cùng dữ liệu. Ở workload danh mục, MySQL dùng trung bình 184,5% CPU trên máy 4 vCPU.

**Thay đổi.** Caffeine lưu danh sách món ACTIVE theo danh mục và chi tiết món theo ID. Mỗi cache có TTL 5 phút và tối đa 1.000 entry. Cache được làm mới sau khi transaction thay đổi thực đơn hoặc tồn kho hoàn tất. Checkout vẫn đọc giá, trạng thái và tồn kho từ database.

**Tác dụng và kết quả.** Trong phép đo 50 VU trên 6.000 món, cache ấm đạt p95 danh mục 7,53 ms, throughput 475,83 request/s và MySQL CPU trung bình 1,3%. Ở phép so sánh bật/tắt với tốc độ mục tiêu 30 request/s, p95 thấp hơn khi cache bật trên cả ba nhóm endpoint. Kiểm thử tích hợp xác nhận cache được làm mới sau cập nhật và checkout vẫn đọc tồn kho từ database.

**Đánh đổi.** Entry có TTL 5 phút; các entry liên quan được làm mới sau khi transaction cập nhật hoàn tất. Checkout vẫn đọc giá, trạng thái và tồn kho trực tiếp từ MySQL.

**Số liệu chi tiết.** [Kết quả cache Caffeine cho thực đơn](report-final-phase2-cache.md).

### Checkout an toàn, idempotency và hủy đơn

**Hạn chế ở Base.** Checkout đọc tồn kho rồi mới cập nhật, khiến các transaction cùng mua món nóng có thể deadlock hoặc làm sai lệch tồn kho. Hủy đơn đồng thời có thể hoàn kho nhiều lần. Nếu client gửi lại request sau timeout, server không có khóa idempotency để phát lại cùng kết quả.

**Thay đổi.** Checkout trừ tồn kho bằng cập nhật có điều kiện và xử lý món theo `foodId` tăng dần. Các thao tác cùng khách khóa hàng user trước khi đọc hoặc sửa giỏ; hủy đơn khóa order và chỉ hoàn kho khi đổi trạng thái thành công. Header `Idempotency-Key` tùy chọn lưu fingerprint và response trong cùng transaction với order. Cùng user, key và payload sẽ phát lại response; dùng lại key với payload khác nhận `409 IDEMPOTENCY_KEY_REUSED`.

**Tác dụng và kết quả.** Các lượt bật concurrency control giữ đúng tồn kho, với 0 deadlock, 0 lỗi 5xx, 0 oversell, 0 đơn trùng và 0 lần hoàn kho trùng. Kiểm thử tích hợp xác nhận replay cùng khóa không tạo giao dịch lặp, payload xung đột được xử lý đúng, và hủy đơn chỉ hoàn kho một lần.

**Đánh đổi.** Trong ba lượt đo trên MySQL 8.4.13, throughput checkout giảm từ 95,5–103,5 request/s khi concurrency control tắt xuống 82,2–87,5 request/s khi bật. Trong các lượt bật, không ghi nhận deadlock, lỗi 5xx hay sai lệch tồn kho.

**Số liệu chi tiết.** [Kết quả checkout, idempotency và hủy đơn](report-final-phase2-checkout.md).

### A1 Giới hạn tải BCrypt bằng AuthBulkhead

**Hạn chế ở Base.** Trong workload đăng nhập BCrypt, số phép xác thực chạy đồng thời không bị giới hạn. Java dùng trung bình 369,83% CPU trên máy 4 vCPU; p95 của foods, search và cart lần lượt là 3.394,34 ms, 2.990,71 ms và 3.439,66 ms.

**Thay đổi.** `AuthBulkhead` giới hạn ba phép BCrypt chạy đồng thời, tối đa 80 request chờ và 2.500 ms chờ. Khi đầy khoang hoặc hết thời gian chờ, server trả `503 AUTH_OVERLOADED` cùng `Retry-After` để dành CPU và thread cho các API khác.

**Tác dụng và kết quả.** Trong workload tải hỗn hợp, p95 foods/search/cart lần lượt là 293,25 ms, 254,34 ms và 278,26 ms; cả ba API có 0% lỗi ngoài dự kiến. Java CPU trung bình ở Final là 286,43%. Bulkhead phát 503 có chủ đích cho các lượt đăng nhập vượt ngưỡng; toàn bộ checks đều đạt và không phát sinh lỗi ngoài dự kiến.

Ở Final, median 23,85% tổng số request là phản hồi `503 AUTH_OVERLOADED` được k6 tính vào `http_req_failed`. Đây là đánh đổi của giới hạn tải đăng nhập để giữ độ trễ và tỷ lệ lỗi ngoài dự kiến của ba API đọc trong workload đã đo.

**Số liệu chi tiết.** [Kết quả AuthBulkhead và tải hỗn hợp](report-final-phase2-a1.md).

### A4 Thử lại lỗi khóa tạm thời

**Hạn chế ở Base.** Deadlock MySQL 1213 hoặc lock wait timeout 1205 làm transaction bị rollback và lỗi được trả về client, kể cả khi xung đột chỉ xảy ra trong chốc lát. Retry bên trong transaction lỗi không an toàn vì transaction đó đã rollback-only.

**Thay đổi.** `TransientLockRetryAspect` bọc bên ngoài `TransactionInterceptor`. Cơ chế chỉ thử lại `PessimisticLockingFailureException` trên transaction ghi ngoài cùng; mỗi lần thử mở transaction mới. Tối đa ba lần thực thi, backoff tăng dần với jitter. Lỗi nghiệp vụ không bị thử lại; retry có feature flag và tự bỏ qua khi concurrency control tắt.

Thời gian backoff chỉ phát sinh khi thao tác gặp lỗi khóa thuộc diện retry; cấu hình bắt đầu ở 25 ms, tăng theo cấp số nhân tới mức nền tối đa 100 ms, cộng jitter tối đa 20 ms.

**Tác dụng và kết quả.** Sáu test AOP kiểm tra retry thành công, giới hạn số lần thử, loại trừ lỗi nghiệp vụ và lời gọi lồng, cùng hành vi read-only và feature flag. Hai integration test checkout trên MySQL 8.4.13 xác nhận mỗi lần thử dùng transaction mới, rollback đúng khi thất bại và chỉ tạo một đơn khi retry thành công.

**Số liệu và kiểm thử chi tiết.** [Kết quả retry lỗi khóa tạm thời](report-final-phase2-a4.md).

## Kiểm thử

Surefire ghi nhận 143/143 test đạt, gồm kiểm tra kiến trúc, schema, cache, bulkhead, retry và checkout trên MySQL 8.4.13. Kết quả A4 được trình bày trong [tệp kiểm thử riêng](report-final-phase2-a4.md).

## Kết luận

Trong workload tải hỗn hợp, bản Final đạt 740,23 request/s và p95 tổng 362,53 ms; P95 tổng và các API đọc đạt ngưỡng Pha 1. P99 tổng vẫn vượt ngưỡng do đuôi độ trễ của request đăng nhập trong workload có AuthBulkhead. Các phép đo DB và cache ghi nhận thời gian đọc thấp hơn; thử nghiệm checkout xác nhận tính đúng đắn của tồn kho trong điều kiện tranh chấp. Bulkhead giới hạn tải đăng nhập, còn A4 được kiểm chứng qua các bài test retry và transaction.
