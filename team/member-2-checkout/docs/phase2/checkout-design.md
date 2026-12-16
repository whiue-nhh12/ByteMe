# Thiết kế và hành vi checkout Pha 2

## Trạng thái

Tài liệu này mô tả hợp đồng và cơ chế hiện có trên nhánh `tien_manh`. Phần checkout an toàn, idempotency và hủy đơn đã được triển khai; chi tiết triển khai và kiểm thử được ghi thêm tại [`checkout-idempotency.md`](checkout-idempotency.md). OpenAPI tại `src/main/resources/static/openapi.yaml` là đặc tả HTTP hiện hành.

Các đề xuất cũ về việc bắt buộc `Idempotency-Key`, lưu `cart_snapshot`, hoặc thay đổi API không phải hành vi hiện tại. Không cần thay đổi controller, OpenAPI hay test để làm theo các đề xuất đó.

## Hành vi đã triển khai

### `POST /api/orders` và `Idempotency-Key`

Header `Idempotency-Key` là **tùy chọn**. Khi gửi header, key phải dài từ 1 đến 64 ký tự ASCII, chỉ gồm `[A-Za-z0-9._-]`. Key được định danh trong phạm vi người dùng đã xác thực (`user_id`); client không gửi `user_id` trong body.

| Tình huống | Hành vi hiện tại |
| --- | --- |
| Không gửi key | Checkout theo luồng tương thích Pha 1; không có bảo đảm replay theo key. |
| Key sai định dạng | `400 INVALID_IDEMPOTENCY_KEY`; không ghi dữ liệu checkout. |
| Key mới, checkout thành công | Trả `201 Created` cùng `Location` và `OrderDto`; lưu key, fingerprint và response trong transaction checkout. |
| Cùng user, key và payload | Replay response checkout đã lưu (`201` cùng `Location`/body); không tạo đơn mới, trừ kho hoặc dọn giỏ lần nữa. |
| Cùng user và key nhưng payload khác | `409 IDEMPOTENCY_KEY_REUSED`; không đổi đơn, tồn kho hoặc giỏ. |
| Cùng key nhưng user khác | Key thuộc phạm vi riêng của từng user. |
| Checkout thất bại trước commit | Transaction rollback; key không được lưu và có thể dùng lại khi retry. |
| Deadlock hoặc lock timeout | Server tự rollback transaction lỗi và thử lại có giới hạn trong transaction mới (mặc định tối đa 3 lần, backoff 25–100 ms + jitter); nếu hết số lần vẫn tranh chấp khóa mới trả `409 CONCURRENT_UPDATE` để client retry cùng key. |

Payload được chuẩn hóa theo quy tắc `orderType` hiện hành rồi fingerprint bằng SHA-256 trên các trường `orderType`, `tableNumber`, thông tin giao hàng, `paymentMethod` và `note`. Thứ tự thuộc tính JSON không ảnh hưởng fingerprint. Key thành công lưu response ban đầu; nếu đơn bị hủy về sau, replay key vẫn trả response checkout đã lưu, còn `GET /api/orders/{id}` trả trạng thái đơn hiện tại.

### Hủy đơn lặp

Khi concurrency control bật (mặc định), hủy một đơn đã ở trạng thái `CANCELLED` trả `200` với dữ liệu đơn đã lưu. Áp dụng cho khách gọi `DELETE /api/orders/{orderId}` và nhân viên gửi lại trạng thái `CANCELLED`. Request lặp không hoàn kho lần nữa. Quyền sở hữu/role vẫn được kiểm tra.

Lần hủy đầu khóa đơn, kiểm tra trạng thái, hoàn kho và cập nhật trạng thái trong cùng transaction. Nếu transaction thất bại, thay đổi được rollback. Quy tắc trạng thái và response được mô tả trong OpenAPI.

### Cơ chế đồng thời

Concurrency control được bật mặc định qua `byteme.checkout.concurrency-control` hoặc `BYTEME_CHECKOUT_CONCURRENCY_CONTROL`. Cờ tắt chỉ dành cho lượt A của benchmark A/B; khi tắt, ứng dụng cố ý dùng hành vi Pha 1 và bỏ qua idempotency key.

Khi bật, checkout dùng cập nhật tồn kho có điều kiện để chỉ trừ khi món còn ACTIVE và đủ hàng; các món được xử lý theo `foodId` tăng dần. Checkout khóa hàng user trước khi đọc giỏ; nếu có key thì khóa user trước cả khi tra cứu/replay key. `addToCart` khóa user rồi khóa hàng `foods` cần thêm trước khi đọc/tạo giỏ và ghi `cart_items`; `updateCartItem`/`removeCartItem` khóa user trước khi sửa giỏ. Chuyển trạng thái đơn khóa hàng order; hủy hoàn kho theo `foodId` tăng dần. Các thao tác nghiệp vụ chạy trong transaction tương ứng.

### Server-side Retry có giới hạn cho lỗi khóa thoáng qua (A4)

Để tăng độ tin cậy khi xảy ra xung đột khóa thoáng qua dưới tải đồng thời cao (như lịch sử lỗi MySQL deadlock `1213` ở `POST /api/cart/items` hoặc lock wait timeout `1205`), hệ thống bổ sung lớp **Retry phía server có giới hạn** bọc ngoài ranh giới giao dịch:

- **Vị trí kiến trúc & thứ tự AOP:** Đặt tại `org.example.platform.resilience` (`TransientLockRetryConfig`, `TransientLockRetryAspect`) và đăng ký bean ở `AdapterConfiguration`, giữ tầng `org.example.service` không phụ thuộc ngoại lệ hạ tầng Spring DAO (`ArchitectureTest` kiểm chứng). Aspect gắn `@Order(Ordered.HIGHEST_PRECEDENCE + 20)` nên luôn nằm **bên ngoài** `TransactionInterceptor` (`LOWEST_PRECEDENCE`): khi nổ deadlock, transaction cũ rollback xong hoàn toàn rồi lần thử tiếp theo mới mở một transaction MySQL mới (tránh `UnexpectedRollbackException`).
- **Phân loại lỗi & chống retry chồng tầng:**
  - Chỉ bắt `PessimisticLockingFailureException` (bao gồm `CannotAcquireLockException` / MySQL deadlock `1213` và lock wait timeout `1205`). Mọi `BusinessException` (`INSUFFICIENT_STOCK`, `EMPTY_CART`, `FOOD_UNAVAILABLE`, `IDEMPOTENCY_KEY_REUSED`, `VALIDATION_ERROR`...) không được bắt và thất bại ngay ở lần đầu.
  - Bỏ qua các hàm `@Transactional(readOnly = true)` và kiểm tra `TransactionSynchronizationManager.isActualTransactionActive()` để chỉ giao dịch ghi ngoài cùng (ví dụ `OrderService.create`, `CartService.addToCart`, `OrderService.cancel`) điều phối vòng lặp retry, tránh nhân chồng `3 × 3 = 9` lần khi service ngoài gọi sang service trong.
- **Tham số & Feature Flag:** Cấu hình qua `byteme.transient-retry.*` (`BYTEME_TRANSIENT_RETRY_ENABLED=true`, `BYTEME_TRANSIENT_RETRY_MAX_ATTEMPTS=3` gồm 1 lần gốc + tối đa 2 lần thử lại, `BYTEME_TRANSIENT_RETRY_INITIAL_BACKOFF_MS=25`, `BYTEME_TRANSIENT_RETRY_MAX_BACKOFF_MS=100`, cộng jitter ngẫu nhiên `0..20 ms` để hai luồng vừa đụng khóa không tiếp tục va nhau). Cơ chế tự động tắt khi `BYTEME_TRANSIENT_RETRY_ENABLED=false` hoặc khi chạy lượt đối chứng Pha 1 (`BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false`). Nếu hết `maxAttempts` vẫn tranh chấp khóa, ngoại lệ gốc được ném ra để `GlobalErrors` trả `409 CONCURRENT_UPDATE` như cũ.
- **Đánh đổi & Kiểm chứng:** Đường chạy bình thường không có xung đột khóa không phát sinh thêm truy vấn hay độ trễ; chỉ khi đụng khóa thực sự, request chịu thêm thời gian chờ `~25–120 ms` đổi lấy việc tự phục hồi mà không đẩy lỗi thoáng qua về phía client. Đã kiểm chứng tự động qua `TransientLockRetryAspectTest` (6 kịch bản AOP/backoff/feature-flag) và `OrderIntegrationTest` (`transientLockFailureDuringCheckoutRetriesInFreshTransactionAndCommitsOnce`, `exhaustedTransientLockRetriesRollBackEveryAttemptCleanly` trên MySQL `8.4.13`).

## Giới hạn và điểm chưa xử lý

- Không gửi `Idempotency-Key` thì không có bảo đảm chống xử lý trùng theo ý định đặt hàng. Client cần gửi và giữ nguyên key khi muốn retry có replay.
- Không lưu key cho checkout thất bại; lỗi như `EMPTY_CART` hoặc `INSUFFICIENT_STOCK` có thể được thử lại bằng key đó.
- Chưa có chính sách retention/xóa key thành công; không nên tự xóa vì client có thể retry key cũ.
- Hai lỗi lịch sử `409 CONCURRENT_UPDATE` ở `POST /api/cart/items` được xác nhận trong log backend run 1 và run 3: MySQL error `1213`, SQLState `40001` (deadlock). `CartService.addToCart` có `@Transactional`, nên transaction gặp deadlock bị rollback. Audit cuối mỗi lượt cũ cho thấy stock drift `0`, tồn kho không âm và oversell `0`; không có audit request-level ghi trạng thái dòng giỏ ngay sau từng lỗi, vì vậy không kết luận được trạng thái giỏ tại thời điểm đó. Không có deadlock graph/SQL cycle để xác định chính xác chu trình khóa. Nhóm đã chọn sửa bằng cách khóa món trước khi ghi `cart_items`; thay đổi được tích hợp tại commit `9775ca057362b18af5f14cfe6e360f09f735de74`.
- **Kiểm chứng sau sửa:** benchmark A/B một món chạy 3 lần trên Kaggle CPU, MySQL `8.4.13`, Java 21, k6 `2.4.0`, 100 VU và 2.000 vòng mỗi lượt. Ở cả ba lượt B, báo cáo không có `iteration_setup_failure`; không có checkout/cancel `409 CONCURRENT_UPDATE` hoặc `5xx`; stock drift, oversell, đơn trùng và hoàn kho trùng đều bằng 0. Cả ba `server-B.log` không có dấu hiệu `1213`, `40001`, `Deadlock` hoặc `CONCURRENT_UPDATE`. Kết quả này xác nhận hành vi dưới workload đo, không chứng minh mọi tải hoặc mọi cấu hình đều không thể deadlock. Lượt A là đối chứng khi tắt concurrency control và vẫn có lỗi như dự kiến.
- Đánh đổi hiệu năng đo được: checkout RPS A→B lần lượt là `103.5→87.5`, `95.5→82.2`, `99.4→84.6`; P95 lần lượt là `1695.1→2070.8 ms`, `1719.8→2492.4 ms`, `1696.2→2263.8 ms`. Cần nêu các số liệu này khi nhóm đánh giá bản sửa.
- Raw report và log B của ba lượt được lưu tại [deadlock-fix-1item-r1-r3.zip](../../kaggle/results/phase2-checkout-ab/kaggle-cpu/deadlock-fix-1item-r1-r3.zip). Kết quả benchmark cũ vẫn được giữ riêng và không bị thay bằng các lượt mới. Xem thêm [README kết quả A/B](../../kaggle/results/phase2-checkout-ab/kaggle-cpu/README.md).
- Không khẳng định kết quả benchmark checkout MySQL 8.0.46 đại diện cho benchmark đọc MySQL 8.4.13; hai môi trường cần báo cáo riêng.

## Luồng triển khai tham chiếu

Với key hợp lệ và concurrency control bật, `OrderService.create` chuẩn hóa payload, khóa user, tìm key đã lưu, rồi replay nếu fingerprint trùng hoặc trả `IDEMPOTENCY_KEY_REUSED` nếu khác. Nếu chưa có key, service đọc giỏ, dự trữ tồn kho theo thứ tự ID, tạo đơn và OrderItem, dọn giỏ, lưu response idempotency; các thay đổi commit hoặc rollback cùng nhau.

Các chi tiết cấu trúc bảng, migration, thứ tự thao tác repository và ma trận test nằm trong [`checkout-idempotency.md`](checkout-idempotency.md). Mọi thay đổi hợp đồng API trong tương lai cần được nhóm thống nhất trước, rồi cập nhật đồng bộ code, OpenAPI, test và tài liệu.
