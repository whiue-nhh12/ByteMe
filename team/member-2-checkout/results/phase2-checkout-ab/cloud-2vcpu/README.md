# Benchmark A/B checkout đồng thời: lượt chạy kiểm chứng (cloud 2 vCPU)

Lượt chạy này dùng để kiểm chứng tính **đúng đắn giao dịch** (oversell, đơn trùng, hoàn kho trùng, lệch tồn kho, deadlock) và chạy thử bộ script trước khi chạy chính thức trên Kaggle. Số **đúng đắn** dùng được ngay. Số **hiệu năng** (P50/P95/P99, RPS) chỉ để tham khảo, vì môi trường này yếu hơn và khác cấu hình Kaggle CPU mà các mốc benchmark khác dùng. Bản chính thức cần chạy cell 6 của `kaggle/script/byteme_kaggle_benchmark.ipynb` và lưu vào `team/member-2-checkout/results/phase2-checkout-ab/kaggle-cpu/`.

## Môi trường

| Mục | Giá trị |
| --- | --- |
| Mã nguồn | `application.jar` build từ nhánh `tuan-duy` (commit `abfc0d9`): checkout an toàn + Idempotency-Key + hủy có điều kiện (Thành viên 2) và cache Caffeine (Thành viên 3), tương ứng mốc DB + Cache của kế hoạch |
| Máy | Linux x86_64, **2 vCPU, 7 GB RAM**. k6, backend và MySQL chạy chung một máy |
| Java / JVM | OpenJDK 21, `-Xms1g -Xmx3g`, Hikari 50, Tomcat 200 |
| MySQL | **8.0.46** (Kaggle/Docker dùng 8.4). Isolation mặc định REPEATABLE READ |
| k6 | v1.4.2 |
| Ngày chạy | 2026-12-02 |

## Lệnh chạy

```sh
python3 kaggle/script/run_checkout_ab.py --jar application.jar --java-opts "-Xms1g -Xmx3g" \
    --customers 100 --iterations 2000 --hot-stock 300 --items-per-cart 2 --out 2items
python3 kaggle/script/run_checkout_ab.py --jar application.jar --java-opts "-Xms1g -Xmx3g" \
    --customers 100 --iterations 2000 --hot-stock 300 --items-per-cart 1 --out 1item
```

Trước mỗi lượt, script dựng lại cùng một bộ dữ liệu (100 khách `ab.cust.*`, món nóng tồn kho 300), khởi động lại server với `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false` (lượt A, hành vi Pha 1) hoặc `true` (lượt B), chạy k6, rồi đối soát DB.

Kịch bản: 100 VU, mỗi VU là một khách, chạy tổng 2000 vòng. Mỗi vòng gửi đồng thời 3 checkout cho cùng một giỏ: 2 request cùng Idempotency-Key (mô phỏng retry sau timeout) và 1 request key khác (mô phỏng bấm đặt hàng 2 lần). Cứ 2 vòng thì gửi 2 lệnh hủy đồng thời cho đơn vừa tạo. Tổng nhu cầu (2000 giỏ) lớn hơn nhiều so với tồn kho (300), nên hàng chắc chắn bị tranh đến khi hết.

- `2items/`: mỗi giỏ có 2 món nóng; VU chẵn thêm A rồi B, VU lẻ thêm B rồi A, để lộ deadlock do thứ tự khóa.
- `1item/`: mỗi giỏ chỉ có món A, để đo lost update và hoàn kho trùng mà không có deadlock do thứ tự.

## Kết quả đúng đắn

| Chỉ số | 2 món – A (Pha 1) | 2 món – B (Pha 2) | 1 món – A (Pha 1) | 1 món – B (Pha 2) |
| --- | --- | --- | --- | --- |
| Request checkout | 5991¹ | 6000 | 6000 | 6000 |
| Đơn tạo ra | 328 | 598 | 447 | 602 |
| 409 CONCURRENT_UPDATE (deadlock) – checkout | **5521 (92%)** | 0 | **5233 (87%)** | 0 |
| 5xx – checkout | **16** | 0 | **9** | 0 |
| 409 CONCURRENT_UPDATE – hủy | 328 | 0 | 77 | 0 |
| Tồn kho món A đầu / cuối | 300 / 141 | 300 / **0** | 300 / 246 | 300 / **0** |
| Số lượng món A trong đơn còn hiệu lực | 315 | 300 | 233 | 300 |
| **Oversell** (đơn vị) | **15** | **0** | 0 | **0** |
| **Lệch tồn kho** so với sổ sách | **+156** | **0** | **+179** | **0** |
| **Hoàn kho trùng** (2 lần chuyển CANCELLED) | **2** | **0** | **108** | **0** |
| **Đơn trùng** từ cùng một giỏ | 0 | **0** | 0 | **0** |
| Retry cùng key nhận 2 đơn khác nhau | 0 | **0** | 0 | **0** |
| Tồn kho âm | không | không | không | không |
| Kết luận theo tiêu chí | KHÔNG ĐẠT | **ĐẠT** | KHÔNG ĐẠT | **ĐẠT** |

¹ Có 3 vòng ở lượt A không dựng được giỏ (thêm món lỗi khi các thao tác ghi giỏ chạy song song không có khóa), nên ít hơn 9 request checkout.

Lượt B đạt mọi tiêu chí ở cả hai cấu hình: oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, lệch tồn kho = 0, không có 5xx và không có deadlock. Tồn kho cuối bằng đúng 0, và số lượng trong các đơn còn hiệu lực bằng đúng tồn kho ban đầu (300).

## Phân tích

**Lượt A (Pha 1) sai ở những điểm sau:**

- **Deadlock chiếm phần lớn request:** 87–92% request checkout nhận 409. Nguyên nhân là `INSERT order_items` lấy S-lock trên `foods` qua khóa ngoại, sau đó Hibernate flush `UPDATE foods` cần X-lock. Hai transaction cùng giữ S-lock rồi cùng chờ nâng lên X-lock thì deadlock. Lỗi này xảy ra ngay cả khi giỏ chỉ có 1 món, nên không chỉ do thứ tự món trong giỏ.
- **Oversell và tồn kho sai:** với giỏ 2 món, đã bán 315 phần trong khi tồn kho chỉ có 300 (bán vượt 15). Tồn kho trong DB còn báo 141, tức hệ thống vẫn tiếp tục nhận đơn. Với giỏ 1 món, đã bán 233 phần nhưng tồn kho chỉ giảm 54 (300→246): 179 lượt trừ kho bị mất do lost update hoặc bị cộng lại do hoàn kho thừa.
- **Hoàn kho trùng:** 108 lần hai lệnh hủy đồng thời cùng thấy đơn PENDING và cùng cộng lại tồn kho.
- **Lỗi 500:** `ObjectOptimisticLockingFailureException` khi hai checkout cùng dọn một giỏ.
- **Đơn trùng bằng 0 ở cả lượt A:** trong lần chạy này, các checkout trùng trên cùng giỏ ở Pha 1 đều kết thúc bằng deadlock, 500 hoặc EMPTY_CART, chưa lần nào tạo được 2 đơn. Vì vậy lần chạy này **không** chứng minh được Pha 1 tạo đơn trùng. Bằng chứng cho đơn trùng = 0 ở Pha 2 nằm ở lượt B và ở các integration test (`concurrentRequestsWithSameKeyCreateOneOrderAndAllGetIt`, `concurrentDoubleCheckoutWithDifferentKeysCreatesOnlyOneOrder`).

**Lượt B (Pha 2):** request thua cuộc nhận đúng mã nghiệp vụ, gồm `409 INSUFFICIENT_STOCK` (khoảng 4200 request sau khi hết hàng) và `400 EMPTY_CART` (request trùng trên giỏ đã checkout). Không có request nào phải retry vì deadlock.

## Hiệu năng (chỉ tham khảo, 2 vCPU)

| Chỉ số | 2 món – A | 2 món – B | 1 món – A | 1 món – B |
| --- | --- | --- | --- | --- |
| Checkout P50 (ms) | 640.3 | 616.0 | 693.9 | 651.7 |
| Checkout P95 (ms) | 1763.8 | 1802.5 | 1815.0 | 1527.8 |
| Checkout P99 (ms) | 2640.0 | 3824.3 | 3097.7 | 3260.0 |
| Checkout RPS | 79.7 | 90.9 | 97.5 | 108.4 |
| Tổng HTTP RPS | 207.6 | 231.8 | 195.3 | 216.8 |

Cơ chế kiểm soát đồng thời **không làm giảm throughput**: RPS ở lượt B cao hơn lượt A khoảng 11–14%, vì lượt A tốn công vào các transaction bị deadlock rồi rollback. P50 tương đương nhau. P95 ngang nhau (2 món) hoặc tốt hơn (1 món). **P99 ở lượt B cao hơn**, rõ nhất ở cấu hình 2 món (3824 so với 2640 ms), vì các request tranh cùng một hàng `foods` hoặc `users` phải xếp hàng chờ khóa. Đây là cái giá phải trả để đổi lấy tính đúng đắn. Ở môi trường này các con số đều cao vì k6, backend và MySQL cùng dùng chung 2 vCPU.

## Giới hạn

- Môi trường khác Kaggle CPU (2 so với 4 vCPU, MySQL 8.0 so với 8.4), nên không đưa số hiệu năng ở đây vào bảng so sánh các mốc.
- Mỗi cấu hình mới chạy 1 lượt. Bản chính thức nên chạy ít nhất 3 lượt mỗi phía.
- Kịch bản dồn tranh chấp vào 1–2 món nóng để làm lộ lỗi đồng thời, không phản ánh phân bố đơn hàng thực tế.

## Tệp

Mỗi thư mục `2items/`, `1item/` gồm:
- `ab-report.md`: bảng so sánh do script sinh ra.
- `ab-report.json`: toàn bộ số liệu k6 và kết quả đối soát DB.
- `k6-A.json`, `k6-B.json`: tóm tắt của k6.
- `k6-*.log`: output của k6.
- `server-A.log.gz`, `server-B.log`: log backend, trong đó có stack trace deadlock và lỗi 500 của lượt A.
