# Cache thực đơn — Pha 2

## Phạm vi và cấu hình

Cache Caffeine trong bộ nhớ của một backend instance chỉ bọc `GET /api/foods`
và `GET /api/foods/{id}`. Tìm kiếm thực đơn và checkout không đọc cache.

| Cache | Key | Giá trị | Giới hạn |
| --- | --- | --- | --- |
| `active-foods` | `categoryId`; chuỗi `all` khi không lọc | Danh sách `FoodDto` ACTIVE theo thứ tự ID | 5 phút, tối đa 1.000 entry |
| `active-food-details` | `foodId` | `FoodDto` ACTIVE | 5 phút, tối đa 1.000 entry |

`recordStats()` được bật. Tắt cache khi so sánh benchmark bằng
`APP_CACHE_ENABLED=false`; mặc định cache bật. Thay đổi chỉ áp dụng cho instance
hiện tại, vì cache không được chia sẻ giữa các backend instance.

## Invalidation và checkout

Các thao tác tạo, sửa, ẩn món, trừ kho và hoàn kho xóa entry của cả hai cache.
Xóa toàn bộ cache thay vì đoán các category liên quan để xử lý cả trường hợp món
đổi category. Với cache đang bật, thao tác ghi được áp dụng sau khi transaction
commit.

Checkout gọi `FoodService.reserveStock` và đọc/trừ tồn kho trong transaction DB;
cache chỉ bị xóa sau thao tác này, không tham gia quyết định giá, trạng thái hay
tồn kho. Vì API đọc có thể trả snapshot tồn kho đã cache trước khi giao dịch khác
commit, client không nên dùng trường tồn kho của response cache làm cam kết giữ
hàng.

## Bằng chứng kiểm thử

- `FoodCacheIntegrationTest`: kiểm tra cache list/detail và invalidation qua
  Spring cache proxy với repository mock.
- `FoodCacheDisabledTest`: xác nhận `app.cache.enabled=false` gọi repository ở
  mỗi lần đọc, để cờ benchmark thực sự bỏ qua cache.

| Ca trong ma trận | Test tự động |
| --- | --- |
| 1. Tranh tồn kho món cuối | `concurrentCustomersCannotBothBuyTheLastUnit` |
| 2. Retry cùng key/payload | `sequentialRetryWithSameKeyAndPayloadCreatesOneOrder`, `concurrentRequestsWithSameKeyCreateOneOrderAndAllGetIt` |
| 3. Cùng key, payload khác | `reusingKeyWithDifferentPayloadIsRejectedAndChangesNothing` |
| 4. Retry sau khi mất response | `retryAfterLostResponseReturnsCommittedOrderEvenIfCartChanged` |
| 5. Hủy lặp/đồng thời | `concurrentCustomerAndEmployeeCancellationRestoreStockOnce`, `customerCanOnlyCancelPendingAndStockIsRestoredOnce` trong `OrderServiceTest` |
| 6. Double-checkout/checkout-hủy | `concurrentDoubleCheckoutWithDifferentKeysCreatesOnlyOneOrder`, `checkoutConcurrentWithCancellationKeepsStockConsistent` |
| 7. Rollback giữa checkout | `cartClearFailureRollsBackHeaderItemsStockAndCart`, `failureAfterStoringKeyRollsBackOrderStockCartAndKey` |
| 8. Cache invalidation/độc lập tồn kho | `menuCacheInvalidatesAcrossCategoryChangesAndAdminWrites`, `checkoutUsesDatabaseStockEvenWhenMenuCacheContainsOldStock` |

Các test trong `OrderIntegrationTest` dùng MySQL/Testcontainers. Chúng đã được
thêm vào suite nhưng chưa được chạy trong môi trường hiện tại.

Chạy `./mvnw test -Dtest=FoodCacheIntegrationTest,FoodCacheDisabledTest,OrderIntegrationTest` trên máy
có Java 21 và Docker đang chạy. Chưa ghi kết quả PASS cho tới khi lệnh này được
chạy thành công.

## Hiệu năng và giới hạn

Chưa có số đo cache lạnh/ấm, hit ratio, CPU/RAM hay kết quả so sánh trên Kaggle.
Không kết luận cải thiện hiệu năng trước khi người phụ trách benchmark chạy các
lượt tuần tự trên cùng dữ liệu/workload và lưu log thô.
