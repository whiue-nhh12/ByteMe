# Báo cáo benchmark ByteMe — các mốc tối ưu phase 2

## Trạng thái

**Đã đo các mốc `base`, `db`, `db-cache` và `db-cache-concurrency`.** Kết quả mốc `db-cache-concurrency` ngày 2026-12-08 UTC nằm trong thư mục `byteme-db-cache-r1-benchmark-results (1)`; cả ba lượt checkout đạt 10 đơn thành công, từ chối đúng 40 giỏ thiếu hàng và đưa tồn kho về 0.

Ba mốc dùng 50 VU/pacing 100 ms. `db-cache` chạy trên SHA `02635a579fb852c894929751167ef0cc393d171d`; source cache hiện tại đã thay đổi sau SHA này. Benchmark cache bật/tắt `RATE=30` là phép đo riêng. Raw archive hiện được liệt kê ở đường dẫn cục bộ trong bảng bên dưới; repository chưa có các file raw hoặc đường dẫn chia sẻ chung.

## Đối chiếu với kế hoạch Base–Final

> Báo cáo này ghi lại các batch benchmark lịch sử; phần còn thiếu theo phạm vi rút gọn là các lượt Final mới cho hai endpoint có baseline. T1 sẽ tái sử dụng Base lịch sử và dùng workload Kaggle cũ: mỗi endpoint riêng, 50 VU/pacing 100 ms, warm-up 2 phút, đo 5 phút. Do Base và Final chạy khác thời điểm/session, và raw/script hash Base không có trong workspace, kết luận phải nêu rõ giới hạn này.

**Mã ứng dụng đã chốt là Final.** Phần việc còn lại thuộc benchmark: chuẩn hóa runner/fixture/manifest, chạy các cấu hình còn thiếu và ghi số liệu. Không cần triển khai thêm tính năng hay sửa mã ứng dụng để hoàn thành kế hoạch này; nếu buộc phải đổi code thì cần chốt lại SHA và tách thành đợt đo mới.

| Hạng mục kế hoạch | Tình trạng theo artifact hiện có | Còn cần làm để đóng hạng mục |
|---|---|---|
| T1 — Base vs Final, hai endpoint | **Base đã có 3 lượt/endpoint** trong summary CSV; chưa có lượt Final tương ứng. | Chạy 3 lượt Final cho `/api/foods?categoryId=1` và 3 lượt cho `/api/foods/1` với 50 VU, pacing 100 ms, warm-up 2 phút, đo 5 phút; Java 21, MySQL 8.4.13, 6.000 món. Dùng runner hiện có, lưu raw/summary/log/monitor/manifest. Không thêm toàn bộ menu. Ghi rõ khác thời điểm/session và thiếu raw/script hash Base. |
| T2 — Cache bật/tắt | **Đã có 3 lượt mỗi chế độ ở RATE=30.** ZIP thiếu source SHA và metadata môi trường. | Giữ làm số liệu bổ sung; không chạy lại trừ khi cần kết luận riêng về cache trên Final hiện tại. |
| T3 — Base vs DB | **Đã có 3 lượt/endpoint**, workload 50 VU/pacing 100 ms, MySQL 8.4.13. | Giữ làm kết quả riêng của mốc DB; không chạy lại trong phạm vi rút gọn. |
| T4 — Orders với fixture lớn | EXPLAIN hiện có dùng 8 đơn seed; chưa chứng minh hiệu năng bảng lớn. | Ngoài phạm vi rút gọn. Có thể dẫn EXPLAIN, không kết luận hiệu năng orders ở quy mô lớn. |
| A/B giỏ và checkout | Benchmark A/B cũ ở `abfc0d9`/MySQL 8.0.46 vẫn là lịch sử; có deadlock hiếm khi add-to-cart đua checkout. | Chạy lại có mục tiêu trên Final: nhiều request add cùng customer/food và add-to-cart đồng thời checkout cùng customer. Ghi status/SQLState, log, rollback và audit stock/cart/order; không chạy lại toàn bộ checkout load benchmark. |
| T6 — Hợp đồng giao dịch | `OrderIntegrationTest` có kiểm tra replay/key xung đột/rollback/hủy và `checkoutAndAddCanOnlyConsumeTheCartInAValidOrder`; suite gần nhất được báo cáo 128 test pass, nhưng cần gắn log đó với Final SHA. | Xác nhận SHA trong log/Surefire; nếu không xác minh được hoặc suite chạy trước thay đổi khóa giỏ thì chạy `./mvnw test` một lần trên Final, lưu kết quả. Chạy riêng scenario nhiều request add cùng customer/food vì suite hiện có không chứng minh riêng ca này. Không cần lặp lại toàn bộ T6 thủ công. |

### Thứ tự công việc còn lại

1. Giữ Final SHA `8e27268c2ca49f76d2b2cb2f14199d8852bc7590`; chuẩn bị cùng Java/MySQL/dataset/JVM settings như Base lịch sử.
2. Chạy sáu lượt Final theo hai endpoint và lưu đầy đủ artifacts. Ghép thống kê với Base từ `run-summary-template.csv`, ghi rõ Base raw archive/script hash không có trong workspace và hai batch khác session.
3. Chạy hai A/B giỏ/checkout có mục tiêu trên Final SHA; ghi request, status/SQLState, log và audit DB.
4. Giữ T2/T3 và benchmark checkout cũ làm số liệu lịch sử; bỏ T4 khỏi phạm vi rút gọn.
5. Tổng hợp số liệu, giới hạn so sánh và liên kết artifacts trong báo cáo cuối. Raw Base hiện được dẫn ở đường dẫn máy cá nhân, không phải artifact chia sẻ trong repo.

T1c cold-cache là tùy chọn và không thuộc phân công hiện tại. Giữ kết quả cold/warm lịch sử với SHA/workload tương ứng; không dùng nó như phép đo cold-cache của Final.

## Kết quả mốc `db-cache-concurrency` — 2026-12-08 UTC

Nguồn: `D:\Download1\byteme-db-cache-r1-benchmark-results (1)\results`. Theo xác nhận, đây là thư mục kết quả của mốc `db-cache-concurrency`. Batch dùng commit ứng dụng `02635a579fb852c894929751167ef0cc393d171d`, Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0`, máy Kaggle 4 vCPU / khoảng 31 GiB RAM; workload đọc chạy 50 VU. Bảng đầu dùng **trung bình ba lượt**; bảng so sánh phía dưới dùng median của ba lượt. RPS và latency là số đo của workload trong môi trường này, không phải cam kết cho production.

| Kịch bản | HTTP avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) | RPS trung bình | Tổng request | HTTP lỗi |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /api/foods?categoryId=1` — cache lạnh | 5.626 | 3.408 | 8.503 | 32.916 | 469.81 | 422,956 | 0% |
| `GET /api/foods?categoryId=1` — cache ấm | 4.155 | 3.499 | 7.479 | 12.270 | 476.36 | 428,867 | 0% |
| `GET /api/foods/1` — cache lạnh | 2.551 | 1.898 | 4.052 | 10.474 | 483.46 | 435,261 | 0% |
| `GET /api/foods/1` — cache ấm | 2.076 | 1.873 | 3.749 | 5.585 | 485.78 | 437,336 | 0% |

So với cache lạnh, cache ấm giảm HTTP avg khoảng **26.2%** cho danh sách món và **18.6%** cho chi tiết món. Với danh sách, p50 gần như tương đương giữa hai trạng thái; p95 và p99 ở lượt ấm thấp hơn. Độ trễ đuôi của lượt lạnh dao động giữa các lần chạy, nên không nên diễn giải riêng p99 như một mức cố định.

### Checkout đồng thời — batch mới

Mỗi lượt có 50 VU, một lần checkout/customer, 100 HTTP request gồm đăng nhập và checkout; `409` do hết hàng là kết quả dự kiến. Mỗi lượt đều có 100/100 checks đạt, `http_req_failed=0`, 10 đơn tạo, 40 checkout thiếu hàng. Audit database xác nhận mỗi lượt có 10 order items với tổng quantity 10, `final_stock=0`, 10 khách thành công có giỏ rỗng, 40 khách bị từ chối vẫn giữ món trong giỏ, không có đơn trùng, đơn thiếu item hay snapshot sai.

| Lượt | HTTP avg (ms) | HTTP p50 / p95 / p99 (ms) | Checkout avg / p95 (ms) | HTTP req/s | Tạo đơn | Từ chối thiếu hàng | Checks / HTTP lỗi |
|---:|---:|---|---:|---:|---:|---:|---|
| 1 | 763.08 | 743.53 / 1,587.66 / 1,612.62 | 1,404.76 / 1,599.12 | 12.90 | 10 | 40 | 100/100 / 0% |
| 2 | 749.31 | 718.46 / 1,574.16 / 1,594.69 | 1,377.97 / 1,586.50 | 13.00 | 10 | 40 | 100/100 / 0% |
| 3 | 756.81 | 718.01 / 1,574.31 / 1,604.86 | 1,381.07 / 1,587.46 | 12.07 | 10 | 40 | 100/100 / 0% |

Trung bình ba lượt: HTTP avg **756.40 ms**, HTTP p50 **726.67 ms**, p95 **1,578.71 ms**, p99 **1,604.06 ms**, checkout transaction avg **1,387.93 ms**. Median throughput checkout là **6.45 checkout/s**. Đây là workload checkout một lần/customer, khác profile checkout cũ có nhiều vòng lặp; vì vậy không so trực tiếp RPS giữa hai profile. `environment.txt` không ghi giá trị cờ concurrency; phân loại kết quả là mốc `db-cache-concurrency` dựa trên nguồn gốc thư mục benchmark đã được xác nhận.

### Kiểm tra dữ liệu và kế hoạch truy vấn

- Dataset có 6,000 món, trong đó 5,399 `ACTIVE`. Với `categoryId=1`, fixture correctness so khớp đủ **901/901 ID**, loại đúng 100 ID không hoạt động; list trả HTTP 200, món active trả 200, món inactive trả 404.
- Query list active không lọc category vẫn quét index `PRIMARY` qua 6,000 dòng (ước tính của optimizer 574 dòng, thực tế trả 5,399). Truy vấn danh sách theo category dùng `idx_foods_category_status(category_id, status)`, đọc và trả 901 dòng, không filesort; thời gian thực tế trong `EXPLAIN ANALYZE` khoảng 2.63 ms.
- Tra món theo ID dùng `PRIMARY` (một dòng). Danh sách order theo user dùng `idx_orders_user_created_id`, không filesort; danh sách order cho nhân viên dùng `idx_orders_status_created_id` nhưng vẫn filesort sau khi lấy 5 dòng. Dataset order nhỏ (8 dòng), nên các con số này chỉ xác nhận plan đúng với fixture, chưa chứng minh hiệu năng ở quy mô lớn.

Artifacts chi tiết nằm trong `results/db-cache/db-cache-{cold,warm}-*`, `results/db-cache/db-cache-checkout-*` và `results/explain/db-cache/` của thư mục nguồn. Các file `summary.json`, `checkout-audit.txt`, `environment.txt`, `explain-foods.txt`, `explain-orders.txt` và `foods-correctness-r1.json` là bằng chứng cho phần cập nhật này.

## Khóa baseline

| Mục | Ghi nhận |
|---|---|
| Commit nền (`base`) | `510f6415b6af535ceec77213f0b0c7d5082123f7` |
| Commit mốc `db` | `f45d5b7a793d84574d3594c72057bfc75cc57f37` (`perf(db): optimize menu and order queries for db milestone`) |
| Commit mốc `db-cache` | `02635a579fb852c894929751167ef0cc393d171d` (`Merge branch 'tuan-duy' into db-cache`; bật Caffeine cache, giữ `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false` cho lượt đo A/B) |
| Java thực tế | OpenJDK `21.0.13.1` (Ubuntu 24.04) |
| Spring Boot | `3.5.16` |
| MySQL thực tế | `8.4.13` (Oracle `mysql-8.4-lts` cùng máy với app và k6) |
| k6 thực tế | `v2.4.0` (`linux/amd64`) |
| Kaggle thực tế | CPU (`Accelerator: None`), `4 vCPU` (`Intel(R) Xeon(R) CPU @ 2.20GHz`), `~31.34–31.39 GiB RAM` (`31Gi` theo `free -h`) |
| Backend benchmark | `-Xms2g -Xmx6g`, Hikari `50`, Tomcat `200` |
| Dataset benchmark | `seed.sql` cố định từ commit nền (`b7d75021...`) + `benchmark-foods.sql` (`0b6fcbfe...`): tổng **6.000** món (`5.399` `ACTIVE`); `validate-foods.py` PASS cho cả `base`, `db` và `db-cache` |
| Dữ liệu checkout | Fixture 50 customer (`bench_checkout_01..50`), 50 giỏ hàng (mỗi giỏ 1 món `id=1`), `stock_quantity=10`; restore snapshot trước mỗi lượt |
| Raw archive (`base`) | `byteme-base-r1-benchmark-results (1).tar.gz` (37.4 MB; lưu cục bộ tại `D:\Download1\byteme-base-r1-benchmark-results (1)\results\`) |
| Raw archive (`db`) | `byteme-base-r1-benchmark-results (2).tar.gz` (lưu cục bộ tại `D:\Download1\byteme-base-r1-benchmark-results (2)\results\`; lưu ý 3 lượt checkout của `db` nằm dưới `results/base/base-checkout-r1-r1..r3/` do `MILESTONE` trong Cell 4/5 giữ nhãn `'base'`, đã xác minh qua `application_commit=f45d5b7...` và `schema.sql` `5fffcfd9...`) |
| Raw archive (`db-cache`) | `byteme-db-cache-r1-benchmark-results` (lưu cục bộ tại `D:\Download1\byteme-db-cache-r1-benchmark-results\results\`) |
| Raw kết quả (`db-cache-concurrency`, 2026-12-08 UTC) | `D:\Download1\byteme-db-cache-r1-benchmark-results (1)\results\` |

## Kết quả benchmark đọc theo lượt

Mỗi hàng là một lượt 5 phút (`50 VU`, `0.1s` pacing, `2m` warm-up, `2m` cooldown). Với mốc `db-cache`, lượt `cold` khởi động lại JVM rồi để idle 2 phút (MySQL giữ nguyên chạy), còn lượt `warm` chạy workload làm nóng cache 2 phút trước khi đo. CPU tiến trình từ `pidstat` (trên thang 4 vCPU = tối đa 400%), CPU máy từ `mpstat` (0–100%), RAM RSS từ `pidstat` và RAM dùng toàn máy từ `vmstat` (avg/peak).

| Mốc | Cache | Endpoint | Lượt | p50 ms | p95 ms | p99 ms | RPS | HTTP lỗi % | Java CPU % (avg/pk) / RSS MiB | MySQL CPU % (avg/pk) / RSS MiB | k6 CPU % (avg/pk) / RSS MiB | Máy CPU % (avg/pk) / RAM MiB | Raw artifact |
|---|---|---|---:|---:|---:|---:|---:|---:|---|---|---|---|---|
| base | N/A | GET /api/foods?categoryId=1 | 1 | 102.00 | 148.31 | 180.09 | 242.92 | 0.00% | 186.6 / 216.0% \| 1698 / 1701 | 185.6 / 199.0% \| 529 / 529 | 21.1 / 30.7% \| 64 / 77 | 99.2 / 100.0% \| 2977 / 2990 | `base-na-foods-r1-r1/` |
| base | N/A | GET /api/foods?categoryId=1 | 2 | 103.19 | 150.68 | 181.15 | 241.49 | 0.00% | 188.4 / 213.0% \| 1707 / 1718 | 184.1 / 196.0% \| 531 / 531 | 21.0 / 31.7% \| 64 / 74 | 99.2 / 100.0% \| 2954 / 2972 | `base-na-foods-r1-r2/` |
| base | N/A | GET /api/foods?categoryId=1 | 3 | 103.09 | 151.10 | 181.72 | 241.58 | 0.00% | 188.9 / 216.8% \| 1703 / 1705 | 184.5 / 197.0% \| 533 / 533 | 21.1 / 28.7% \| 64 / 74 | 99.3 / 100.0% \| 2955 / 2972 | `base-na-foods-r1-r3/` |
| base | N/A | GET /api/foods/1 | 1 | 3.06 | 6.13 | 9.98 | 479.99 | 0.00% | 58.2 / 91.0% \| 1649 / 1661 | 34.9 / 38.0% \| 533 / 533 | 30.2 / 52.0% \| 70 / 86 | 31.7 / 48.4% \| 2911 / 2944 | `base-na-food_detail-r1-r1/` |
| base | N/A | GET /api/foods/1 | 2 | 3.21 | 6.68 | 11.64 | 478.86 | 0.00% | 61.7 / 148.0% \| 1671 / 1673 | 36.3 / 69.0% \| 533 / 533 | 31.6 / 69.0% \| 69 / 89 | 33.6 / 73.4% \| 2820 / 2849 | `base-na-food_detail-r1-r2/` |
| base | N/A | GET /api/foods/1 | 3 | 3.15 | 6.30 | 9.95 | 479.59 | 0.00% | 60.4 / 80.0% \| 1677 / 1688 | 35.9 / 44.0% \| 535 / 535 | 31.4 / 41.0% \| 70 / 88 | 33.0 / 41.9% \| 2822 / 2851 | `base-na-food_detail-r1-r3/` |
| db | N/A | GET /api/foods?categoryId=1 | 1 | 81.71 | 124.90 | 157.95 | 269.13 | 0.00% | 165.1 / 200.0% \| 1678 / 1682 | 202.2 / 216.0% \| 528 / 528 | 24.8 / 34.0% \| 65 / 75 | 99.2 / 100.0% \| 2943 / 2957 | `db-na-foods-r1-r1/` |
| db | N/A | GET /api/foods?categoryId=1 | 2 | 82.01 | 125.10 | 156.09 | 268.83 | 0.00% | 164.9 / 193.1% \| 1678 / 1683 | 202.7 / 219.8% \| 530 / 530 | 24.7 / 32.7% \| 65 / 74 | 99.2 / 100.0% \| 2938 / 2956 | `db-na-foods-r1-r2/` |
| db | N/A | GET /api/foods?categoryId=1 | 3 | 82.58 | 127.95 | 161.36 | 267.35 | 0.00% | 167.4 / 198.0% \| 1728 / 1731 | 200.7 / 213.0% \| 532 / 532 | 24.6 / 35.0% \| 66 / 75 | 99.2 / 100.0% \| 2985 / 3003 | `db-na-foods-r1-r3/` |
| db | N/A | GET /api/foods/1 | 1 | 3.25 | 5.81 | 9.04 | 479.28 | 0.00% | 62.0 / 78.0% \| 1671 / 1674 | 37.9 / 42.0% \| 532 / 532 | 33.1 / 40.0% \| 70 / 89 | 34.3 / 50.8% \| 2942 / 2969 | `db-na-food_detail-r1-r1/` |
| db | N/A | GET /api/foods/1 | 2 | 3.48 | 6.33 | 10.14 | 477.78 | 0.00% | 67.6 / 95.0% \| 1729 / 1750 | 40.0 / 45.0% \| 532 / 532 | 35.7 / 46.0% \| 70 / 86 | 37.3 / 54.5% \| 2869 / 2917 | `db-na-food_detail-r1-r2/` |
| db | N/A | GET /api/foods/1 | 3 | 3.47 | 6.33 | 10.42 | 477.74 | 0.00% | 67.9 / 88.0% \| 1713 / 1736 | 40.2 / 45.0% \| 533 / 533 | 36.2 / 45.0% \| 69 / 88 | 37.4 / 48.0% \| 2868 / 2918 | `db-na-food_detail-r1-r3/` |
| db-cache | lạnh | GET /api/foods?categoryId=1 | 1 | 3.73 | 9.24 | 41.23 | 468.63 | 0.00% | 140.1 / 385.0% \| 1542 / 1661 | 1.4 / 53.9% \| 526 / 526 | 56.7 / 71.0% \| 70 / 84 | 50.6 / 100.0% \| 3085 / 3222 | `db-cache-cold-foods-r1-r1/` |
| db-cache | lạnh | GET /api/foods?categoryId=1 | 2 | 3.54 | 8.77 | 30.98 | 469.91 | 0.00% | 134.2 / 387.0% \| 1512 / 1654 | 1.4 / 39.6% \| 528 / 528 | 57.6 / 69.0% \| 71 / 89 | 49.5 / 99.8% \| 3022 / 3181 | `db-cache-cold-foods-r1-r2/` |
| db-cache | lạnh | GET /api/foods?categoryId=1 | 3 | 3.46 | 9.04 | 50.39 | 469.57 | 0.00% | 131.7 / 383.0% \| 1494 / 1634 | 1.4 / 42.2% \| 530 / 530 | 54.9 / 68.0% \| 70 / 89 | 48.2 / 100.0% \| 3010 / 3176 | `db-cache-cold-foods-r1-r3/` |
| db-cache | ấm | GET /api/foods?categoryId=1 | 1 | 3.66 | 7.53 | 11.80 | 475.83 | 0.00% | 124.3 / 172.0% \| 1652 / 1654 | 1.3 / 13.0% \| 533 / 533 | 62.2 / 75.0% \| 71 / 87 | 48.3 / 60.2% \| 3051 / 3080 | `db-cache-warm-foods-r1-r1/` |
| db-cache | ấm | GET /api/foods?categoryId=1 | 2 | 3.72 | 7.76 | 13.75 | 474.90 | 0.00% | 127.7 / 238.0% \| 1625 / 1628 | 1.3 / 11.0% \| 534 / 534 | 63.8 / 109.0% \| 70 / 89 | 49.7 / 89.9% \| 3027 / 3046 | `db-cache-warm-foods-r1-r2/` |
| db-cache | ấm | GET /api/foods?categoryId=1 | 3 | 3.62 | 7.46 | 11.53 | 476.02 | 0.00% | 123.9 / 188.0% \| 1630 / 1638 | 1.3 / 13.0% \| 535 / 535 | 62.5 / 74.0% \| 71 / 88 | 48.3 / 63.9% \| 3042 / 3064 | `db-cache-warm-foods-r1-r3/` |
| db-cache | lạnh | GET /api/foods/1 | 1 | 2.21 | 4.98 | 11.22 | 481.67 | 0.00% | 46.7 / 355.0% \| 1478 / 1638 | 1.3 / 9.0% \| 529 / 529 | 29.7 / 44.0% \| 69 / 88 | 20.7 / 97.7% \| 2875 / 3063 | `db-cache-cold-food_detail-r1-r1/` |
| db-cache | lạnh | GET /api/foods/1 | 2 | 2.20 | 4.94 | 14.97 | 481.06 | 0.00% | 49.1 / 342.6% \| 1537 / 1659 | 1.4 / 7.9% \| 530 / 530 | 31.1 / 54.0% \| 69 / 87 | 21.6 / 99.3% \| 2941 / 3083 | `db-cache-cold-food_detail-r1-r2/` |
| db-cache | lạnh | GET /api/foods/1 | 3 | 2.17 | 4.75 | 10.10 | 482.02 | 0.00% | 46.0 / 353.5% \| 1504 / 1646 | 1.3 / 5.9% \| 531 / 531 | 29.7 / 45.0% \| 69 / 89 | 20.4 / 98.5% \| 2913 / 3081 | `db-cache-cold-food_detail-r1-r3/` |
| db-cache | ấm | GET /api/foods/1 | 1 | 2.18 | 4.41 | 6.95 | 484.08 | 0.00% | 34.4 / 88.0% \| 1633 / 1638 | 1.3 / 2.0% \| 534 / 534 | 28.6 / 42.0% \| 70 / 90 | 17.3 / 30.5% \| 3021 / 3050 | `db-cache-warm-food_detail-r1-r1/` |
| db-cache | ấm | GET /api/foods/1 | 2 | 2.13 | 4.13 | 6.58 | 484.33 | 0.00% | 35.0 / 71.0% \| 1647 / 1655 | 1.3 / 2.0% \| 534 / 534 | 29.5 / 48.0% \| 70 / 87 | 17.6 / 31.3% \| 3026 / 3056 | `db-cache-warm-food_detail-r1-r2/` |
| db-cache | ấm | GET /api/foods/1 | 3 | 2.17 | 4.35 | 6.74 | 483.99 | 0.00% | 34.5 / 97.0% \| 1627 / 1643 | 1.3 / 2.0% \| 535 / 535 | 28.8 / 55.0% \| 69 / 88 | 17.3 / 33.8% \| 3012 / 3050 | `db-cache-warm-food_detail-r1-r3/` |

> **Cửa sổ 60 giây đầu của lượt cache lạnh (`db-cache cold`, rút từ `k6.csv`)**:
> - `GET /api/foods?categoryId=1`: `p50 = 4.11 ms`, `p95 = 43.70 ms`, `p99 = 110.60 ms`, `max = 1732–1977 ms` (median của 3 lượt; các request đầu bị cache miss 901 món + JVM JIT warmup, đỉnh MySQL CPU lên `39.6–53.9%` trước khi về `~1%` ở 4 phút sau).
> - `GET /api/foods/1`: `p50 = 2.37 ms`, `p95 = 10.00 ms`, `p99 = 29.51 ms`, `max = 690–723 ms`.

| Mốc | Cache | Endpoint | Số lượt | p50/p95/p99 ms (median lượt) | RPS (median lượt) | HTTP lỗi % (median lượt) | CPU/RAM (median lượt) | Raw artifact |
|---|---|---|---:|---|---:|---:|---|---|
| base | N/A | GET /api/foods?categoryId=1 | 3 | 103.09 / 150.68 / 181.15 | 241.58 | 0.00% | Host CPU 99.2% \| Java 188.4% / 1703 MiB \| MySQL 184.5% / 531 MiB | `base-na-foods-r1-r1..r3/` |
| base | N/A | GET /api/foods/1 | 3 | 3.15 / 6.30 / 9.98 | 479.59 | 0.00% | Host CPU 33.0% \| Java 60.4% / 1671 MiB \| MySQL 35.9% / 533 MiB | `base-na-food_detail-r1-r1..r3/` |
| db | N/A | GET /api/foods?categoryId=1 | 3 | 82.01 / 125.10 / 157.95 | 268.83 | 0.00% | Host CPU 99.2% \| Java 165.1% / 1678 MiB \| MySQL 202.2% / 530 MiB | `db-na-foods-r1-r1..r3/` |
| db | N/A | GET /api/foods/1 | 3 | 3.47 / 6.33 / 10.14 | 477.78 | 0.00% | Host CPU 37.3% \| Java 67.6% / 1713 MiB \| MySQL 40.0% / 532 MiB | `db-na-food_detail-r1-r1..r3/` |
| db-cache | lạnh | GET /api/foods?categoryId=1 | 3 | 3.54 / 9.04 / 41.23 | 469.57 | 0.00% | Host CPU 49.5% \| Java 134.2% / 1512 MiB \| MySQL 1.4% / 528 MiB | `db-cache-cold-foods-r1-r1..r3/` |
| db-cache | ấm | GET /api/foods?categoryId=1 | 3 | 3.66 / 7.53 / 11.80 | 475.83 | 0.00% | Host CPU 48.3% \| Java 124.3% / 1630 MiB \| MySQL 1.3% / 534 MiB | `db-cache-warm-foods-r1-r1..r3/` |
| db-cache | lạnh | GET /api/foods/1 | 3 | 2.20 / 4.94 / 11.22 | 481.67 | 0.00% | Host CPU 20.7% \| Java 46.7% / 1504 MiB \| MySQL 1.3% / 530 MiB | `db-cache-cold-food_detail-r1-r1..r3/` |
| db-cache | ấm | GET /api/foods/1 | 3 | 2.17 / 4.35 / 6.74 | 484.08 | 0.00% | Host CPU 17.3% \| Java 34.5% / 1633 MiB \| MySQL 1.3% / 534 MiB | `db-cache-warm-food_detail-r1-r1..r3/` |
| db-cache-concurrency | lạnh | GET /api/foods?categoryId=1 | 3 | 3.35 / 7.89 / 37.47 | 471.15 | 0.00% | Host CPU 47.8% \| Java 132.2% / 1510 MiB \| MySQL 1.4% / 529 MiB | `byteme-db-cache-r1-benchmark-results (1)/results/db-cache/db-cache-cold-foods-r1-r1..r3/` |
| db-cache-concurrency | ấm | GET /api/foods?categoryId=1 | 3 | 3.42 / 6.87 / 11.01 | 477.35 | 0.00% | Host CPU 46.7% \| Java 122.4% / 1655 MiB \| MySQL 1.3% / 534 MiB | `byteme-db-cache-r1-benchmark-results (1)/results/db-cache/db-cache-warm-foods-r1-r1..r3/` |
| db-cache-concurrency | lạnh | GET /api/foods/1 | 3 | 1.90 / 4.08 / 10.77 | 483.42 | 0.00% | Host CPU 20.0% \| Java 46.3% / 1493 MiB \| MySQL 1.3% / 531 MiB | `byteme-db-cache-r1-benchmark-results (1)/results/db-cache/db-cache-cold-food_detail-r1-r1..r3/` |
| db-cache-concurrency | ấm | GET /api/foods/1 | 3 | 1.87 / 3.70 / 5.29 | 485.89 | 0.00% | Host CPU 16.7% \| Java 33.7% / 1655 MiB \| MySQL 1.3% / 536 MiB | `byteme-db-cache-r1-benchmark-results (1)/results/db-cache/db-cache-warm-food_detail-r1-r1..r3/` |

[`run-summary-template.csv`](run-summary-template.csv) lưu số liệu từng lượt; các bảng so sánh dùng median của ba lượt.

## Bảng so sánh các phiên bản (`base` → `db` → `db-cache` → `db-cache-concurrency`)

Các số liệu dưới đây dùng **median của 3 lượt** trên cùng cấu hình máy Kaggle (`4 vCPU`, `31.35 GiB RAM`, `50 VU`, `0.1s` pacing) và tập dữ liệu `6.000` món.

![P95 latency theo endpoint và trạng thái cache](read-p95-comparison.svg)

Biểu đồ dùng hai trục dọc riêng cho danh sách món và chi tiết món. Kết quả
`db-cache` là của SHA `02635a5`, không phải source cuối; xem giới hạn ở đầu báo cáo.

### 1. API đọc danh sách món (`GET /api/foods?categoryId=1`, ~901 món/response)

| Phiên bản | Cache | p50 (ms) | p95 (ms) | p99 (ms) | RPS | Java CPU avg | MySQL CPU avg | Host CPU avg | Thay đổi so với `base` (và mốc trước) |
|---|---|---:|---:|---:|---:|---:|---:|---:|---|
| `base` | N/A | 103.09 | 150.68 | 181.15 | 241.58 | 188.4% | 184.5% | 99.2% | Mốc nền |
| `db` | N/A | 82.01 | 125.10 | 157.95 | 268.83 | 165.1% | 202.2% | 99.2% | **p50 -20.4%**, **p95 -17.0%**, **RPS +11.3%** |
| `db-cache` | lạnh | 3.54 | 9.04 | 41.23 | 469.57 | 134.2% | 1.4% | 49.5% | So với `base`: **p50 -96.6%**, **p95 -94.0%**, **RPS +94.4%**; MySQL gần về 0% (60s đầu p99=110.6ms do miss/JIT) |
| `db-cache` | ấm | 3.66 | 7.53 | 11.80 | 475.83 | 124.3% | 1.3% | 48.3% | So với `base`: **p50 -96.4%**, **p95 -95.0%**, **p99 -93.5%**, **RPS +97.0%**; so với `db`: **p50 -95.5%**, **RPS +77.0%** |
| `db-cache-concurrency` | lạnh | 3.35 | 7.89 | 37.47 | 471.15 | 132.2% | 1.4% | 47.8% | HTTP lỗi 0%; rút từ `pidstat`/`mpstat` batch 2026-12-08 |
| `db-cache-concurrency` | ấm | 3.42 | 6.87 | 11.01 | 477.35 | 122.4% | 1.3% | 46.7% | HTTP lỗi 0%; rút từ `pidstat`/`mpstat` batch 2026-12-08 |

### 2. API đọc chi tiết món (`GET /api/foods/1`)

| Phiên bản | Cache | p50 (ms) | p95 (ms) | p99 (ms) | RPS | Java CPU avg | MySQL CPU avg | Host CPU avg | Thay đổi so với `base` |
|---|---|---:|---:|---:|---:|---:|---:|---:|---|
| `base` | N/A | 3.15 | 6.30 | 9.98 | 479.59 | 60.4% | 35.9% | 33.0% | Mốc nền |
| `db` | N/A | 3.47 | 6.33 | 10.14 | 477.78 | 67.6% | 40.0% | 37.3% | Tương đương (bị chặn trần pacing `0.1s` ở 50 VU) |
| `db-cache` | lạnh | 2.20 | 4.94 | 11.22 | 481.67 | 46.7% | 1.3% | 20.7% | **p50 -30.2%**, **MySQL CPU 35.9% → 1.3%**, **Host CPU -37.3%** |
| `db-cache` | ấm | 2.17 | 4.35 | 6.74 | 484.08 | 34.5% | 1.3% | 17.3% | **p50 -31.1%**, **p99 -32.5%**, **Java CPU -42.9%**, **MySQL CPU → 1.3%** |
| `db-cache-concurrency` | lạnh | 1.90 | 4.08 | 10.77 | 483.42 | 46.3% | 1.3% | 20.0% | HTTP lỗi 0%; rút từ `pidstat`/`mpstat` batch 2026-12-08 |
| `db-cache-concurrency` | ấm | 1.87 | 3.70 | 5.29 | 485.89 | 33.7% | 1.3% | 16.7% | HTTP lỗi 0%; rút từ `pidstat`/`mpstat` batch 2026-12-08 |

### 3. Checkout đồng thời (`POST /api/orders`, 50 VU cùng đặt 1 món `stock=10`)

| Phiên bản | p50 / p95 / p99 (ms, median) | RPS (median) | 201 thành công (3 lượt) | 409 thiếu kho (3 lượt) | Lỗi deadlock 409 (3 lượt) | `final_stock` (3 lượt) | Tính đúng giao dịch |
|---|---|---:|---|---|---|---|---|
| `base` | 1130.92 / 1157.41 / 1164.91 | 7.01 | `2 / 1 / 1` | `0 / 0 / 0` | `48 / 49 / 49` | `9 / 9 / 9` | **FAIL** (Deadlock 1213 + Lost Update ở r1) |
| `db` | 1305.00 / 1351.01 / 1358.03 | 6.67 | `1 / 2 / 1` | `0 / 0 / 0` | `49 / 48 / 49` | `9 / 9 / 9` | **FAIL** (Chưa bật concurrency control; Deadlock 1213 + Lost Update ở r2) |
| `db-cache` | 1450.85 / 1493.38 / 1502.47 | 6.48 | `1 / 1 / 1` | `0 / 0 / 0` | `49 / 49 / 49` | `9 / 9 / 9` | **FAIL** (Chạy với `concurrency-control=false` cho A/B; Deadlock 1213 trên 49 request) |
| `db-cache-concurrency` | 1408.61 / 1587.46 / 1613.04 | 6.45 | `10 / 10 / 10` | `40 / 40 / 40` | `0 / 0 / 0` | `0 / 0 / 0` | **PASS** (3/3 lượt; audit correctness đạt) |

## Tham khảo từ baseline cũ trong repo (không thay cho kết quả mới)

`team/member-1-db/results/phase1-baseline/k6-summary.txt` ghi một workload **hỗn hợp** cũ: 500 VU tối đa, gọi menu/search/cart/login. Summary có 18.029 request, khoảng 99,48 RPS, median 1,15 s, p95 8,55 s, p99 10,02 s và HTTP failure 0%. CPU/RAM không được lưu; CSV thô không có trong repo. Báo cáo cũ ghi commit `ed8be73`, không phải commit nền hiện tại. Vì endpoint, commit, schema và workload khác nhau, các số này chỉ là bối cảnh.

## EXPLAIN và thay đổi DB

### Truy vấn đã rà từ mã nguồn

| API | Repository/service hiện tại | Lọc và sắp xếp |
|---|---|---|
| GET /api/foods | `FoodRepository` (`findAllActiveDtos()` / `findActiveDtosByCategoryId()`) | Mốc `db` tách riêng query có/không `categoryId`, dùng DTO projection `FoodDto` và chỉ kiểm tra `categoryRepository.existsById` khi kết quả rỗng. Mốc `db-cache` bọc `@Cacheable("active-foods")` bên ngoài transaction. |
| GET /api/foods/{id} | `FoodService.getFoodById` → `FoodRepository.findActiveDtoById(id)` | Mốc `db` lọc `status = 'ACTIVE'` ngay trong câu query PK `id`. Mốc `db-cache` bọc `@Cacheable("active-food-details")`. |
| GET /api/foods/search | `FoodRepository.searchAllActiveDtos` / `searchActiveDtosByCategoryId` | Bỏ `LOWER(...)` thừa trên cột `utf8mb4_0900_as_ci`; tách nhánh có/không `categoryId`; giữ `%keyword%` `ORDER BY id`. |
| GET /api/orders | `OrderService.list` → `OrderRepository` | Mốc `db` thêm composite index `(user_id, created_at DESC, id DESC)` và `(status, created_at DESC, id DESC)`, tách query tránh `(:param IS NULL OR ...)` và tải batch `items` để tránh N+1. |

| Mốc | Query | Access/type | Rows ước tính / thực tế | Index dùng | Extra | Bằng chứng |
|---|---|---|---:|---|---|---|
| base | Foods list không category (`6.000` món) | `index` (quét toàn bộ PK) | `5.898` ước tính / `6.000` đọc, `5.399` trả | `PRIMARY(id)` | Không filesort; lọc `status = 'ACTIVE'` sau khi đọc (`cost=614`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-foods.txt) |
| base | Foods list `categoryId=1` | `ref` | `1.001` đọc, `901` trả | `fk_foods_category(category_id)` | Không filesort; đọc cả `INACTIVE` rồi mới lọc `status` (`actual time ~3.3ms`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-foods.txt) |
| base | Food detail `id=1` | `const` | `1` / `1` | `PRIMARY(id)` | Tra cứu 1 dòng theo PK (`actual time ~0.00017ms`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-foods.txt) |
| base | Foods search `categoryId=1, q='pho'` | `ref` | `1.001` ước tính | `fk_foods_category(category_id)` | Không filesort; `LOWER(...) LIKE '%pho%'` lọc tuần tự sau lookup | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-foods.txt) |
| base | Orders list (employee queue, `8` dòng seed) | `ALL` (table scan) | `8` đọc, `5` trả | Không có | `using_filesort=true` (`ORDER BY created_at DESC, id DESC`); `sort_cost=4.00/5.05` | [`explain-orders.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-orders.txt) |
| base | Orders list (customer `user_id=4`, `8` dòng seed) | `ref` | `3` / `3` | `fk_orders_user(user_id)` | `using_filesort=true` (`ORDER BY created_at DESC, id DESC`) | [`explain-orders.txt`](../../../team/member-1-db/results/phase2/explain/base/explain-orders.txt) |
| db | Foods list không category (`6.000` món) | `index` (quét toàn bộ PK) | `5.895` ước tính / `6.000` đọc, `5.399` trả | `PRIMARY(id)` | Giữ nguyên PK scan theo `ORDER BY id` (`actual time ~8.92ms`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-foods.txt) |
| db | Foods list `categoryId=1` | `ref` | **`901` đọc, `901` trả (`filtered=100%`)** | **`idx_foods_category_status(category_id, status)`** | **Không đọc thừa 100 dòng `INACTIVE`**; không filesort (`actual time ~3.17ms`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-foods.txt) |
| db | Food detail `id=1` | `const` | `1` / `1` | `PRIMARY(id)` | Tra cứu 1 dòng theo PK (`actual time ~0.00014ms`) | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-foods.txt) |
| db | Foods search `categoryId=1, q='pho'` | `ref` | `901` ước tính (`filtered=100%`) | `idx_foods_category_status(category_id, status)` | Đã thu hẹp đúng tập `ACTIVE`; vẫn lọc chuỗi `%pho%` trên 901 dòng | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-foods.txt) |
| db | Orders list (employee queue, `8` dòng seed) | **`range`** (hết `ALL`) | `5` đọc, `5` trả | **`idx_orders_status_created_id`** | Đã tránh full table scan; còn `using_filesort=true` do `status IN (...)` | [`explain-orders.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-orders.txt) |
| db | Orders list (customer `user_id=4`, `8` dòng seed) | `ref` | `3` / `3` | **`idx_orders_user_created_id`** | **Hết filesort (`using_filesort=false`)**, đọc theo thứ tự `created_at DESC, id DESC` | [`explain-orders.txt`](../../../team/member-1-db/results/phase2/explain/db/explain-orders.txt) |
| db-cache | Cùng bộ truy vấn khi cache miss | Giữ nguyên plan mốc `db` | `901/901` (`categoryId=1`), `1/1` (`id=1`) | `idx_foods_category_status` / `PRIMARY` | Không thay đổi index/query ở tầng DB; cache hit bỏ qua hoàn toàn truy vấn MySQL | [`explain-foods.txt`](../../../team/member-1-db/results/phase2/explain/db-cache/explain-foods.txt), [`explain-orders.txt`](../../../team/member-1-db/results/phase2/explain/db-cache/explain-orders.txt) |

## Checkout các batch trước — latency, throughput và correctness

Các dòng dưới đây là kết quả batch cũ, trước batch bổ sung ngày 2026-12-08. Kết quả checkout mới cùng audit correctness được ghi ở đầu báo cáo; không gộp hai workload vì profile chạy khác nhau.

| Mốc | Lượt | VU | p50/p95/p99 (ms) | RPS (checkout iter/s) | HTTP/transport lỗi | 201 thành công | 409 thiếu kho | Lỗi bất ngờ (409 Deadlock 1213) | Correctness invariants | Snapshot restore |
|---|---:|---:|---|---:|---:|---:|---:|---:|---|---|
| base | 1 | 50 | 1148.20 / 1168.48 / 1169.24 | 6.97 | 0.00% (k6 coi 409 là expected) | 2 | 0 | 48 | **FAIL** — 2 đơn tạo (`qty=2`) nhưng `final_stock=9` (Lost Update); 48 lỗi Deadlock 1213 | PASS (`50/50/50/10`) |
| base | 2 | 50 | 1116.87 / 1139.15 / 1140.06 | 7.06 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (còn 9 tồn kho không bán được) | PASS (`50/50/50/10`) |
| base | 3 | 50 | 1130.92 / 1157.41 / 1164.91 | 7.01 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (còn 9 tồn kho không bán được) | PASS (`50/50/50/10`) |
| db | 1 | 50 | 1305.00 / 1351.01 / 1358.03 | 6.82 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (lưu dưới `base-checkout-r1-r1/`) | PASS (`50/50/50/10`) |
| db | 2 | 50 | 1266.79 / 1296.64 / 1305.24 | 6.67 | 0.00% (k6 coi 409 là expected) | 2 | 0 | 48 | **FAIL** — 2 đơn tạo (`qty=2`) nhưng `final_stock=9` (Lost Update); 48 lỗi Deadlock 1213 (lưu dưới `base-checkout-r1-r2/`) | PASS (`50/50/50/10`) |
| db | 3 | 50 | 1363.86 / 1397.14 / 1405.21 | 6.65 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (lưu dưới `base-checkout-r1-r3/`) | PASS (`50/50/50/10`) |
| db-cache | 1 | 50 | 1450.85 / 1493.38 / 1502.47 | 5.51 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (`concurrency-control=false`) | PASS (`50/50/50/10`) |
| db-cache | 2 | 50 | 1475.72 / 1514.05 / 1528.29 | 6.49 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (`concurrency-control=false`) | PASS (`50/50/50/10`) |
| db-cache | 3 | 50 | 1391.85 / 1422.42 / 1427.58 | 6.48 | 0.00% (k6 coi 409 là expected) | 1 | 0 | 49 | **FAIL** — Chỉ tạo 1 đơn (`final_stock=9`); 49 lỗi Deadlock 1213 (`concurrency-control=false`) | PASS (`50/50/50/10`) |
| db-cache-concurrency | 1 | 50 | 1449.41 / 1599.12 / 1613.04 | 6.45 | 0.00% (409 hết hàng là expected) | 10 | 40 | 0 | **PASS** — `final_stock=0`; không trùng đơn, thiếu item hay sai snapshot | PASS |
| db-cache-concurrency | 2 | 50 | 1395.52 / 1586.50 / 1597.14 | 6.50 | 0.00% (409 hết hàng là expected) | 10 | 40 | 0 | **PASS** — `final_stock=0`; không trùng đơn, thiếu item hay sai snapshot | PASS |
| db-cache-concurrency | 3 | 50 | 1408.61 / 1587.46 / 1617.84 | 6.03 | 0.00% (409 hết hàng là expected) | 10 | 40 | 0 | **PASS** — `final_stock=0`; không trùng đơn, thiếu item hay sai snapshot | PASS |

Kỳ vọng fixture mỗi lượt: 50 customer riêng, mỗi giỏ một đơn vị cùng món, stock đầu=10; 10 checkout hợp lệ và 40 bị từ chối thiếu hàng. Ở `base`, `db` và `db-cache` (chạy A/B với `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false`), `checkout_unexpected_status` phản ánh 48–49 request trả HTTP 409 từ `GlobalErrors` do InnoDB `SQL Error: 1213, SQLState: 40001` (`Deadlock found when trying to get lock`), không phải `409 INSUFFICIENT_STOCK`.

## Thay đổi và sai khác môi trường

| Mốc/lượt | Thay đổi app/DB/cache/concurrency | Commit/schema/data hash | CPU/RAM Kaggle thực tế | Java/MySQL/k6 | Sai khác và ảnh hưởng |
|---|---|---|---|---|---|
| base (`r1`) | Không đổi app/schema/query (`BASE_COMMIT`) | `510f6415b6af535ceec77213f0b0c7d5082123f7`; schema `eff58721...`; seed `b7d75021...`; foods `0b6fcbfe...` | 4 vCPU (`Xeon 2.20GHz`), 31.35 GiB RAM | Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0` | Notebook sửa khởi động trực tiếp `mysqld` trên Ubuntu 24.04 và cú pháp CTE `checkout-fixture.sql`; không ảnh hưởng ứng dụng hay dataset |
| db (`r1`) | Thêm `idx_foods_category_status`, `idx_orders_user_created_id`, `idx_orders_status_created_id`; DTO projection + bỏ query `existsById` dư thừa cho `/api/foods`; gộp fetch `items` đơn hàng | `f45d5b7a793d84574d3594c72057bfc75cc57f37`; schema `5fffcfd9...`; seed `b7d75021...`; foods `0b6fcbfe...`; jar `52459a6c...` | 4 vCPU (`Xeon 2.20GHz`), 31.34–31.39 GiB RAM | Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0` | Phần cứng và công cụ khớp `base`. Cell 4/5 lưu 3 lượt checkout của `db` dưới `results/base/base-checkout-r1-r1..r3` do biến `MILESTONE` còn nhãn `'base'`, nhưng `environment.txt` xác nhận chạy trên `f45d5b7...` |
| db-cache (`r1`) | Bật Caffeine cache (`active-foods`, `active-food-details`, `maximumSize=1000`, TTL `5m`, `TransactionAwareCacheManagerProxy`, `@EnableCaching(HIGHEST_PRECEDENCE)`) + evict khi tạo/sửa/xóa món và đặt/hủy đơn; đặt `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false` khi đo mốc này | `02635a579fb852c894929751167ef0cc393d171d`; schema `9298226e...`; seed `b7d75021...`; foods `0b6fcbfe...`; jar `d1b0fe49...` | 4 vCPU (`Xeon 2.20GHz`), 31.34–31.37 GiB RAM | Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0` | Phần cứng, seed, dataset và phiên bản công cụ khớp `base` & `db`. Schema đã chứa bảng `checkout_idempotency` nhưng nhánh kiểm soát đồng thời tắt qua flag để tách riêng hiệu quả cache |
| db-cache-concurrency (`r1`, 2026-12-08 UTC) | Đã đo cold/warm read và checkout đồng thời; 3/3 lượt checkout đạt invariant | `02635a579fb852c894929751167ef0cc393d171d`; schema `9298226e...`; jar `46e75367...`; dữ liệu như batch db-cache | 4 vCPU (`Xeon 2.20GHz`), khoảng 31 GiB RAM | Java `21.0.13.1`, MySQL `8.4.13`, k6 `v2.4.0` | `environment.txt` không lưu giá trị cờ concurrency; `application.jar` (`46e75367...`) khác bản `d1b0fe49...` của batch 2026-12-05; phân loại milestone theo nguồn gốc thư mục benchmark đã xác nhận |

## Nhận định hiện tại

1. **Mốc `db` cải thiện bước đầu cho đọc danh sách, nhưng CPU vẫn nghẽn ở 99.2%**:
   - `GET /api/foods?categoryId=1`: `p50` giảm từ `103.09 ms` xuống `82.01 ms` (-20.4%), RPS tăng `241.58 -> 268.83` (+11.3%). Tuy nhiên mỗi request vẫn phải lấy ~901 dòng từ MySQL nên cả 4 vCPU vẫn bão hòa (~99.2%).
2. **Mốc `db-cache` tạo bước nhảy vọt cho cả độ trễ lẫn tài nguyên hệ thống**:
   - Với `GET /api/foods?categoryId=1` (trạng thái `warm`), `p50` giảm từ **`82.01 ms -> 3.66 ms` (-95.5% so với `db`, -96.4% so với `base`)**, `p95` giảm **`125.10 -> 7.53 ms`**, `p99` giảm **`157.95 -> 11.80 ms`**, RPS tăng gần gấp đôi lên **`475.83 req/s`** (tiệm cận trần pacing `0.1s` của 50 VU).
   - **MySQL CPU gần như biến mất** (từ **`202.2%` xuống `1.3%`**), giải phóng **Host CPU từ `99.2%` xuống `48.3%`** cho `foods` và từ **`37.3%` xuống `17.3%`** cho `food_detail`.
   - So sánh `cold` vs `warm` thể hiện rõ chi phí cache miss + JIT ở **60 giây đầu** (`foods` `cold` 60s đầu có `p99 = 110.60 ms`, `max = 1.7–2.0s`; cả 5 phút `p99 = 41.23 ms`, còn khi `warm` `p99` ổn định ở `11.80 ms`).
3. **Mốc `db-cache-concurrency` đã qua kiểm tra checkout trong batch ngày 2026-12-08**:
   - Cả ba lượt đều tạo 10 đơn, từ chối đúng 40 checkout thiếu hàng, không có Deadlock 1213; `final_stock=0`. Audit xác nhận giỏ, items, không trùng đơn và snapshot đều đúng. Các dòng cũ bị Deadlock thuộc batch `db-cache` trước đó; không còn là trạng thái mới nhất của mốc concurrency.
