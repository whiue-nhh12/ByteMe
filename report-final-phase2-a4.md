# A4 Thử lại lỗi khóa tạm thời

## Vấn đề ở Base

Deadlock MySQL 1213 và lock wait timeout 1205 làm transaction bị rollback, khiến thao tác thất bại; xung đột chỉ cần xuất hiện trong thời gian ngắn cũng có thể làm gián đoạn yêu cầu. Việc thử lại trong transaction đã rollback không bảo đảm tính đúng đắn.

## Cải tiến

`TransientLockRetryAspect` chạy bên ngoài `TransactionInterceptor` và chỉ thử lại `PessimisticLockingFailureException` trên transaction ghi ngoài cùng. Mỗi lần thử mở transaction mới. Cơ chế thực hiện tối đa ba lần, backoff tăng từ 25 ms theo lũy thừa hai đến base 100 ms, cộng jitter tối đa 20 ms. Lỗi nghiệp vụ, transaction read-only và retry lồng được loại khỏi cơ chế.

## Cấu hình và kết quả kiểm thử

Maven suite với Testcontainers MySQL 8.4.13 ghi nhận 143 test thuộc 16 suite đạt, gồm 0 failure, 0 error và 0 test bị bỏ qua.

| Nhóm kiểm thử | Số test | Kết quả |
|---|---:|---|
| Retry khóa tạm thời | 6 | Kiểm tra retry thành công, giới hạn số lần thử, loại trừ lỗi nghiệp vụ, retry lồng, read-only và feature flag |
| Giới hạn xác thực | 3 | Toàn bộ test đạt |
| Tích hợp đơn hàng | 36 | Kiểm tra retry checkout, transaction mới và rollback khi hết số lần thử |
| Kiến trúc | 5 | Toàn bộ test đạt |

Hai integration test checkout xác nhận retry thành công chỉ tạo một đơn và lần thử lỗi rollback đúng. Bộ test bao phủ hành vi A4 cùng sự phối hợp giữa retry và transaction MySQL.

## Đánh giá

A4 hỗ trợ phục hồi sau lỗi khóa tạm thời bằng transaction mới, giới hạn số lần thử và backoff có jitter. Kết quả 143/143 test đạt xác nhận hành vi retry, rollback và checkout nhất quán trong các tình huống kiểm tra.
