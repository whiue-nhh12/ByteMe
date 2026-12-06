# Báo cáo benchmark cache thực đơn

## 1. Mục tiêu và phạm vi

Báo cáo phân tích sáu lượt benchmark trong `benchmark-results.zip`: ba lượt cache bật (`cache-on`, backend `APP_CACHE_ENABLED=true`) và ba lượt cache tắt (`cache-off`, backend `APP_CACHE_ENABLED=false`). So sánh chính dùng các custom Trend metrics của k6 trong `phase=measure`: `menu_all_duration`, `menu_category_duration`, `food_detail_duration`.

Các tệp CSV giữ từng observation; mỗi request đo đúng một endpoint trong workload 40% toàn menu, 30% danh mục, 30% chi tiết món. Summary JSON, CSV và backend log gốc được giữ nguyên trong ZIP.

## 2. Cách tính và cách đọc số liệu

- Đơn vị latency là millisecond (ms). Script khai báo các custom Trend là time metrics và đưa `response.timings.duration` vào Trend.
- Mỗi bảng latency báo thống kê của raw observations theo từng lượt và phase: min, median, average, p90, p95, p99, max. Phân vị được tính trên mẫu đã sắp xếp, nội suy tuyến tính.
- Median p95 của ba lượt là median của ba p95 riêng lẻ. Phần trăm giảm p95 = `(median p95 cache-off - median p95 cache-on) / median p95 cache-off * 100`.
- Summary JSON được k6 xuất bằng định dạng `--summary-export` cũ. Trong định dạng này, `thresholds` là cờ “threshold có bị vượt không”: `false` nghĩa là không bị vượt, tức đạt; `true` mới là vượt/không đạt. Vì vậy các giá trị `false` trong sáu summary là PASS. [Grafana k6 community giải thích quy ước boolean của summary export](https://community.grafana.com/t/summary-export-command/98472).
- `http_req_failed` là Rate metric; trường `fails` của metric này đếm observation có giá trị false, không phải số request HTTP lỗi. Dùng `value` của Rate và status trong CSV để xác định lỗi thực tế. [Tài liệu Grafana k6 mô tả summary metrics](https://grafana.com/docs/k6/latest/results-output/end-of-test/custom-summary/).

## 3. Tính hợp lệ và lượng tải thực tế

Tất cả sáu lượt đạt các điều kiện kiểm tra trong script:

- Cả threshold `http_req_failed{scenario:...}`, `checks{scenario:...}` và `dropped_iterations{scenario:...}` ở warmup lẫn measure đều được summary đánh dấu `false` (không vượt threshold).
- Checks trả HTTP 200, không có check fail. CSV không có HTTP status từ 400 trở lên; `http_req_failed` có `value=0`.
- Summary ghi `dropped_iterations=0` ở cả warmup và measure.
- Backend khởi động thành công trong cả sáu log; không thấy ERROR hoặc Exception. Năm log có dòng shutdown hoàn tất; `server-uncached-r3.log` kết thúc trước dòng shutdown, nhưng không có ERROR/Exception trong log.

Theo xác nhận của bạn, `RATE=30` được chọn vì chạy ở 50 RPS khiến CPU Kaggle mất kiểm soát. Dữ liệu CSV phù hợp với cấu hình đó: measure có 9.000 hoặc 9.001 iterations trong 300 giây (xấp xỉ 30 iterations/giây); warmup có 1.500 hoặc 1.501 iterations trong 60 giây (xấp xỉ 25 iterations/giây). Không có dropped iteration, nên tải 30 RPS đã được duy trì trong các lượt đo.

Mỗi summary có thêm 20 HTTP requests ở `setup` (health và preflight), ngoài các request warmup/measure trong bảng dưới.

| Chế độ | Lượt | Phase | Iterations / HTTP requests | Checks đạt/trượt | HTTP lỗi | Dropped | Threshold |
|---|---|---|---:|---:|---:|---:|---|
| Bật | r1 | warmup | 1501 | 1501/0 | 0 | 0 | PASS |
| Bật | r1 | measure | 9001 | 9001/0 | 0 | 0 | PASS |
| Bật | r2 | warmup | 1501 | 1501/0 | 0 | 0 | PASS |
| Bật | r2 | measure | 9001 | 9001/0 | 0 | 0 | PASS |
| Bật | r3 | warmup | 1500 | 1500/0 | 0 | 0 | PASS |
| Bật | r3 | measure | 9001 | 9001/0 | 0 | 0 | PASS |
| Tắt | r1 | warmup | 1501 | 1501/0 | 0 | 0 | PASS |
| Tắt | r1 | measure | 9000 | 9000/0 | 0 | 0 | PASS |
| Tắt | r2 | warmup | 1500 | 1500/0 | 0 | 0 | PASS |
| Tắt | r2 | measure | 9000 | 9000/0 | 0 | 0 | PASS |
| Tắt | r3 | warmup | 1501 | 1501/0 | 0 | 0 | PASS |
| Tắt | r3 | measure | 9001 | 9001/0 | 0 | 0 | PASS |

## 4. Cache bật: latency theo lượt

Dữ liệu chỉ từ `phase=measure`; endpoint samples trong từng lượt lần lượt là 3.601 toàn menu, 2.700 danh mục, 2.700 chi tiết món.

| Lượt | Endpoint | N | Min | Median | Avg | p90 | p95 | p99 | Max |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| r1 | Toàn menu | 3601 | 6.934 | 10.795 | 10.130 | 11.747 | 12.134 | 14.136 | 65.835 |
| r1 | Danh mục | 2700 | 2.557 | 3.325 | 3.383 | 3.951 | 4.115 | 4.507 | 13.594 |
| r1 | Chi tiết món | 2700 | 1.583 | 2.041 | 2.095 | 2.382 | 2.504 | 2.720 | 53.464 |
| r2 | Toàn menu | 3601 | 6.767 | 9.971 | 9.854 | 11.699 | 12.169 | 16.471 | 60.463 |
| r2 | Danh mục | 2700 | 2.523 | 3.267 | 3.351 | 3.859 | 4.035 | 4.353 | 56.145 |
| r2 | Chi tiết món | 2700 | 1.607 | 2.036 | 2.070 | 2.416 | 2.520 | 2.786 | 6.120 |
| r3 | Toàn menu | 3601 | 6.925 | 10.740 | 10.294 | 12.195 | 12.709 | 15.169 | 47.154 |
| r3 | Danh mục | 2700 | 2.579 | 3.264 | 3.367 | 3.919 | 4.089 | 4.405 | 14.535 |
| r3 | Chi tiết món | 2700 | 1.618 | 2.062 | 2.088 | 2.356 | 2.456 | 2.686 | 8.462 |

## 5. Cache tắt: latency theo lượt

Dữ liệu chỉ từ `phase=measure`; endpoint samples trong từng lượt là 3.600 hoặc 3.601 toàn menu, 2.700 danh mục, 2.700 chi tiết món.

| Lượt | Endpoint | N | Min | Median | Avg | p90 | p95 | p99 | Max |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| r1 | Toàn menu | 3600 | 26.588 | 31.557 | 33.130 | 37.779 | 42.777 | 67.367 | 143.314 |
| r1 | Danh mục | 2700 | 7.857 | 9.209 | 9.325 | 9.979 | 10.456 | 12.429 | 44.466 |
| r1 | Chi tiết món | 2700 | 2.094 | 2.816 | 2.852 | 3.365 | 3.508 | 3.991 | 8.839 |
| r2 | Toàn menu | 3600 | 26.644 | 31.928 | 33.184 | 38.041 | 42.960 | 58.121 | 118.814 |
| r2 | Danh mục | 2700 | 8.089 | 9.418 | 9.513 | 10.159 | 10.612 | 12.540 | 20.104 |
| r2 | Chi tiết món | 2700 | 2.107 | 2.892 | 2.934 | 3.379 | 3.494 | 3.805 | 5.840 |
| r3 | Toàn menu | 3601 | 26.774 | 32.496 | 33.679 | 39.461 | 43.629 | 58.697 | 93.177 |
| r3 | Danh mục | 2700 | 8.069 | 9.323 | 9.439 | 10.091 | 10.532 | 12.653 | 49.613 |
| r3 | Chi tiết món | 2700 | 2.192 | 2.838 | 2.893 | 3.335 | 3.462 | 3.701 | 12.365 |

## 6. So sánh p95

| Endpoint | p95 bật r1 / r2 / r3 | Median p95 bật | p95 tắt r1 / r2 / r3 | Median p95 tắt | Giảm p95 |
|---|---|---:|---|---:|---:|
| Toàn menu | 12.134 / 12.169 / 12.709 | 12.169 ms | 42.777 / 42.960 / 43.629 | 42.960 ms | 71.7% |
| Danh mục | 4.115 / 4.035 / 4.089 | 4.089 ms | 10.456 / 10.612 / 10.532 | 10.532 ms | 61.2% |
| Chi tiết món | 2.504 / 2.520 / 2.456 | 2.504 ms | 3.508 / 3.494 / 3.462 | 3.494 ms | 28.3% |

## 7. Warmup latency theo lượt

Warmup được báo riêng để không trộn với kết quả chính của measure.

| Chế độ | Lượt | Endpoint | N | Min | Median | Avg | p90 | p95 | p99 | Max |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Bật | r1 | Toàn menu | 800 | 7.786 | 12.092 | 12.319 | 14.910 | 16.325 | 25.114 | 47.558 |
| Bật | r1 | Danh mục | 401 | 3.438 | 4.643 | 4.703 | 5.455 | 5.809 | 6.436 | 7.956 |
| Bật | r1 | Chi tiết món | 300 | 2.735 | 3.319 | 3.343 | 3.702 | 3.837 | 4.132 | 4.745 |
| Bật | r2 | Toàn menu | 800 | 7.822 | 12.006 | 12.179 | 14.810 | 16.250 | 22.354 | 46.158 |
| Bật | r2 | Danh mục | 401 | 3.466 | 4.757 | 4.818 | 5.713 | 5.983 | 6.777 | 7.277 |
| Bật | r2 | Chi tiết món | 300 | 2.788 | 3.430 | 3.463 | 3.885 | 4.085 | 4.387 | 5.186 |
| Bật | r3 | Toàn menu | 800 | 7.856 | 12.524 | 12.654 | 15.244 | 16.792 | 26.768 | 48.472 |
| Bật | r3 | Danh mục | 400 | 3.352 | 4.759 | 4.800 | 5.660 | 5.995 | 6.622 | 7.879 |
| Bật | r3 | Chi tiết món | 300 | 2.716 | 3.342 | 3.395 | 3.708 | 3.870 | 4.483 | 7.492 |
| Tắt | r1 | Toàn menu | 800 | 27.571 | 34.250 | 39.613 | 45.054 | 64.571 | 151.486 | 272.943 |
| Tắt | r1 | Danh mục | 401 | 9.061 | 11.102 | 11.231 | 12.975 | 13.634 | 14.707 | 21.476 |
| Tắt | r1 | Chi tiết món | 300 | 3.932 | 4.564 | 4.597 | 5.015 | 5.183 | 5.890 | 6.934 |
| Tắt | r2 | Toàn menu | 800 | 27.553 | 34.359 | 42.453 | 46.156 | 89.140 | 212.784 | 247.474 |
| Tắt | r2 | Danh mục | 400 | 8.692 | 11.011 | 11.313 | 12.763 | 13.375 | 15.902 | 55.638 |
| Tắt | r2 | Chi tiết món | 300 | 3.808 | 4.462 | 4.513 | 4.985 | 5.176 | 5.587 | 5.630 |
| Tắt | r3 | Toàn menu | 800 | 28.091 | 35.313 | 40.316 | 47.554 | 78.150 | 134.601 | 160.502 |
| Tắt | r3 | Danh mục | 401 | 9.375 | 11.597 | 11.668 | 13.574 | 14.127 | 14.880 | 21.127 |
| Tắt | r3 | Chi tiết món | 300 | 4.049 | 4.690 | 4.759 | 5.220 | 5.397 | 5.958 | 13.335 |

## 8. Kết luận

Trong sáu lượt hợp lệ, cache bật có latency thấp hơn ở cả ba nhóm endpoint. Theo median p95 của ba lượt, latency giảm 71.7% cho truy vấn toàn menu, 61.2% cho truy vấn danh mục và 28.3% cho chi tiết món. Cải thiện lớn nhất nằm ở toàn menu, endpoint có latency p95 cache tắt khoảng 43 ms so với khoảng 12 ms khi bật cache.

Kết quả phù hợp với tác động của Caffeine trên các cache key được preflight và workload lặp lại trong kịch bản này. Chúng không đo cache hit ratio và không tự chứng minh tác động của các thay đổi DB/concurrency khác. Mức tải quan sát được khoảng 30 iterations/giây; kết luận nên được giới hạn ở mức tải này và bộ dữ liệu/IDs của lượt chạy.

## 9. Metadata còn thiếu và khả năng tái lập

- Backend logs cho thấy các lần start từ 2026-12-06 08:34 UTC đến 09:08 UTC, Java process khởi động thành công. Ba cặp lượt được chạy theo thứ tự bật/tắt, tắt/bật, bật/tắt như kế hoạch.
- ZIP không ghi SHA commit, phiên bản MySQL, số bản ghi đã nạp, phiên bản k6 hoặc cấu hình Kaggle. Bạn xác nhận `RATE=30`; giá trị này cũng phù hợp với số iterations đo được. Các metadata môi trường còn lại không thể xác minh chỉ từ ZIP.
- Các CSV là nguồn đầy đủ ở mức từng observation. Summary JSON chứa metric tổng hợp; các thống kê toàn-run trong summary gộp setup, warmup và measure nên không dùng thay cho các bảng phase-specific ở trên.
- Các max latency lớn hơn nhiều so với median ở một số lượt, nhất là toàn menu khi cache tắt; các giá trị max được giữ trong bảng để thể hiện tail latency, không bị loại bỏ.

Để tái lập chính xác, lần chạy tiếp theo nên lưu cùng ZIP: SHA `git rev-parse HEAD`, `k6 version`, `mysql --version`/`SELECT VERSION()`, số lượng ACTIVE/tổng foods, biến RATE và duration thực tế, runtime Kaggle/CPU, cùng output console k6.
## Appendix: all summary-export metrics

The following values reproduce every entry under `metrics` in the six original k6 summary JSON files. They aggregate the complete run (setup, warmup, and measure); use sections 4-7 above for phase-specific endpoint statistics. Original JSON files remain in `benchmark-results.zip`.

| Run | Metric | Summary values |
|---|---|---|
| cache-on-r1 | `checks` | `{"fails":0,"passes":10502,"value":1}` |
| cache-on-r1 | `checks{scenario:measure}` | `{"fails":0,"passes":9001,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r1 | `checks{scenario:warmup}` | `{"fails":0,"passes":1501,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r1 | `data_received` | `{"count":5235886111,"rate":13397005.486619456}` |
| cache-on-r1 | `data_sent` | `{"count":878565,"rate":2247.9748176004246}` |
| cache-on-r1 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-on-r1 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r1 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r1 | `food_detail_duration` | `{"avg":2.219765899333338,"max":53.464467,"med":2.0671905,"min":1.582916,"p(90)":2.8955246999999993,"p(95)":3.33654845,"p(99)":3.7241523599999944}` |
| cache-on-r1 | `http_req_blocked` | `{"avg":0.013450162801748709,"max":0.691839,"med":0.006754,"min":0.004837,"p(90)":0.008999899999999998,"p(95)":0.010658299999999985,"p(99)":0.31031975}` |
| cache-on-r1 | `http_req_connecting` | `{"avg":0.004318855540771719,"max":0.595112,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.2095708999999997}` |
| cache-on-r1 | `http_req_duration` | `{"avg":6.160274737122225,"max":405.933361,"med":3.8308975,"min":1.582916,"p(90)":11.560905199999999,"p(95)":12.27735045,"p(99)":15.521336149999955}` |
| cache-on-r1 | `http_req_duration{expected_response:true}` | `{"avg":6.160274737122225,"max":405.933361,"med":3.8308975,"min":1.582916,"p(90)":11.560905199999999,"p(95)":12.27735045,"p(99)":15.521336149999955}` |
| cache-on-r1 | `http_req_failed` | `{"fails":10522,"passes":0,"value":0}` |
| cache-on-r1 | `http_req_failed{scenario:measure}` | `{"fails":9001,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r1 | `http_req_failed{scenario:warmup}` | `{"fails":1501,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r1 | `http_req_receiving` | `{"avg":3.9136174299562856,"max":87.39158,"med":1.649386,"min":0.070399,"p(90)":9.2730009,"p(95)":9.605881499999997,"p(99)":10.834231489999999}` |
| cache-on-r1 | `http_req_sending` | `{"avg":0.03254793005132112,"max":0.22287,"med":0.030824,"min":0.013597,"p(90)":0.0386177,"p(95)":0.04998104999999998,"p(99)":0.07065275999999986}` |
| cache-on-r1 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-on-r1 | `http_req_waiting` | `{"avg":2.214109377114608,"max":318.516831,"med":1.9462760000000001,"min":1.436946,"p(90)":2.8817977,"p(95)":3.4894757999999984,"p(99)":5.072609579999993}` |
| cache-on-r1 | `http_reqs` | `{"count":10522,"rate":26.92252824866876}` |
| cache-on-r1 | `iteration_duration` | `{"avg":6.52669580670351,"max":66.224981,"med":4.284508000000001,"min":1.902211,"p(90)":11.9960765,"p(95)":12.730567299999995,"p(99)":16.06356328999998}` |
| cache-on-r1 | `iterations` | `{"count":10502,"rate":26.87135446374447}` |
| cache-on-r1 | `menu_all_duration` | `{"avg":10.528093107930005,"max":65.835299,"med":10.88962,"min":6.933807,"p(90)":12.596609,"p(95)":13.611805,"p(99)":19.36471}` |
| cache-on-r1 | `menu_category_duration` | `{"avg":3.55354807126735,"max":13.593935,"med":3.436975,"min":2.557444,"p(90)":4.404412,"p(95)":4.794328,"p(99)":5.593613}` |
| cache-on-r1 | `vus` | `{"max":2,"min":0,"value":0}` |
| cache-on-r1 | `vus_max` | `{"max":100,"min":100,"value":100}` |
| cache-on-r2 | `checks` | `{"fails":0,"passes":10502,"value":1}` |
| cache-on-r2 | `checks{scenario:measure}` | `{"fails":0,"passes":9001,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r2 | `checks{scenario:warmup}` | `{"fails":0,"passes":1501,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r2 | `data_received` | `{"count":5235886111,"rate":13397700.220423656}` |
| cache-on-r2 | `data_sent` | `{"count":878565,"rate":2248.0913917183}` |
| cache-on-r2 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-on-r2 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r2 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r2 | `food_detail_duration` | `{"avg":2.209287699666667,"max":6.12043,"med":2.0692269999999997,"min":1.607008,"p(90)":2.952935599999999,"p(95)":3.44115075,"p(99)":3.9197063299999906}` |
| cache-on-r2 | `http_req_blocked` | `{"avg":0.013495520338338746,"max":0.653061,"med":0.0068155,"min":0.004645,"p(90)":0.009202599999999998,"p(95)":0.011876299999999963,"p(99)":0.3071058499999999}` |
| cache-on-r2 | `http_req_connecting` | `{"avg":0.004144496483558259,"max":0.532645,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.20667886999999976}` |
| cache-on-r2 | `http_req_duration` | `{"avg":6.0464770935183445,"max":406.722507,"med":3.754807,"min":1.607008,"p(90)":11.478557899999998,"p(95)":12.28451265,"p(99)":15.535710059999996}` |
| cache-on-r2 | `http_req_duration{expected_response:true}` | `{"avg":6.0464770935183445,"max":406.722507,"med":3.754807,"min":1.607008,"p(90)":11.478557899999998,"p(95)":12.28451265,"p(99)":15.535710059999996}` |
| cache-on-r2 | `http_req_failed` | `{"fails":10522,"passes":0,"value":0}` |
| cache-on-r2 | `http_req_failed{scenario:measure}` | `{"fails":9001,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r2 | `http_req_failed{scenario:warmup}` | `{"fails":1501,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r2 | `http_req_receiving` | `{"avg":3.7834018300703334,"max":81.584957,"med":1.6061355000000002,"min":0.070718,"p(90)":9.1833886,"p(95)":9.515179349999999,"p(99)":10.900037709999983}` |
| cache-on-r2 | `http_req_sending` | `{"avg":0.03331202043337766,"max":0.199704,"med":0.031072000000000002,"min":0.016349,"p(90)":0.041425399999999994,"p(95)":0.05338874999999999,"p(99)":0.07227027999999996}` |
| cache-on-r2 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-on-r2 | `http_req_waiting` | `{"avg":2.2297632430146446,"max":325.110409,"med":1.9569125,"min":1.416693,"p(90)":2.9358028999999997,"p(95)":3.5927007999999976,"p(99)":5.221031319999986}` |
| cache-on-r2 | `http_reqs` | `{"count":10522,"rate":26.923924380848266}` |
| cache-on-r2 | `iteration_duration` | `{"avg":6.416016636069302,"max":60.895419,"med":4.1976355000000005,"min":1.920847,"p(90)":11.9188851,"p(95)":12.737946599999999,"p(99)":16.33400177999999}` |
| cache-on-r2 | `iterations` | `{"count":10502,"rate":26.8727479421848}` |
| cache-on-r2 | `menu_all_duration` | `{"avg":10.276318625766873,"max":60.462531,"med":10.443052,"min":6.766723,"p(90)":12.609176,"p(95)":13.70526,"p(99)":19.276488}` |
| cache-on-r2 | `menu_category_duration` | `{"avg":3.5408115307965153,"max":56.14526,"med":3.36103,"min":2.522577,"p(90)":4.411977,"p(95)":4.97248,"p(99)":5.848218}` |
| cache-on-r2 | `vus` | `{"max":1,"min":0,"value":0}` |
| cache-on-r2 | `vus_max` | `{"max":100,"min":100,"value":100}` |
| cache-on-r3 | `checks` | `{"fails":0,"passes":10501,"value":1}` |
| cache-on-r3 | `checks{scenario:measure}` | `{"fails":0,"passes":9001,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r3 | `checks{scenario:warmup}` | `{"fails":0,"passes":1500,"thresholds":{"rate==1":false},"value":1}` |
| cache-on-r3 | `data_received` | `{"count":5235708713,"rate":13397155.475087836}` |
| cache-on-r3 | `data_sent` | `{"count":878473,"rate":2247.840742638128}` |
| cache-on-r3 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-on-r3 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r3 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-on-r3 | `food_detail_duration` | `{"avg":2.2189493506666613,"max":8.461551,"med":2.0952015,"min":1.61831,"p(90)":2.970801599999999,"p(95)":3.359686799999999,"p(99)":3.75823221}` |
| cache-on-r3 | `http_req_blocked` | `{"avg":0.0140238632259291,"max":5.05679,"med":0.006845,"min":0.00421,"p(90)":0.009078,"p(95)":0.010767,"p(99)":0.2994449999999997}` |
| cache-on-r3 | `http_req_connecting` | `{"avg":0.004746986883376105,"max":4.954717,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.20265859999999997}` |
| cache-on-r3 | `http_req_duration` | `{"avg":6.240079044957711,"max":387.839347,"med":3.776206,"min":1.61831,"p(90)":11.957216,"p(95)":12.793813,"p(99)":15.719868399999992}` |
| cache-on-r3 | `http_req_duration{expected_response:true}` | `{"avg":6.240079044957711,"max":387.839347,"med":3.776206,"min":1.61831,"p(90)":11.957216,"p(95)":12.793813,"p(99)":15.719868399999992}` |
| cache-on-r3 | `http_req_failed` | `{"fails":10521,"passes":0,"value":0}` |
| cache-on-r3 | `http_req_failed{scenario:measure}` | `{"fails":9001,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r3 | `http_req_failed{scenario:warmup}` | `{"fails":1500,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-on-r3 | `http_req_receiving` | `{"avg":3.99550421015112,"max":78.144092,"med":1.662101,"min":0.065752,"p(90)":9.728337,"p(95)":10.066339,"p(99)":11.303550399999995}` |
| cache-on-r3 | `http_req_sending` | `{"avg":0.03325979612204164,"max":0.237019,"med":0.030978,"min":0.013291,"p(90)":0.041917,"p(95)":0.053838,"p(99)":0.0724823999999999}` |
| cache-on-r3 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-on-r3 | `http_req_waiting` | `{"avg":2.2113150386845395,"max":309.673671,"med":1.958924,"min":1.412343,"p(90)":2.918177,"p(95)":3.498805,"p(99)":5.011700399999994}` |
| cache-on-r3 | `http_reqs` | `{"count":10521,"rate":26.921183068000662}` |
| cache-on-r3 | `iteration_duration` | `{"avg":6.6146834158651675,"max":49.667864,"med":4.218284,"min":1.945159,"p(90)":12.408265,"p(95)":13.289808,"p(99)":16.404582}` |
| cache-on-r3 | `iterations` | `{"count":10501,"rate":26.870006976245122}` |
| cache-on-r3 | `menu_all_duration` | `{"avg":10.722671546239493,"max":48.472474,"med":10.970316,"min":6.92541,"p(90)":13.039229,"p(95)":14.028222,"p(99)":20.009255}` |
| cache-on-r3 | `menu_category_duration` | `{"avg":3.552370185806461,"max":14.534797,"med":3.352319,"min":2.579207,"p(90)":4.444614399999998,"p(95)":4.99634035,"p(99)":5.9234768399999975}` |
| cache-on-r3 | `vus` | `{"max":1,"min":0,"value":0}` |
| cache-on-r3 | `vus_max` | `{"max":100,"min":100,"value":100}` |
| cache-off-r1 | `checks` | `{"fails":0,"passes":10501,"value":1}` |
| cache-off-r1 | `checks{scenario:measure}` | `{"fails":0,"passes":9000,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r1 | `checks{scenario:warmup}` | `{"fails":0,"passes":1501,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r1 | `data_received` | `{"count":5234822339,"rate":13394127.075828336}` |
| cache-off-r1 | `data_sent` | `{"count":878486,"rate":2247.7464097824336}` |
| cache-off-r1 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-off-r1 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r1 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r1 | `food_detail_duration` | `{"avg":3.026098036333334,"max":8.839382,"med":2.8679740000000002,"min":2.093869,"p(90)":4.125472899999999,"p(95)":4.579500049999998,"p(99)":5.047845389999996}` |
| cache-off-r1 | `http_req_blocked` | `{"avg":0.01444426613439786,"max":1.737371,"med":0.00705,"min":0.00449,"p(90)":0.009395,"p(95)":0.011508,"p(99)":0.3016743999999994}` |
| cache-off-r1 | `http_req_connecting` | `{"avg":0.00462410730919114,"max":1.559911,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.19610599999999967}` |
| cache-off-r1 | `http_req_duration` | `{"avg":18.110175977853775,"max":433.744904,"med":9.73879,"min":2.093869,"p(90)":34.348751,"p(95)":38.410604,"p(99)":58.44491399999994}` |
| cache-off-r1 | `http_req_duration{expected_response:true}` | `{"avg":18.110175977853775,"max":433.744904,"med":9.73879,"min":2.093869,"p(90)":34.348751,"p(95)":38.410604,"p(99)":58.44491399999994}` |
| cache-off-r1 | `http_req_failed` | `{"fails":10521,"passes":0,"value":0}` |
| cache-off-r1 | `http_req_failed{scenario:measure}` | `{"fails":9000,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r1 | `http_req_failed{scenario:warmup}` | `{"fails":1501,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r1 | `http_req_receiving` | `{"avg":4.253635239045717,"max":80.011862,"med":1.753414,"min":0.075476,"p(90)":9.73118,"p(95)":10.304536,"p(99)":12.487193799999966}` |
| cache-off-r1 | `http_req_sending` | `{"avg":0.033190907138104554,"max":0.568239,"med":0.031386,"min":0.013705,"p(90)":0.041904,"p(95)":0.05293,"p(99)":0.07451499999999994}` |
| cache-off-r1 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-off-r1 | `http_req_waiting` | `{"avg":13.823349831669999,"max":353.712762,"med":8.035396,"min":1.942152,"p(90)":24.807979,"p(95)":28.357237,"p(99)":47.63826359999996}` |
| cache-off-r1 | `http_reqs` | `{"count":10521,"rate":26.919654925998802}` |
| cache-off-r1 | `iteration_duration` | `{"avg":18.525924559470468,"max":273.751936,"med":10.207986,"min":2.42004,"p(90)":34.820742,"p(95)":38.992121,"p(99)":58.626406}` |
| cache-off-r1 | `iterations` | `{"count":10501,"rate":26.868481739180062}` |
| cache-off-r1 | `menu_all_duration` | `{"avg":34.30886879840917,"max":272.943241,"med":31.978139,"min":26.588337,"p(90)":39.8382592,"p(95)":45.54479645,"p(99)":82.39431349000019}` |
| cache-off-r1 | `menu_category_duration` | `{"avg":9.571183144469524,"max":44.465996,"med":9.305484,"min":7.856704,"p(90)":11.044097,"p(95)":11.751896,"p(99)":13.662022}` |
| cache-off-r1 | `vus` | `{"max":2,"min":0,"value":0}` |
| cache-off-r1 | `vus_max` | `{"max":100,"min":100,"value":100}` |
| cache-off-r2 | `checks` | `{"fails":0,"passes":10500,"value":1}` |
| cache-off-r2 | `checks{scenario:measure}` | `{"fails":0,"passes":9000,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r2 | `checks{scenario:warmup}` | `{"fails":0,"passes":1500,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r2 | `data_received` | `{"count":5234644941,"rate":13394489.74252522}` |
| cache-off-r2 | `data_sent` | `{"count":878394,"rate":2247.648036401118}` |
| cache-off-r2 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-off-r2 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r2 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r2 | `food_detail_duration` | `{"avg":3.091940586999999,"max":5.840274,"med":2.9481485000000003,"min":2.106737,"p(90)":4.0030474,"p(95)":4.46617995,"p(99)":4.98880469}` |
| cache-off-r2 | `http_req_blocked` | `{"avg":0.015993871102661622,"max":2.621085,"med":0.0073265,"min":0.004557,"p(90)":0.009700300000000002,"p(95)":0.012897549999999992,"p(99)":0.3184267099999999}` |
| cache-off-r2 | `http_req_connecting` | `{"avg":0.005886198288973384,"max":2.405334,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.20917179999999985}` |
| cache-off-r2 | `http_req_duration` | `{"avg":18.413268225665412,"max":394.325289,"med":9.891248000000001,"min":2.106737,"p(90)":34.4856409,"p(95)":38.406888149999986,"p(99)":55.14855902999982}` |
| cache-off-r2 | `http_req_duration{expected_response:true}` | `{"avg":18.413268225665412,"max":394.325289,"med":9.891248000000001,"min":2.106737,"p(90)":34.4856409,"p(95)":38.406888149999986,"p(99)":55.14855902999982}` |
| cache-off-r2 | `http_req_failed` | `{"fails":10520,"passes":0,"value":0}` |
| cache-off-r2 | `http_req_failed{scenario:measure}` | `{"fails":9000,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r2 | `http_req_failed{scenario:warmup}` | `{"fails":1500,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r2 | `http_req_receiving` | `{"avg":4.2548808373574145,"max":87.765084,"med":1.7474905,"min":0.071588,"p(90)":9.684187,"p(95)":10.253762249999998,"p(99)":12.451666919999955}` |
| cache-off-r2 | `http_req_sending` | `{"avg":0.03439680047528511,"max":1.088068,"med":0.0322405,"min":0.015312,"p(90)":0.04244800000000001,"p(95)":0.05262984999999999,"p(99)":0.0783701899999998}` |
| cache-off-r2 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-off-r2 | `http_req_waiting` | `{"avg":14.123990587832754,"max":306.540513,"med":8.2127075,"min":2.000471,"p(90)":25.034107100000003,"p(95)":28.38698445,"p(99)":43.653121449999986}` |
| cache-off-r2 | `http_reqs` | `{"count":10520,"rate":26.91873731257245}` |
| cache-off-r2 | `iteration_duration` | `{"avg":18.8404999980952,"max":248.290826,"med":10.385194,"min":2.416463,"p(90)":34.931475400000004,"p(95)":39.016517849999985,"p(99)":55.304445370000025}` |
| cache-off-r2 | `iterations` | `{"count":10500,"rate":26.867561005894554}` |
| cache-off-r2 | `menu_all_duration` | `{"avg":34.86894882659088,"max":247.473741,"med":32.2973935,"min":26.644274,"p(90)":40.0420762,"p(95)":44.7874252,"p(99)":87.78368877000027}` |
| cache-off-r2 | `menu_category_duration` | `{"avg":9.745486356129081,"max":55.637858,"med":9.495177,"min":8.089453,"p(90)":11.001298199999999,"p(95)":11.7325314,"p(99)":13.460530899999995}` |
| cache-off-r2 | `vus` | `{"max":4,"min":0,"value":0}` |
| cache-off-r2 | `vus_max` | `{"max":100,"min":100,"value":100}` |
| cache-off-r3 | `checks` | `{"fails":0,"passes":10502,"value":1}` |
| cache-off-r3 | `checks{scenario:measure}` | `{"fails":0,"passes":9001,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r3 | `checks{scenario:warmup}` | `{"fails":0,"passes":1501,"thresholds":{"rate==1":false},"value":1}` |
| cache-off-r3 | `data_received` | `{"count":5235886111,"rate":13397688.772912359}` |
| cache-off-r3 | `data_sent` | `{"count":878565,"rate":2248.0894708623937}` |
| cache-off-r3 | `dropped_iterations` | `{"count":0,"rate":0}` |
| cache-off-r3 | `dropped_iterations{scenario:measure}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r3 | `dropped_iterations{scenario:warmup}` | `{"count":0,"rate":0,"thresholds":{"count==0":false}}` |
| cache-off-r3 | `food_detail_duration` | `{"avg":3.0796878500000027,"max":13.33457,"med":2.8818965,"min":2.1922,"p(90)":4.1006782999999976,"p(95)":4.695742599999999,"p(99)":5.250428619999998}` |
| cache-off-r3 | `http_req_blocked` | `{"avg":0.014849297281885554,"max":1.838667,"med":0.0072485,"min":0.004558,"p(90)":0.009529699999999999,"p(95)":0.011596799999999975,"p(99)":0.30867751999999876}` |
| cache-off-r3 | `http_req_connecting` | `{"avg":0.004985848032693406,"max":1.654991,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0.20513424999999946}` |
| cache-off-r3 | `http_req_duration` | `{"avg":18.408680506367613,"max":374.194893,"med":9.8490505,"min":2.1922,"p(90)":35.4361045,"p(95)":39.66821994999999,"p(99)":56.40516370999979}` |
| cache-off-r3 | `http_req_duration{expected_response:true}` | `{"avg":18.408680506367613,"max":374.194893,"med":9.8490505,"min":2.1922,"p(90)":35.4361045,"p(95)":39.66821994999999,"p(99)":56.40516370999979}` |
| cache-off-r3 | `http_req_failed` | `{"fails":10522,"passes":0,"value":0}` |
| cache-off-r3 | `http_req_failed{scenario:measure}` | `{"fails":9001,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r3 | `http_req_failed{scenario:warmup}` | `{"fails":1501,"passes":0,"thresholds":{"rate<0.01":false},"value":0}` |
| cache-off-r3 | `http_req_receiving` | `{"avg":4.616561375593988,"max":73.527952,"med":1.89146,"min":0.076306,"p(90)":10.7776488,"p(95)":11.2550607,"p(99)":13.421955059999995}` |
| cache-off-r3 | `http_req_sending` | `{"avg":0.03367671013115379,"max":0.663063,"med":0.031758,"min":0.014378,"p(90)":0.0423073,"p(95)":0.053039999999999976,"p(99)":0.07464857999999999}` |
| cache-off-r3 | `http_req_tls_handshaking` | `{"avg":0,"max":0,"med":0,"min":0,"p(90)":0,"p(95)":0,"p(99)":0}` |
| cache-off-r3 | `http_req_waiting` | `{"avg":13.758442420642465,"max":300.646464,"med":8.032457,"min":2.044806,"p(90)":24.9251533,"p(95)":28.655680449999995,"p(99)":42.78660571999985}` |
| cache-off-r3 | `http_reqs` | `{"count":10522,"rate":26.923901376009866}` |
| cache-off-r3 | `iteration_duration` | `{"avg":18.835865731765484,"max":161.632985,"med":10.3264095,"min":2.519385,"p(90)":35.96573589999999,"p(95)":40.28254039999998,"p(99)":56.23608231999995}` |
| cache-off-r3 | `iterations` | `{"count":10502,"rate":26.872724981073524}` |
| cache-off-r3 | `menu_all_duration` | `{"avg":34.885172555555364,"max":160.502017,"med":32.906097,"min":26.773824,"p(90)":40.985655,"p(95)":45.661898,"p(99)":81.535924}` |
| cache-off-r3 | `menu_category_duration` | `{"avg":9.727137343115126,"max":49.612974,"med":9.414438,"min":8.069455,"p(90)":11.429738,"p(95)":12.072194,"p(99)":14.048262}` |
| cache-off-r3 | `vus` | `{"max":3,"min":0,"value":0}` |
| cache-off-r3 | `vus_max` | `{"max":100,"min":100,"value":100}` |
