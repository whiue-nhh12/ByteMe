# Benchmark A/B checkout đồng thời

Cấu hình: 100 khách = 100 VU, 2000 vòng, mỗi vòng 3 checkout đồng thời trên cùng giỏ (2 cùng Idempotency-Key + 1 key khác), giỏ chỉ có món nóng A, tồn kho đầu mỗi món 300, cứ 2 vòng hủy đồng thời 1 đơn (2 DELETE). Cùng application.jar, cùng dữ liệu; chỉ khác BYTEME_CHECKOUT_CONCURRENCY_CONTROL.

| Chỉ số | Lượt A - tắt kiểm soát đồng thời (Pha 1) | Lượt B - bật kiểm soát đồng thời (Pha 2) |
|---|---|---|
| Số vòng checkout (giỏ) | 2000 | 2000 |
| Request checkout (3/giỏ) | 6000 | 6000 |
| 201 Created | 447 | 1074 |
| 400 EMPTY_CART | 311 | 707 |
| 409 INSUFFICIENT_STOCK | 0 | 4219 |
| 409 CONCURRENT_UPDATE (deadlock/lock timeout) - checkout | 5233 | 0 |
| 5xx - checkout | 9 | 0 |
| Đơn tạo ra (DB) | 447 | 602 |
| Đơn trùng: đơn thừa từ cùng một giỏ (DB) | 0 | 0 |
| Retry cùng key nhận 2 đơn khác nhau (k6) | 0 | 0 |
| Lượt hủy đồng thời | 222 | 302 |
| Hoàn kho trùng: 2 lần chuyển CANCELLED (k6) | 108 | 0 |
| 409 CONCURRENT_UPDATE - hủy | 77 | 0 |
| 5xx - hủy | 0 | 0 |
| Món nóng A: tồn kho đầu / cuối | 300 / 246 | 300 / 0 |
| Món nóng A: số lượng trong đơn còn hiệu lực | 233 | 300 |
| Món nóng A: oversell (đơn vị) | 0 | 0 |
| Món nóng A: lệch tồn kho so với sổ sách | 179 | 0 |
| Món nóng A: tồn kho âm | không | không |
| Checkout P50 (ms) | 693.9 | 651.7 |
| Checkout P95 (ms) | 1815.0 | 1527.8 |
| Checkout P99 (ms) | 3097.7 | 3260.0 |
| Checkout RPS | 97.5 | 108.4 |
| Tổng HTTP RPS | 195.3 | 216.8 |
| Thời gian chạy (s) | 61.6 | 55.4 |

Tiêu chí đạt (lượt B): oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, lệch tồn kho = 0, không có 5xx.

Ghi chú: "lệch tồn kho" = tồn kho cuối − (tồn kho đầu − số lượng trong đơn còn hiệu lực). Giá trị dương nghĩa là tồn kho cao hơn sổ sách (mất lượt trừ kho do lost update hoặc hoàn kho thừa), âm là mất lượt hoàn kho.

## Kết luận

- Lượt A - tắt kiểm soát đồng thời (Pha 1): KHÔNG ĐẠT tiêu chí đúng đắn
- Lượt B - bật kiểm soát đồng thời (Pha 2): ĐẠT tiêu chí đúng đắn
