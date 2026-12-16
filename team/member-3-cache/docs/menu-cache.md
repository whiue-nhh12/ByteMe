# Cache thực đơn — Pha 2

## Cấu hình

Caffeine lưu dữ liệu trong bộ nhớ của một backend instance. Cache chỉ áp dụng cho
`GET /api/foods` và `GET /api/foods/{id}`; tìm kiếm và checkout đọc từ DB.

| Cache | Khóa | Giá trị | TTL | Giới hạn |
| --- | --- | --- | --- | --- |
| `active-foods` | `categoryId`; chuỗi `all` nếu không lọc | Danh sách món ACTIVE theo ID | 5 phút | 1.000 entry |
| `active-food-details` | `foodId` | Món ACTIVE | 5 phút | 1.000 entry |

`recordStats()` được bật. Cache bật mặc định; `APP_CACHE_ENABLED=false` dùng
`NoOpCacheManager`. Cache không được chia sẻ giữa các backend instance.

## Đọc, invalidation và checkout

`FoodService` truy cập cache trực tiếp qua `CacheManager`. Cache miss được tuần tự
hóa bằng khóa đọc/ghi trong service. Sau khi transaction commit, thao tác tạo,
sửa, ẩn món, trừ kho hoặc hoàn kho xóa toàn bộ cache danh sách. Sửa/ẩn món và
thay đổi tồn kho cũng xóa detail entry tương ứng; tạo món không cần xóa detail.

Các phương thức đọc có `@Transactional(readOnly = true)`; cache được kiểm tra
trong phần thân phương thức và repository chỉ được gọi khi miss. Checkout luôn
đọc giá, trạng thái và tồn kho từ DB. Tồn kho trong response menu là dữ liệu hiển
thị, không phải cam kết giữ hàng.

## Kiểm thử

- `FoodCacheIntegrationTest`: cache theo category và khóa `all`; invalidation
  list/detail sau ghi món và trừ kho, qua Spring context với repository mock.
- `FoodCacheDisabledTest`: khi tắt cache, mỗi lần đọc gọi repository.
- `OrderIntegrationTest`: MySQL/Testcontainers cho tranh tồn kho, invalidation,
  checkout độc lập dữ liệu cache, retry, hủy đồng thời và rollback.

| Ca | Test |
| --- | --- |
| Tranh tồn kho món cuối | `concurrentCustomersCannotBothBuyTheLastUnit` |
| Retry cùng key/payload | `sequentialRetryWithSameKeyAndPayloadCreatesOneOrder`, `concurrentRequestsWithSameKeyCreateOneOrderAndAllGetIt` |
| Cùng key, payload khác | `reusingKeyWithDifferentPayloadIsRejectedAndChangesNothing` |
| Retry sau mất response | `retryAfterLostResponseReturnsCommittedOrderEvenIfCartChanged` |
| Hủy lặp/đồng thời | `sequentialRepeatedCancellationRestoresStockOnlyOnce`, `concurrentCustomerAndEmployeeCancellationRestoreStockOnce`, `customerCanOnlyCancelPendingAndStockIsRestoredOnceInFoodIdOrder` |
| Double-checkout/checkout-hủy | `concurrentDoubleCheckoutWithDifferentKeysCreatesOnlyOneOrder`, `checkoutConcurrentWithCancellationKeepsStockConsistent` |
| Rollback giữa checkout | `cartClearFailureRollsBackHeaderItemsStockAndCart`, `failureAfterStoringKeyRollsBackOrderStockCartAndKey` |
| Cache invalidation/checkout độc lập cache | `menuCacheInvalidatesAcrossCategoryChangesAndAdminWrites`, `checkoutUsesDatabaseStockEvenWhenMenuCacheContainsOldStock`, `checkoutUsesDatabasePriceAndStatusWhenMenuCacheIsStale` |

Lần chạy Maven suite gần nhất được ghi nhận: **125 test, 0 failure, 0 error,
0 skipped**, source SHA `8700760ec17deabfc4a62fbe5c2848ea4488edde`, ngày
06/12/2026. Đây là kết quả đã lưu trong hồ sơ, không phải lượt chạy mới.

## Benchmark

### Cache bật/tắt — RATE=30

Ba lượt mỗi cấu hình; workload gồm 40% toàn menu, 30% danh mục và 30% chi tiết.
Sáu lượt không có HTTP lỗi hoặc dropped iteration. Median P95 giảm 71,7% cho
toàn menu, 61,2% cho danh mục và 28,3% cho chi tiết. Raw ZIP nằm ở
`team/member-3-cache/benchmark/cache-toggle/benchmark-results.zip`. ZIP không ghi source SHA, MySQL
version, Kaggle runtime, CPU/RAM hoặc đầy đủ dataset.

### Kaggle — base, db, db-cache

Ba lượt mỗi endpoint, 50 VU/pacing 100 ms, MySQL 8.4.13, dataset 6.000 món.
Mốc `db-cache` có ba lượt cache lạnh và ba lượt cache ấm. Cache ấm giảm P95 danh
sách món từ 150,68 ms (`base`) xuống 7,53 ms; P95 chi tiết món giảm từ 6,30 ms
xuống 4,35 ms. Bảng đầy đủ và cửa sổ cache lạnh 60 giây đầu nằm trong
`kaggle/results/phase2/bao-cao-ket-qua.md`.

Mốc `db-cache` dùng SHA `02635a579fb852c894929751167ef0cc393d171d`. Cơ chế
cache-fill/invalidation đã đổi trong source hiện tại; số liệu này không đại diện
cho source cuối. Raw archive được báo cáo ở đường dẫn cục bộ, chưa có trong repo.

## Còn lại

Cặp Base–source cuối ở `RATE=30` chưa chạy. Cần ba lượt mỗi bên cho từng endpoint,
cùng Kaggle, DB, dataset, workload và thời lượng; lưu raw CSV/JSON, SHA, metadata,
HTTP errors và dropped iterations tại vị trí nhóm truy cập được.
