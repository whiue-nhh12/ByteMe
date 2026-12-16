# Benchmark A/B checkout đồng thời

Cấu hình: 100 khách = 100 VU, 2000 vòng, mỗi vòng 3 checkout đồng thời trên cùng giỏ (2 cùng Idempotency-Key + 1 key khác), giỏ gồm 2 món nóng (VU chẵn A→B, VU lẻ B→A), tồn kho đầu mỗi món 300, cứ 2 vòng hủy đồng thời 1 đơn (2 DELETE). Cùng application.jar, cùng dữ liệu; chỉ khác BYTEME_CHECKOUT_CONCURRENCY_CONTROL.

| Chỉ số | Lượt A - tắt kiểm soát đồng thời (Pha 1) | Lượt B - bật kiểm soát đồng thời (Pha 2) |
|---|---|---|
| Số vòng checkout (giỏ) | 2000 | 2000 |
| Request checkout (3/giỏ) | 5991 | 6000 |
| 201 Created | 328 | 1056 |
| 400 EMPTY_CART | 126 | 728 |
| 409 INSUFFICIENT_STOCK | 0 | 4216 |
| 409 CONCURRENT_UPDATE (deadlock/lock timeout) - checkout | 5521 | 0 |
| 5xx - checkout | 16 | 0 |
| Đơn tạo ra (DB) | 328 | 598 |
| Đơn trùng: đơn thừa từ cùng một giỏ (DB) | 0 | 0 |
| Retry cùng key nhận 2 đơn khác nhau (k6) | 0 | 0 |
| Lượt hủy đồng thời | 172 | 298 |
| Hoàn kho trùng: 2 lần chuyển CANCELLED (k6) | 2 | 0 |
| 409 CONCURRENT_UPDATE - hủy | 328 | 0 |
| 5xx - hủy | 0 | 0 |
| Món nóng A: tồn kho đầu / cuối | 300 / 141 | 300 / 0 |
| Món nóng A: số lượng trong đơn còn hiệu lực | 315 | 300 |
| Món nóng A: oversell (đơn vị) | 15 | 0 |
| Món nóng A: lệch tồn kho so với sổ sách | 156 | 0 |
| Món nóng A: tồn kho âm | không | không |
| Món nóng B: tồn kho đầu / cuối | 300 / 141 | 300 / 0 |
| Món nóng B: số lượng trong đơn còn hiệu lực | 315 | 300 |
| Món nóng B: oversell (đơn vị) | 15 | 0 |
| Món nóng B: lệch tồn kho so với sổ sách | 156 | 0 |
| Món nóng B: tồn kho âm | không | không |
| Checkout P50 (ms) | 640.3 | 616.0 |
| Checkout P95 (ms) | 1763.8 | 1802.5 |
| Checkout P99 (ms) | 2640.0 | 3824.3 |
| Checkout RPS | 79.7 | 90.9 |
| Tổng HTTP RPS | 207.6 | 231.8 |
| Thời gian chạy (s) | 75.2 | 66.0 |

Tiêu chí đạt (lượt B): oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, lệch tồn kho = 0, không có 5xx.

Ghi chú: "lệch tồn kho" = tồn kho cuối − (tồn kho đầu − số lượng trong đơn còn hiệu lực). Giá trị dương nghĩa là tồn kho cao hơn sổ sách (mất lượt trừ kho do lost update hoặc hoàn kho thừa), âm là mất lượt hoàn kho.

## Kết luận

- Lượt A - tắt kiểm soát đồng thời (Pha 1): KHÔNG ĐẠT tiêu chí đúng đắn
- Lượt B - bật kiểm soát đồng thời (Pha 2): ĐẠT tiêu chí đúng đắn
