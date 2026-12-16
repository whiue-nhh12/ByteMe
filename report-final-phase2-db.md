# Tối ưu truy vấn và chỉ mục MySQL

## Vấn đề ở Base

Với 6.000 món, truy vấn danh mục đọc 1.001 dòng qua index `category_id`, sau đó lọc còn 901 món ACTIVE. P95 của API là 150,68 ms, tốc độ xử lý 241,58 request/s; CPU host ở mức 99,2%. Truy vấn lịch sử khách hàng sắp xếp đơn theo thời gian sau khi đọc, hàng đợi nhân viên quét và sắp xếp bảng, còn danh sách đơn có nguy cơ phát sinh N+1 khi tải từng nhóm món.

## Cải tiến

Thêm index ghép cho danh mục và đơn hàng; tách truy vấn có và không có điều kiện danh mục; dùng DTO projection cho dữ liệu món; tải trang đơn và các món đi kèm theo hai bước. Các thay đổi giữ nguyên hợp đồng API.

## Cấu hình đo

Kaggle CPU, 4 vCPU và khoảng 31 GiB RAM; Java 21.0.13.1, MySQL 8.4.13, k6 2.4.0. Bộ dữ liệu có 6.000 món, trong đó 5.399 món ACTIVE. Mỗi endpoint chạy 50 VU với pacing 100 ms; số liệu bảng là median của ba lượt. Thời gian p95 tính trên toàn bộ phản hồi API.

## Kết quả

| Bản | Endpoint | p50 (ms) | p95 (ms) | p99 (ms) | Request/s | Java CPU | MySQL CPU | CPU host | HTTP lỗi |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Base | Danh mục `GET /api/foods?categoryId=1` | 103.09 | 150.68 | 181.15 | 241.58 | 188.4% | 184.5% | 99.2% | 0% |
| DB | Danh mục `GET /api/foods?categoryId=1` | 82.01 | 125.10 | 157.95 | 268.83 | 165.1% | 202.2% | 99.2% | 0% |
| Base | Chi tiết `GET /api/foods/1` | 3.15 | 6.30 | 9.98 | 479.59 | 60.4% | 35.9% | 33.0% | 0% |
| DB | Chi tiết `GET /api/foods/1` | 3.47 | 6.33 | 10.14 | 477.78 | 67.6% | 40.0% | 37.3% | 0% |

Với truy vấn danh mục, p95 giảm 17,0% và tốc độ xử lý tăng 11,3%. `EXPLAIN ANALYZE` cho thấy truy vấn dùng `idx_foods_category_status(category_id,status)`, đọc đúng 901 món ACTIVE và bỏ bước filesort. Thời gian phân tích truy vấn giảm từ khoảng 3,3 ms xuống 3,17 ms. Truy vấn chi tiết món giữ p95 gần như ổn định ở 6,30–6,33 ms, với tốc độ xử lý khoảng 478–480 request/s.

| Truy vấn | Cách thực thi ở Base | Cách thực thi sau cải tiến |
|---|---|---|
| Danh mục ACTIVE theo `category_id=1` | Đọc 1.001 dòng qua `fk_foods_category`, lọc còn 901 | Index ghép đọc 901 dòng, không filesort |
| Danh sách ACTIVE toàn bộ | Quét PRIMARY qua 6.000 dòng để lấy 5.399 ACTIVE | Giữ kế hoạch quét PRIMARY phù hợp với tỷ lệ ACTIVE cao |
| Lịch sử đơn theo khách | Lọc bằng index user rồi sắp xếp theo thời gian | Index ghép `idx_orders_user_created_id` hỗ trợ lọc và thứ tự |
| Hàng đợi đơn nhân viên | Quét bảng và sắp xếp | `idx_orders_status_created_id` hỗ trợ lọc trạng thái; kế hoạch vẫn có bước filesort |

## Đánh giá

Tối ưu truy vấn danh mục giúp giảm thời gian phản hồi và tăng thông lượng trong cùng cấu hình tải. Các index ghép hỗ trợ truy vấn theo danh mục, lịch sử khách hàng và trạng thái đơn; DTO projection cùng cách tải theo hai bước giảm lượng dữ liệu và truy vấn phụ trên đường đọc. Kết quả đo ghi nhận 0% HTTP lỗi ở cả hai endpoint.
