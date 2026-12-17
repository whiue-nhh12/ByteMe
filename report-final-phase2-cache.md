# Cache Caffeine cho thực đơn

## Vấn đề ở Base

Mỗi lần tải danh mục hoặc chi tiết món đều truy vấn MySQL, kể cả các request liên tiếp đọc cùng dữ liệu. Ở phép đo danh mục, MySQL sử dụng trung bình 184,5% CPU trên máy 4 vCPU.

## Cải tiến

Caffeine lưu danh sách món ACTIVE theo danh mục và chi tiết món theo ID. Mỗi cache có TTL 5 phút, giới hạn 1.000 entry. Các thay đổi thực đơn, trạng thái món và tồn kho làm mới entry liên quan sau khi transaction hoàn tất. Checkout tiếp tục đọc giá, trạng thái và tồn kho từ database.

## Cấu hình đo

Phép đo theo mốc chạy trên Kaggle CPU với 4 vCPU, khoảng 31 GiB RAM, Java 21.0.13.1, MySQL 8.4.13 và k6 2.4.0. Dữ liệu gồm 6.000 món, trong đó 5.399 món ACTIVE; tải 50 VU, pacing 100 ms, ba lượt mỗi endpoint. Phép so cache bật/tắt đặt tốc độ mục tiêu 30 request/s, ba lượt mỗi trạng thái; workload gồm 40% toàn menu, 30% danh mục và 30% chi tiết món.

## Kết quả theo mốc

| Mốc | Endpoint | p50 (ms) | p95 (ms) | p99 (ms) | Request/s | MySQL CPU | CPU host | HTTP lỗi |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Base | Danh mục | 103.09 | 150.68 | 181.15 | 241.58 | 184.5% | 99.2% | 0% |
| DB | Danh mục | 82.01 | 125.10 | 157.95 | 268.83 | 202.2% | 99.2% | 0% |
| db-cache, cache lạnh | Danh mục | 3.54 | 9.04 | 41.23 | 469.57 | 1.4% | 49.5% | 0% |
| db-cache, cache ấm | Danh mục | 3.66 | 7.53 | 11.80 | 475.83 | 1.3% | 48.3% | 0% |
| Base | Chi tiết món | 3.15 | 6.30 | 9.98 | 479.59 | 35.9% | 33.0% | 0% |
| DB | Chi tiết món | 3.47 | 6.33 | 10.14 | 477.78 | 40.0% | 37.3% | 0% |
| db-cache, cache lạnh | Chi tiết món | 2.20 | 4.94 | 11.22 | 481.67 | 1.3% | 20.7% | 0% |
| db-cache, cache ấm | Chi tiết món | 2.17 | 4.35 | 6.74 | 484.08 | 1.3% | 17.3% | 0% |

Ở trạng thái cache ấm, p95 danh mục là 7,53 ms, đạt 475,83 request/s; MySQL CPU trung bình 1,3%. Với chi tiết món, p95 là 4,35 ms, đạt 484,08 request/s; MySQL CPU trung bình 1,3%.

## So sánh bật và tắt cache

| Endpoint | Cache bật, p95 (ms) | Cache tắt, p95 (ms) | Mức giảm |
|---|---:|---:|---:|
| Toàn menu | 12.169 | 42.960 | 71,7% |
| Danh mục | 4.089 | 10.532 | 61,2% |
| Chi tiết món | 2.504 | 3.494 | 28,3% |

Cả sáu lượt đạt toàn bộ checks, 0 HTTP error và 0 dropped iteration.

## Benchmark đọc thực đơn

Phép đo dùng 50 VU, pacing 100 ms, warm-up 2 phút và thời gian đo 5 phút; cache bật mặc định.

| Endpoint | Lượt | Requests | p50 (ms) | p95 (ms) | p99 (ms) | Request/s | HTTP lỗi |
|---|---:|---:|---:|---:|---:|---:|---:|
| Danh mục | 1 | 143,355 | 3.620 | 6.419 | 10.185 | 477.68 | 0 |
| Danh mục | 2 | 141,874 | 4.205 | 9.298 | 15.547 | 472.75 | 0 |
| Danh mục | 3 | 143,340 | 3.625 | 6.447 | 9.621 | 477.63 | 0 |
| Chi tiết | 1 | 144,972 | 2.537 | 4.691 | 7.132 | 483.13 | 0 |
| Chi tiết | 2 | 144,887 | 2.546 | 4.786 | 7.674 | 482.85 | 0 |
| Chi tiết | 3 | 144,870 | 2.587 | 4.705 | 7.056 | 482.73 | 0 |

Median p95 đạt 6,447 ms cho danh mục và 4,705 ms cho chi tiết món. Tất cả lượt đo ghi nhận 0 HTTP lỗi.

## Đánh giá

Cache giảm đáng kể thời gian phản hồi của các API đọc thực đơn và hạ mức sử dụng MySQL trong các lượt cache ấm. Phép so bật/tắt ghi nhận p95 thấp hơn ở cả ba nhóm endpoint, đồng thời toàn bộ checks đạt và không phát sinh HTTP lỗi hay dropped iteration. Cơ chế làm mới cache sau cập nhật giúp dữ liệu thực đơn được đồng bộ; checkout luôn lấy tồn kho trực tiếp từ database.
