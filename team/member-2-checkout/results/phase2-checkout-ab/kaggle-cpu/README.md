# Benchmark A/B checkout đồng thời: Kaggle CPU (bản chính thức)

Benchmark A/B cho checkout đồng thời của Pha 2 (Thành viên 2), chạy trên Kaggle CPU bằng cell 6 của `kaggle/script/byteme_kaggle_benchmark.ipynb`. Mỗi cấu hình chạy **3 lần lặp**, mỗi lần lặp gồm lượt A rồi lượt B. Trước mỗi lượt, dữ liệu được dựng lại từ đầu và server được khởi động lại.

- **Lượt A:** `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false`, chạy theo hành vi Pha 1 (đọc-rồi-ghi tồn kho, không khóa giỏ/đơn, bỏ qua Idempotency-Key).
- **Lượt B:** `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=true`, gồm trừ/hoàn kho nguyên tử theo foodId tăng dần, khóa giỏ theo khách, Idempotency-Key và hủy đơn có điều kiện.

## Môi trường

| Mục | Giá trị |
| --- | --- |
| Mã nguồn | `application.jar` build từ nhánh `tuan-duy` (commit `abfc0d9`): checkout an toàn + Idempotency-Key + hủy có điều kiện (Thành viên 2) và cache Caffeine (Thành viên 3). Đây là mốc **DB + Cache** của kế hoạch (nhánh tối ưu DB của Thành viên 1 chưa merge) |
| Máy | Kaggle Notebook, Accelerator **None (CPU)**: 4 vCPU, 30 GB RAM. k6, backend và MySQL chạy chung một máy |
| Java / JVM | OpenJDK 21.0.13.1, `-Xms2g -Xmx6g`, Hikari 50, Tomcat 200 |
| MySQL | **8.0.46** (gói `mysql-server` của Ubuntu 24.04 mà notebook cài, không phải 8.4). Isolation REPEATABLE READ |
| k6 | gói `k6_2.4.0` từ dl.k6.io |
| Ngày chạy | 2026-12-02 (UTC), Kaggle "Save & Run All" |

## Kịch bản

Chạy bằng `run_checkout_ab.py` với `--customers 100 --iterations 2000 --hot-stock 300`, tức 100 VU, mỗi VU là một khách riêng, tổng 2000 vòng. Mỗi vòng:

1. Đặt món nóng vào giỏ.
2. Gửi **đồng thời 3 checkout** cho cùng giỏ: 2 request cùng Idempotency-Key (mô phỏng retry sau timeout) và 1 request key khác (mô phỏng bấm đặt hàng 2 lần).
3. Cứ 2 vòng thì gửi **2 DELETE đồng thời** cho đơn vừa tạo.

Tồn kho ban đầu 300, còn nhu cầu là 2000 giỏ, nên hàng chắc chắn bị tranh đến khi hết.

- `2items/`: mỗi giỏ có 2 món nóng; VU chẵn thêm A rồi B, VU lẻ thêm B rồi A, để lộ deadlock do thứ tự khóa.
- `1item/`: mỗi giỏ chỉ có món A, để đo lost update và hoàn kho trùng mà không có deadlock do thứ tự.

## Kết quả đúng đắn (tổng của 3 lần lặp)

| Chỉ số | 2 món – A (Pha 1) | 2 món – B (Pha 2) | 1 món – A (Pha 1) | 1 món – B (Pha 2) |
| --- | --- | --- | --- | --- |
| Request checkout | 18 000 | 18 000 | 17 997 | 17 994 |
| Đơn tạo ra (mỗi lần lặp) | 176–200 | 599–605 | 402–424 | 595–599 |
| 409 CONCURRENT_UPDATE (deadlock) – checkout | **17 301 (96,1%)** | **0** | **16 142 (89,7%)** | **0** |
| 5xx – checkout | **16** | **0** | **39** | **0** |
| 409 CONCURRENT_UPDATE – hủy | 511 | 0 | 144 | 0 |
| Tồn kho món A cuối (đầu = 300) | 200 / 215 / 212 | **0 / 0 / 0** | 268 / 231 / 260 | **0 / 0 / 0** |
| Số lượng món A trong đơn còn hiệu lực | 195 / 173 / 175 | **300 / 300 / 300** | 222 / 210 / 212 | **300 / 300 / 300** |
| **Lệch tồn kho** so với sổ sách (món A) | **+95 / +88 / +87** | **0 / 0 / 0** | **+190 / +141 / +172** | **0 / 0 / 0** |
| **Hoàn kho trùng** (2 lần chuyển CANCELLED) | **11** | **0** | **392** | **0** |
| **Oversell** | 0 | **0** | 0 | **0** |
| **Đơn trùng** từ cùng một giỏ | 0 | **0** | 0 | **0** |
| Retry cùng key nhận 2 đơn khác nhau | 0 | **0** | 0 | **0** |
| Tồn kho âm | không | **không** | không | **không** |
| Kết luận theo tiêu chí (cả 3 lần lặp) | KHÔNG ĐẠT | **ĐẠT** | KHÔNG ĐẠT | **ĐẠT** |

Lệch tồn kho = tồn kho cuối − (tồn kho đầu − số lượng trong đơn còn hiệu lực). Giá trị dương nghĩa là tồn kho trong DB **cao hơn** số thực còn lại, do mất lượt trừ kho (lost update) hoặc hoàn kho thừa. Ở cấu hình 2 món, món B cho kết quả giống hệt món A ở mọi lượt.

**Lượt B đạt mọi tiêu chí của kế hoạch ở cả 6 lượt:** oversell = 0, tồn kho không âm, đơn trùng = 0, hoàn kho trùng = 0, lệch tồn kho = 0, không deadlock khi checkout/hủy, không 5xx. Tồn kho cuối luôn bằng đúng 0, và số lượng trong đơn còn hiệu lực luôn bằng đúng tồn kho ban đầu (300). Các request thua cuộc nhận đúng mã nghiệp vụ: khoảng 4 200 `409 INSUFFICIENT_STOCK` mỗi lượt sau khi hết hàng, và khoảng 700 `400 EMPTY_CART` cho request trùng trên giỏ đã checkout.

## Phân tích lượt A (Pha 1)

- **Deadlock chiếm 90–96% request checkout.** Nguyên nhân chính là nâng khóa S→X: `INSERT order_items` lấy S-lock trên hàng `foods` qua khóa ngoại, sau đó Hibernate flush `UPDATE foods` cần X-lock. Lỗi này xảy ra cả khi giỏ chỉ có 1 món, nên không chỉ do thứ tự món trong giỏ.
- **Lost update tồn kho.** Ví dụ ở cấu hình 1 món, lần lặp 1: đã bán 222 phần nhưng tồn kho chỉ giảm 32 (300→268), nên DB vẫn báo còn 268 trong khi thực tế còn 78.
- **Hoàn kho trùng:** 392 lần ở cấu hình 1 món. Hai lệnh hủy đồng thời cùng đọc thấy PENDING và cùng cộng lại tồn kho.
- **Lỗi 500:** `ObjectOptimisticLockingFailureException` khi hai checkout cùng dọn một giỏ.
- **Oversell và đơn trùng đều bằng 0 ở lượt A trên Kaggle.** Deadlock chặn gần hết checkout, nên số đơn (176–424) chưa bao giờ vượt tồn kho, và các checkout trùng trên cùng giỏ đều kết thúc bằng deadlock, 500 hoặc EMPTY_CART thay vì tạo thêm đơn. Lượt kiểm chứng trên máy 2 vCPU (`../cloud-2vcpu/`) thì có ghi nhận oversell 15 đơn vị ở cấu hình 2 món. Bằng chứng đơn trùng = 0 ở Pha 2 đến từ lượt B và các integration test (`concurrentRequestsWithSameKeyCreateOneOrderAndAllGetIt`, `concurrentDoubleCheckoutWithDifferentKeysCreatesOnlyOneOrder`).

## Hiệu năng checkout (trung vị của 3 lần lặp)

| Chỉ số | 2 món – A | 2 món – B | 1 món – A | 1 món – B |
| --- | --- | --- | --- | --- |
| Checkout P50 (ms) | 628.8 | 607.2 | 824.8 | 696.1 |
| Checkout P95 (ms) | 1590.3 (1486–1634) | **2409.8** (2247–2481) | 2037.5 (2020–2382) | 2132.0 (2086–2294) |
| Checkout P99 (ms) | 2857.7 | **4674.8** | 3768.6 | 4139.5 |
| Checkout RPS | 84.3 (83.5–86.2) | **77.5** (76.1–78.0) | 85.7 (81.4–86.2) | **90.5** (88.5–91.4) |
| Tổng HTTP RPS | 221.3 | 197.7 | 171.9 | 181.0 |

Số trong ngoặc là khoảng min–max của 3 lần lặp.

- **Giỏ 1 món:** Pha 2 nhanh hơn ở P50 (−16%) và RPS (+6%). P95 tương đương (+5%), P99 cao hơn khoảng 10%.
- **Giỏ 2 món:** Pha 2 **chậm hơn ở đuôi phân phối**: P95 +52%, P99 +64%, RPS −8%. Mỗi checkout phải giữ khóa hàng trên cả 2 món nóng và hàng `users` cho đến khi commit, nên các request đến sau xếp hàng chờ. Pha 1 thì "nhanh" theo nghĩa phần lớn request bị deadlock và trả 409 ngay, gần như không làm được việc.
- So theo **đơn hợp lệ được tạo ra**: Pha 2 bán đúng 300 phần mỗi món, tạo khoảng 600 đơn (300 còn hiệu lực + 300 đã hủy) mỗi lượt. Pha 1 chỉ tạo 176–424 đơn và để tồn kho sai.

Đây là đánh đổi mà kế hoạch đã chấp nhận: correctness giao dịch là điều kiện bắt buộc. Với tải tranh chấp dồn vào ít món, chi phí của Pha 2 là độ trễ đuôi tăng.

## Giới hạn và vấn đề phát hiện

- **Hai deadlock được xác nhận ở `POST /api/cart/items` khi bật kiểm soát đồng thời, cấu hình 1 món:** log backend run 1 ghi MySQL error `1213`, SQLState `40001`, “Deadlock found when trying to get lock” lúc `2026-12-02T17:34:28.349Z`; run 3 ghi cùng lỗi lúc `2026-12-02T17:40:22.135Z`. `GlobalErrors` ghi endpoint `/api/cart/items` và ánh xạ lỗi khóa thành `409 CONCURRENT_UPDATE` (xem [`run 1 backend log`](1item/run1/server-B.log), [`run 3 backend log`](1item/run3/server-B.log)). `CartService.addToCart` chạy trong `@Transactional`; lỗi deadlock thoát khỏi transaction và được Spring rollback. Tuy vậy, artifact không có request-level audit của dòng giỏ ngay sau từng lỗi. Audit cuối mỗi lượt B ghi stock drift `0`, tồn kho không âm, oversell `0` và không có đơn trùng; đó là bằng chứng đúng đắn tổng thể của lượt, không chứng minh riêng trạng thái giỏ tại thời điểm hai request lỗi. Thao tác thêm giỏ không cập nhật tồn kho; log/audit không cho thấy hai lỗi này làm sai tồn kho.

  Log xác nhận có deadlock InnoDB, nhưng không chứa deadlock graph hoặc câu SQL gây chu trình. Vì vậy nguyên nhân cụ thể (ví dụ tương tác giữa khóa FK của `cart_items`/`foods` và checkout đang chạy) vẫn là giả thuyết, chưa được xác nhận. Hai lần lỗi xảy ra trong các lượt có 2.000 vòng thêm giỏ; chưa đủ để kết luận xác suất ổn định hay toàn bộ thao tác ghi đều an toàn. Nhóm đã chọn sửa; bản sửa khóa món trước khi ghi `cart_items` đã có unit test và race test MySQL. Unit test pass; race test đang chờ Docker/Testcontainers để chạy, sau đó cần benchmark A/B mới. Kết quả A/B trong tài liệu này vẫn giữ nguyên và thuộc phiên bản code đã đo, không đại diện cho bản sửa.
- MySQL là **8.0.46** chứ không phải 8.4 như ghi trong kế hoạch. Đây là phiên bản notebook cài cho mọi mốc benchmark trên Kaggle.
- k6, backend và MySQL chạy chung 4 vCPU, nên k6 cũng chiếm CPU của hệ thống được đo.
- Kịch bản cố ý dồn tranh chấp vào 1–2 món để làm lộ lỗi đồng thời, không phản ánh phân bố đơn hàng thực tế.

## Tệp

- `2items/run{1,2,3}/`, `1item/run{1,2,3}/`: mỗi thư mục gồm:
  - `ab-report.md`: bảng so sánh A/B của lần lặp đó.
  - `ab-report.json`, `result-A.json`, `result-B.json`: số liệu k6 và kết quả đối soát DB.
  - `k6-A.json`, `k6-B.json`, `k6-*.log`: tóm tắt và output của k6.
  - `server-A.log.gz`, `server-B.log`: log backend.
- `<cấu hình>-run<n>.console.txt`: output đầy đủ của `run_checkout_ab.py` cho từng lần lặp.
