# Bàn giao Thành viên 1 — T1 Final và EXPLAIN

## Phạm vi và trạng thái

Đã hoàn thành T1 trên code Final `8e27268c2ca49f76d2b2cb2f14199d8852bc7590` với cache mặc định bật: 3 lượt cho mỗi endpoint, workload 50 VU, pacing 100 ms, warm-up 2 phút, đo 5 phút. Cùng batch đã chạy EXPLAIN/EXPLAIN ANALYZE trên Final cho các query foods/orders trong fixture benchmark. Base có sẵn ba lượt/endpoint trong `kaggle/results/phase2/run-summary-template.csv`; không chạy lại Base.

## Kết quả từng lượt

| Endpoint | Run | Thời điểm UTC | Requests | p50 / p95 / p99 (ms) | RPS | HTTP errors | Checks pass/fail | Dropped iterations |
|---|---|---|---:|---:|---:|---:|---:|---|
| `/api/foods?categoryId=1` | 1 | 13:58:35–14:05:38 | 143,355 | 3.620 / 6.419 / 10.185 | 477.68 | 0 | 143,355 / 0 | Không được ghi nhận |
| | 2 | 14:07:53–14:14:56 | 141,874 | 4.205 / 9.298 / 15.547 | 472.75 | 0 | 141,874 / 0 | Không được ghi nhận |
| | 3 | 14:17:12–14:24:15 | 143,340 | 3.625 / 6.447 / 9.621 | 477.63 | 0 | 143,340 / 0 | Không được ghi nhận |
| `/api/foods/1` | 1 | 14:26:36–14:33:39 | 144,972 | 2.537 / 4.691 / 7.132 | 483.13 | 0 | 144,972 / 0 | Không được ghi nhận |
| | 2 | 14:35:55–14:42:57 | 144,887 | 2.546 / 4.786 / 7.674 | 482.85 | 0 | 144,887 / 0 | Không được ghi nhận |
| | 3 | 14:45:18–14:52:21 | 144,870 | 2.587 / 4.705 / 7.056 | 482.73 | 0 | 144,870 / 0 | Không được ghi nhận |

Thời điểm trong bảng là 09/12/2026 UTC. Median Final: danh mục p50/p95/p99 `3.625/6.447/10.185 ms`, 477.63 RPS; chi tiết `2.546/4.705/7.132 ms`, 482.85 RPS. Từng lượt đều 0 HTTP errors và toàn bộ checks pass.

## So sánh Base–Final

| Endpoint | Base median p50 / p95 / p99 (ms) | Final median p50 / p95 / p99 (ms) | Base → Final RPS |
|---|---:|---:|---:|
| `/api/foods?categoryId=1` | 103.09 / 150.68 / 181.15 | 3.625 / 6.447 / 10.185 | 241.58 → 477.63 |
| `/api/foods/1` | 3.15 / 6.30 / 9.98 | 2.546 / 4.705 / 7.132 | 479.59 → 482.85 |

Base được chạy 02/12, Final 09/12 ở session khác. Raw Base và hash runner gốc không có trong workspace; do đó xem đây là đối chiếu giữa các batch cùng workload/config đã ghi, không phải phép đo ghép cặp trong cùng phiên. Final bật cache mặc định nên số đo thể hiện thay đổi tổng thể của code Final, không phân tách mức đóng góp của DB và cache.

## Provenance / môi trường

- Java `21.0.13.1`; k6 `v2.4.0`; MySQL Server `8.4.13`.
- Kaggle Linux, 4 vCPU, khoảng 31 GiB RAM; tài nguyên host và tiến trình Java/MySQL/k6 có `host-mpstat.txt`, `host-vmstat.txt`, `*-pidstat.txt` trong từng run folder.
- Dataset foods: 6.000 dòng, 5.399 ACTIVE. Schema SHA-256 `f795d1c824eb3b9e4262d4c90521d6650a1e3aba5f75d21f42d5ee319c217d91`; seed SHA-256 `b7d7502195086b9c0e728b4085f9a5035c8575e50773ff98d3e7408dda155c4e`; generated foods SQL SHA-256 `0b6fcbfe9c54739e739fc1316eedb835438701cb738cf00dd3bc9dbf5b1373c5`.
- JAR SHA-256 `3164605c1151d4351f99d972cf2e7b4e39a59da9dc1614daa58bdb2273bec978`.
- k6 runner `foods_read.js` SHA-256 `4f77d11ff21d5d90554b980990a5223cf44e019a1ea42b422ae703106843954a`; benchmark YAML SHA-256 `036eb47821f08bcac1b4fef09883ba75145d0538aeb190d8a25817bbfca4357a`; `run-read.sh` SHA-256 `f983bae6f489b4486db020e8ec3ef84d767f7a0ada4a4027de8ab0a81624d5be`.
- Health-before: `UP` cho cả sáu lượt. Health-after không được thu. `dropped_iterations` không xuất hiện trong summary, vì vậy ghi không được ghi nhận thay vì giả định bằng 0.
- Mỗi `environment.txt` ghi commit Final, timestamp, cấu hình, phiên bản và hashes. JSON máy đọc được: [manifest.json](manifest.json).

## EXPLAIN trên Final

File [explain-foods.txt](results/explain/db-cache-concurrency/explain-foods.txt) có EXPLAIN JSON và EXPLAIN ANALYZE cho các query foods. Với danh mục 1 và ACTIVE, Final dùng `idx_foods_category_status`, đọc/trả 901 dòng, không filesort; EXPLAIN ANALYZE khoảng 2.82 ms. Không lọc category, optimizer scan PRIMARY 6.000 dòng để trả 5.399 ACTIVE. Food detail dùng PRIMARY, một dòng. Fixture correctness khớp 901/901 ID; inactive detail trả 404.

File [explain-orders.txt](results/explain/db-cache-concurrency/explain-orders.txt) có query employee queue và customer history. Queue dùng `idx_orders_status_created_id`, range scan 5 rows rồi filesort; history dùng `idx_orders_user_created_id` và không filesort. Fixture orders chỉ có 8 rows, nên đây là xác nhận query plan trên fixture, chưa phải bằng chứng hiệu năng orders quy mô lớn.

## Raw và logs

Sáu raw k6 CSV đã được gzip losslessly thành `k6.csv.gz` để phù hợp dung lượng Git. Mỗi thư mục run giữ `summary.json`, `environment.txt`, `health-before.json`, `k6.log`, `server.log`, `warmup.log`, host/process resource samples; checksum SHA-256 và kích thước file nén được ghi trong manifest. EXPLAIN artifacts và fixture correctness nằm ở `results/explain/db-cache-concurrency/`.
