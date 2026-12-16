# Checkout, idempotency và hủy đơn

## Vấn đề ở Base

Checkout đọc tồn kho rồi mới cập nhật nên các giao dịch cùng mua món nóng có thể xung đột. Hủy đơn đồng thời có thể hoàn kho lặp; request được gửi lại sau timeout có thể tạo đơn ngoài ý muốn.

## Cải tiến

Checkout trừ tồn kho bằng cập nhật có điều kiện và xử lý món theo `foodId` tăng dần. Các thao tác cùng khách khóa hàng user trước khi đọc hoặc sửa giỏ. Hủy đơn khóa order và hoàn kho khi trạng thái chuyển thành công. `Idempotency-Key` tùy chọn lưu fingerprint và response cùng transaction với order; lần gửi lại cùng user, key và payload nhận lại response hiện có, còn payload khác nhận `409 IDEMPOTENCY_KEY_REUSED`.

## Cấu hình đo checkout

Phép đo trên MySQL 8.0.46 chạy ở Kaggle CPU với 4 vCPU, 30 GB RAM, OpenJDK 21.0.13.1, k6 2.4.0, JVM `-Xms2g -Xmx6g`, Hikari 50, Tomcat 200 và isolation REPEATABLE READ. Mỗi cấu hình có ba lượt, 100 khách ảo và 2.000 vòng; tồn kho mỗi món nóng bắt đầu ở 300. Phép đo trên MySQL 8.4.13 chạy ở Kaggle CPU với 4 vCPU, Java 21 và k6 2.4.0, 100 VU, 2.000 vòng mỗi lượt, một món nóng. A tắt concurrency control; B bật kiểm soát đồng thời và khóa theo thứ tự thống nhất.

## Kết quả A/B trên MySQL 8.0.46

| Chỉ số | Hai món, tắt | Hai món, bật | Một món, tắt | Một món, bật |
|---|---:|---:|---:|---:|
| Request checkout | 18.000 | 18.000 | 17.997 | 17.994 |
| Đơn tạo mỗi lượt | 176–200 | 599–605 | 402–424 | 595–599 |
| Deadlock checkout | 17.301 (96,1%) | 0 | 16.142 (89,7%) | 0 |
| Lỗi 5xx checkout | 16 | 0 | 39 | 0 |
| Deadlock hủy đơn | 511 | 0 | 144 | 0 |
| Tồn kho A cuối mỗi lượt (đầu = 300) | 200 / 215 / 212 | 0 / 0 / 0 | 268 / 231 / 260 | 0 / 0 / 0 |
| Số món A trong đơn còn hiệu lực | 195 / 173 / 175 | 300 / 300 / 300 | 222 / 210 / 212 | 300 / 300 / 300 |
| Sai lệch tồn kho A | +95 / +88 / +87 | 0 / 0 / 0 | +190 / +141 / +172 | 0 / 0 / 0 |
| Hoàn kho trùng | 11 | 0 | 392 | 0 |
| Oversell | 0 | 0 | 0 | 0 |
| Đơn trùng | 0 | 0 | 0 | 0 |
| Cùng key tạo hai đơn khác nhau | 0 | 0 | 0 | 0 |
| Tồn kho âm | 0 | 0 | 0 | 0 |

Khi bật concurrency control, cả sáu lượt đều đạt các invariant tồn kho đã kiểm tra: tồn cuối bằng 0, số lượng trong các đơn còn hiệu lực bằng tồn kho ban đầu, không có oversell, đơn trùng, hoàn kho trùng hay tồn kho âm.

## Kết quả A/B trên MySQL 8.4.13

| Lượt | Checkout request/s A | Checkout request/s B | p95 A (ms) | p95 B (ms) | Kết quả B |
|---:|---:|---:|---:|---:|---|
| 1 | 103.5 | 87.5 | 1,695.1 | 2,070.8 | 0 deadlock/5xx; stock drift, oversell, đơn trùng và hoàn kho trùng bằng 0 |
| 2 | 95.5 | 82.2 | 1,719.8 | 2,492.4 | 0 deadlock/5xx; stock drift, oversell, đơn trùng và hoàn kho trùng bằng 0 |
| 3 | 99.4 | 84.6 | 1,696.2 | 2,263.8 | 0 deadlock/5xx; stock drift, oversell, đơn trùng và hoàn kho trùng bằng 0 |

Ba lượt B cũng ghi nhận 0 lỗi MySQL 1213, SQLState 40001, `Deadlock` và `CONCURRENT_UPDATE`. Kết quả thể hiện tính đúng đắn của checkout trong điều kiện nhiều giao dịch tranh cùng một món.

## Kết quả kiểm thử idempotency và hủy đơn

Các kiểm thử web, service và integration xác nhận key mới được lưu cùng transaction với đơn; gửi lại cùng user, key và payload không tạo đơn hoặc trừ kho lần nữa; payload khác bị từ chối; checkout lỗi rollback key; hủy đơn lặp không hoàn kho lần nữa. Key thuộc phạm vi theo user.

Trong kiểm thử 50 khách với tồn kho ban đầu 10, mỗi lượt tạo 10 đơn hợp lệ, xử lý 40 yêu cầu hết hàng, đạt 100/100 checks và kết thúc với `final_stock=0`. Audit ghi nhận đơn, item và snapshot chính xác.

## Đánh giá

Kiểm soát đồng thời giữ đúng tồn kho và loại bỏ deadlock, lỗi 5xx cùng các trường hợp tạo đơn hoặc hoàn kho lặp trong workload đã thử. Idempotency bảo vệ thao tác checkout trước yêu cầu gửi lại; khóa trạng thái giúp hủy đơn và hoàn kho chỉ được thực hiện đúng một lần.
