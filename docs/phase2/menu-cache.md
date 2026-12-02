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

Các thao tác tạo, sửa, ẩn món, trừ kho và hoàn kho xóa toàn bộ cache danh sách,
vì món có thể đổi category. Sửa, ẩn, trừ kho và hoàn kho chỉ xóa entry detail
của đúng `foodId`; tạo món không xóa detail cache đang có. Với cache đang bật,
thao tác ghi được áp dụng sau khi transaction commit.

Cache advisor chạy trước transaction advisor để cache hit không cần mở
read-only transaction hoặc mượn connection DB. Transaction-aware cache proxy vẫn
trì hoãn thao tác ghi/xóa tới sau commit.

Checkout gọi `FoodService.reserveStock` và đọc/trừ tồn kho trong transaction DB;
cache chỉ bị xóa sau thao tác này, không tham gia quyết định giá, trạng thái hay
tồn kho. Vì API đọc có thể trả snapshot tồn kho đã cache trước khi giao dịch khác
commit, client không nên dùng trường tồn kho của response cache làm cam kết giữ
hàng.

## Bằng chứng kiểm thử

- `FoodCacheIntegrationTest`: kiểm tra list theo category và key `all`,
  invalidation khi tạo/xóa, detail cache riêng theo món và nhánh stock update
  Phase 2 qua Spring cache proxy với repository mock.
- `FoodCacheDisabledTest`: xác nhận `app.cache.enabled=false` gọi repository ở
  mỗi lần đọc, để cờ benchmark thực sự bỏ qua cache.

| Ca trong ma trận | Test tự động |
| --- | --- |
| 1. Tranh tồn kho món cuối | `concurrentCustomersCannotBothBuyTheLastUnit` |
| 2. Retry cùng key/payload | `sequentialRetryWithSameKeyAndPayloadCreatesOneOrder`, `concurrentRequestsWithSameKeyCreateOneOrderAndAllGetIt` |
| 3. Cùng key, payload khác | `reusingKeyWithDifferentPayloadIsRejectedAndChangesNothing` |
| 4. Retry sau khi mất response | `retryAfterLostResponseReturnsCommittedOrderEvenIfCartChanged` |
| 5. Hủy lặp/đồng thời | `concurrentCustomerAndEmployeeCancellationRestoreStockOnce`, `sequentialRepeatedCancellationRestoresStockOnlyOnce`, `customerCanOnlyCancelPendingAndStockIsRestoredOnce` trong `OrderServiceTest` |
| 6. Double-checkout/checkout-hủy | `concurrentDoubleCheckoutWithDifferentKeysCreatesOnlyOneOrder`, `checkoutConcurrentWithCancellationKeepsStockConsistent` |
| 7. Rollback giữa checkout | `cartClearFailureRollsBackHeaderItemsStockAndCart`, `failureAfterStoringKeyRollsBackOrderStockCartAndKey` |
| 8. Cache invalidation/độc lập giá, trạng thái và tồn kho | `menuCacheInvalidatesAcrossCategoryChangesAndAdminWrites`, `checkoutUsesDatabaseStockEvenWhenMenuCacheContainsOldStock`, `checkoutUsesDatabasePriceAndStatusEvenWhenMenuCacheIsStale` |

Các test trong `OrderIntegrationTest` dùng MySQL/Testcontainers. Trên Windows,
Java 21, Docker Desktop 29.8.0 và MySQL 8.4, toàn bộ Maven suite đã chạy đạt:
**124 test, 0 lỗi, 0 thất bại, 0 bỏ qua** (02/12/2026). Lượt chạy bao gồm
`FoodCacheDisabledTest`, `FoodCacheIntegrationTest` và `OrderIntegrationTest`.

Trên máy Windows này, cấu hình Testcontainers mặc định trỏ tới named pipe
`docker_engine`, trong khi Docker Desktop đang dùng `dockerDesktopLinuxEngine`.
Đặt `DOCKER_HOST` và chỉ định strategy qua JVM property để chạy suite:

```powershell
$env:DOCKER_HOST = 'npipe:////./pipe/dockerDesktopLinuxEngine'
.\mvnw.cmd test `
  "-Dtest=FoodCacheIntegrationTest,FoodCacheDisabledTest,OrderIntegrationTest" `
  "-Ddocker.client.strategy=org.testcontainers.dockerclient.EnvironmentAndSystemPropertyClientProviderStrategy"
```

Surefire lưu báo cáo chi tiết tại `target/surefire-reports/`. Sau đó, API
black-box trên Docker Compose cũng chạy đạt **210/210 kiểm tra**, cleanup fixture
được xác nhận (`cleanup=True`). Kết quả máy được lưu trong
`.local/endpoint-test-results.json`.

## Hiệu năng và giới hạn

Chưa có số đo cache lạnh/ấm, hit ratio, CPU/RAM hay kết quả so sánh trên Kaggle.
Không kết luận cải thiện hiệu năng trước khi người phụ trách benchmark chạy các
lượt tuần tự trên cùng dữ liệu/workload và lưu log thô.
