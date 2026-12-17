# A1 AuthBulkhead và tải hỗn hợp

## Vấn đề ở Base

Trong workload đăng nhập BCrypt, số phép xác thực chạy đồng thời không bị giới hạn. Trên máy 4 vCPU, Java dùng trung bình 369,83% CPU; p95 của foods, search và cart lần lượt là 3.394,34 ms, 2.990,71 ms và 3.439,66 ms.

## Cải tiến

`AuthBulkhead` giới hạn ba phép BCrypt chạy đồng thời, tối đa 80 request chờ và thời gian chờ 2.500 ms. Khi quá tải, hệ thống trả `503 AUTH_OVERLOADED` cùng `Retry-After`, giữ tài nguyên cho các API còn lại.

## Cấu hình đo

Base và Final chạy trên Kaggle CPU với 4 vCPU, 31 GiB RAM; Java 21.0.13.1, MySQL 8.4.13 và k6 2.4.0. Mỗi lượt khoảng ba phút, qua các mức 50, 200 và 500 VU. Mỗi vòng gọi foods, tìm kiếm, giỏ hàng và đăng nhập. Seed có 18 món, trong đó 17 món ACTIVE. JVM `-Xms2g -Xmx6g`, Hikari 50 kết nối, Tomcat 200 luồng. Giới hạn đăng nhập theo IP/email được nâng lên để tải tập trung vào xử lý ứng dụng; AuthBulkhead giữ nguyên ngưỡng ba BCrypt đồng thời, 80 request chờ và thời gian chờ 2.500 ms.

## Kết quả từng lượt

| Bản | Lượt | Requests | Request/s | p50 (ms) | p95 (ms) | p99 (ms) | `http_req_failed` | Lỗi ngoài dự kiến | 503 AuthBulkhead | Checks đạt / lỗi |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| Base | 1 | 18,394 | 101.60 | 1,078.90 | 8,190.25 | 10,129.30 | 0% | 0% | 0 | 18,392 / 0 |
| Base | 2 | 18,318 | 101.18 | 1,032.75 | 8,345.36 | 10,264.61 | 0% | 0% | 0 | 18,316 / 0 |
| Base | 3 | 21,218 | 117.42 | 872.51 | 6,756.33 | 9,745.39 | 0% | 0% | 0 | 21,216 / 0 |
| Final | 1 | 144,694 | 797.69 | 96.08 | 351.20 | 2,653.24 | 23.91% | 0% | 34,597 | 144,692 / 0 |
| Final | 2 | 132,142 | 728.75 | 111.59 | 404.69 | 2,681.16 | 23.82% | 0% | 31,471 | 132,140 / 0 |
| Final | 3 | 134,274 | 740.23 | 107.34 | 362.53 | 2,669.57 | 23.85% | 0% | 32,027 | 134,272 / 0 |

Median throughput của Final đạt 740,23 request/s, gấp 7,29 lần Base. P50 giảm 89,6%, p95 giảm 95,6%, p99 giảm 73,6%. P95 tổng của Final là 362,53 ms.

## Kết quả theo endpoint

| API | Base median p50 / p95 / p99 (ms) | Final median p50 / p95 / p99 (ms) | p95 giảm | Lỗi ngoài dự kiến Final |
|---|---|---|---:|---:|
| `GET /api/foods` | 345.73 / 3,394.34 / 4,061.81 | 104.73 / 293.25 / 391.75 | 91,4% | 0% |
| `GET /api/foods/search?q=Phở` | 364.26 / 2,990.71 / 4,100.24 | 95.25 / 254.34 / 351.75 | 91,5% | 0% |
| `GET /api/cart` | 491.80 / 3,439.66 / 4,203.40 | 114.61 / 278.26 / 374.07 | 91,9% | 0% |
| `POST /api/auth/token` | 6,114.11 / 9,916.36 / 10,879.30 | 117.13 / 2,639.91 / 3,168.34 | 73,4% | 0% theo status workload chấp nhận |

Java CPU trung bình ở Final là 286,43%, MySQL 52,34% và CPU host 96,67%. RSS trung bình của Final: Java 1.438,2 MiB, MySQL 552,6 MiB, k6 282,6 MiB. Ở Base, Java CPU trung bình là 369,83%, MySQL 13,46% và CPU host 97,84%.

AuthBulkhead tiếp nhận ba phép BCrypt đồng thời, tối đa 80 request chờ trong 2.500 ms. Mỗi lượt Final có median 32.027 phản hồi `503 AUTH_OVERLOADED` cho đăng nhập. k6 tính các phản hồi 503 vào `http_req_failed`; workload đánh dấu status này là chủ đích nên lỗi ngoài dự kiến bằng 0 và toàn bộ checks đều đạt. P95 login bao gồm cả các phản hồi từ chối nhanh.

## Đánh giá

Trong workload có đăng nhập BCrypt, hệ thống tích hợp ghi nhận p95 của ba API đọc trong khoảng 254–293 ms; toàn bộ checks đạt và các API đọc có 0% lỗi ngoài dự kiến. AuthBulkhead thể hiện rõ ngưỡng quá tải qua các phản hồi 503 có chủ đích.
