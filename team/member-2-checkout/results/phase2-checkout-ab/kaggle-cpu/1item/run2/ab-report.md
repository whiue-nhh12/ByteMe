# Benchmark A/B checkout đồng thời

Cấu hình: 100 khách = 100 VU, 2000 vòng, mỗi vòng 3 checkout đồng thời trên cùng giỏ (2 cùng Idempotency-Key + 1 key khác), giỏ chỉ có món nóng A, tồn kho đầu mỗi món 300, cứ 2 vòng hủy đồng thời 1 đơn (2 DELETE). Cùng application.jar, cùng dữ liệu; chỉ khác BYTEME_CHECKOUT_CONCURRENCY_CONTROL.

| Chỉ số | Lượt A - tắt kiểm soát đồng thời (Pha 1) | Lượt B - bật kiểm soát đồng thời (Pha 2) |
|---|---|---|
| Số vòng checkout (giỏ) | 2000 | 2000 |
| Request checkout (3/giỏ) | 6000 | 6000 |
| 201 Created | 424 | 1094 |
| 400 EMPTY_CART | 203 | 693 |
| 409 INSUFFICIENT_STOCK | 0 | 4213 |
| 409 CONCURRENT_UPDATE (deadlock/lock timeout) - checkout | 5363 | 0 |
| 5xx - checkout | 10 | 0 |
| Đơn tạo ra (DB) | 424 | 599 |
| Đơn trùng: đơn thừa từ cùng một giỏ (DB) | 0 | 0 |
| Retry cùng key nhận 2 đơn khác nhau (k6) | 0 | 0 |
| Lượt hủy đồng thời | 220 | 299 |
| Hoàn kho trùng: 2 lần chuyển CANCELLED (k6) | 147 | 0 |
| 409 CONCURRENT_UPDATE - hủy | 57 | 0 |
| 5xx - hủy | 0 | 0 |
| Món nóng A: tồn kho đầu / cuối | 300 / 231 | 300 / 0 |
| Món nóng A: số lượng trong đơn còn hiệu lực | 210 | 300 |
| Món nóng A: oversell (đơn vị) | 0 | 0 |
| Món nóng A: lệch tồn kho so với sổ sách | 141 | 0 |
| Món nóng A: tồn kho âm | không | không |
| Checkout P50 (ms) | 824.8 | 696.1 |
| Checkout P95 (ms) | 2020.2 | 2294.2 |
| Checkout P99 (ms) | 3386.2 | 5293.1 |
| Checkout RPS | 85.7 | 88.5 |
| Tổng HTTP RPS | 171.9 | 176.9 |
| Thời gian chạy (s) | 70.0 | 67.8 |

Tiêu chí đạt (lượt B): oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, lệch tồn kho = 0, không có 5xx.

Ghi chú: "lệch tồn kho" = tồn kho cuối − (tồn kho đầu − số lượng trong đơn còn hiệu lực). Giá trị dương nghĩa là tồn kho cao hơn sổ sách (mất lượt trừ kho do lost update hoặc hoàn kho thừa), âm là mất lượt hoàn kho.

## Kết luận

- Lượt A - tắt kiểm soát đồng thời (Pha 1): KHÔNG ĐẠT tiêu chí đúng đắn
- Lượt B - bật kiểm soát đồng thời (Pha 2): ĐẠT tiêu chí đúng đắn
