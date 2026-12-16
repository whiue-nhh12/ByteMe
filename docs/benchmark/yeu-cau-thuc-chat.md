# Yêu cầu benchmark này thực chất là gì?

## Nói ngắn gọn

Bạn đang yêu cầu một phép đo trước/sau có thể lặp lại để trả lời ba câu hỏi:

1. Hai API đọc thực đơn (`GET /api/foods` và `GET /api/foods/{id}`) hiện chạy nhanh đến đâu dưới một tải cố định?
2. Từng bước tối ưu database, thêm cache, rồi kiểm soát giao dịch đồng thời làm thay đổi tốc độ và độ đúng của hệ thống thế nào?
3. Khi checkout đồng thời, hệ thống có giữ đúng tồn kho, đơn hàng, chi tiết đơn và giỏ hàng hay không?

Để câu trả lời đáng tin, mọi lượt so sánh phải dùng cùng commit nền, dữ liệu, cấu hình máy, workload và cách tính chỉ số. Nếu một điều kiện thay đổi, phải ghi lại để người đọc biết phép so sánh có còn công bằng hay không.

## Việc cần làm

- Chụp lại commit nền và phiên bản Java/MySQL/k6 cùng cấu hình Kaggle, JVM, connection pool và Tomcat.
- Chạy riêng từng endpoint đọc ít nhất ba lần; lưu log/raw data và tính p50, p95, p99, requests/giây, tỷ lệ lỗi, CPU và RAM.
- Dùng `EXPLAIN` cho truy vấn thực đơn trước khi thay đổi SQL/index. Chỉ thêm index hoặc viết lại truy vấn nếu plan và phép đo chỉ ra lý do.
- Chạy tuần tự bốn mốc: `base` → `DB` → `DB + cache` → `DB + cache + concurrency control`.
- Trong mỗi mốc, đo cache lạnh và cache ấm riêng. Không chạy workload đọc đồng thời với checkout.
- Khôi phục cùng trạng thái database trước mỗi lượt checkout; ngoài tốc độ, kiểm tra các bất biến dữ liệu sau giao dịch.
- Bàn giao cấu hình/lệnh có thể chạy lại, dữ liệu thô, bảng tổng hợp, plan trước/sau, danh sách thay đổi DB và ghi chú môi trường.

## Các chỉ số có nghĩa gì?

| Chỉ số | Cách hiểu |
|---|---|
| p50 / p95 / p99 | Phần trăm request hoàn tất trong thời gian này hoặc nhanh hơn. p99 cho thấy nhóm request chậm nhất. |
| Throughput | Số request hoàn tất mỗi giây (RPS), tính từ kết quả đo của k6. |
| Tỷ lệ lỗi | Tách lỗi HTTP/hạ tầng khỏi lỗi nghiệp vụ dự kiến như `409 INSUFFICIENT_STOCK`. |
| CPU | CPU của máy và tiến trình Java/MySQL trong đúng khoảng đo; cũng ghi CPU của k6 vì cả ba cùng chạy trên Kaggle. |
| RAM | RSS của Java và MySQL, cùng mức dùng RAM toàn máy. |
| EXPLAIN | MySQL chọn kiểu đọc nào, ước tính bao nhiêu dòng và dùng index nào. `EXPLAIN ANALYZE` bổ sung số liệu thực thi cho SELECT. |
| Correctness checkout | Tồn kho không bán vượt, đơn chỉ tạo khi hợp lệ, giá/tên snapshot đúng, giỏ thành công được xóa, checkout thất bại không ghi dở dang. |

## “Hoàn thành” trông như thế nào?

Mỗi mốc có ba lượt cho từng API đọc, có raw data và tài nguyên máy; phần checkout có lượt riêng sau khi reset fixture. Báo cáo có đủ bốn mốc, phân biệt cache lạnh/ấm, kèm kết quả correctness và bằng chứng EXPLAIN trước/sau. Nếu chưa thực sự chạy trên Kaggle thì trạng thái phải là “chưa đo”, không điền số liệu ước đoán.

## Phạm vi hiện tại

Ở bước này chỉ dựng tài liệu và bộ khung benchmark. Không sửa mã ứng dụng, không đổi schema, không thêm index/cache/khóa và không tuyên bố đã chạy benchmark mới.
