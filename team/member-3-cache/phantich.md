# Phân tích phần việc Thành viên 3

Tài liệu này đối chiếu phân công của Thành viên 3 trong `docs/plan-final.md` và kế hoạch triển khai A1–A4–A2 với mã nguồn, kiểm thử và báo cáo hiện có trong repository.

## Tóm tắt

Phần việc chính của Thành viên 3 là cache Caffeine cho thực đơn, invalidation, kiểm thử tích hợp/tranh chấp liên quan và tổng hợp kết quả cache cùng giới hạn trong báo cáo. Trong kế hoạch triển khai A1–A4–A2, Thành viên 3 còn được giao đồng bộ cấu hình môi trường, chạy full test và lưu log sau tích hợp. A1 được phân công cho “Thành viên 2 (hoặc 3)”, nên Thành viên 3 có thể đảm nhiệm A1; riêng tài liệu không xác định chắc chắn người thực hiện cuối cùng.

## 1. Cache Caffeine và kiểm thử liên quan

| File | Vai trò |
| --- | --- |
| `src/main/java/org/example/platform/config/FoodCacheConfiguration.java` | Cấu hình Caffeine, TTL, giới hạn entry, thống kê cache và cache manager khi tắt cache. |
| `src/main/java/org/example/service/FoodService.java` | Đọc dữ liệu từ cache, xử lý cache miss và invalidation sau các thay đổi thực đơn/tồn kho. |
| `src/test/java/org/example/FoodCacheIntegrationTest.java` | Kiểm tra cache danh sách theo category, chi tiết món và invalidation. |
| `src/test/java/org/example/FoodCacheDisabledTest.java` | Kiểm tra hành vi khi cache bị tắt. |
| `src/test/java/org/example/OrderIntegrationTest.java` | Có các ca kiểm tra invalidation và xác nhận checkout dùng dữ liệu DB khi cache giữ tồn kho/giá/trạng thái cũ. File này đồng thời chứa nhiều kiểm thử checkout thuộc phần việc chung của Thành viên 2. |
| `src/main/resources/application.yml` | Khai báo `APP_CACHE_ENABLED`. |
| `compose.yaml`, `.env.example` | Truyền và minh họa biến bật/tắt cache cho môi trường chạy. |

Thiết kế và hướng dẫn cache được ghi trong `team/member-3-cache/docs/menu-cache.md`. Báo cáo benchmark và đánh giá được ghi trong `report-final-phase2-cache.md`.

## 2. A1 — AuthBulkhead

Trong kế hoạch A1–A4–A2, Bước 1 ghi người thực hiện là “Thành viên 2 (hoặc 3)”. Vì vậy A1 có thể là phần Thành viên 3 nhận. Các file liên quan trong repository:

| File | Vai trò |
| --- | --- |
| `src/main/java/org/example/platform/security/AuthBulkhead.java` | Giới hạn số phép xác thực BCrypt chạy đồng thời và xử lý quá tải. |
| `src/main/java/org/example/platform/config/AdapterConfiguration.java` | Đăng ký cấu hình/bean AuthBulkhead. |
| `src/main/java/org/example/controller/AuthController.java` | Tích hợp bulkhead vào các endpoint xác thực. |
| `src/main/java/org/example/controller/AuthErrors.java` | Ánh xạ quá tải xác thực thành phản hồi `503 AUTH_OVERLOADED`. |
| `src/test/java/org/example/AuthBulkheadTest.java` | Unit test cho giới hạn đồng thời, hàng chờ và chế độ bật/tắt. |
| `src/test/java/org/example/AuthWebAndServiceTest.java` | Kiểm tra phản hồi web khi xác thực bị từ chối do quá tải. |

Kết quả tích hợp A1 được trình bày trong `report-final-phase2.md`. Kế hoạch ghi A1 cho Thành viên 2 hoặc 3, nên các file và báo cáo chứng minh hạng mục đã có trong sản phẩm, nhưng không tự xác định quyền tác giả của từng thay đổi.

## 3. Đồng bộ cấu hình và kiểm chứng sau tích hợp

Kế hoạch triển khai giao Thành viên 3 đồng bộ cấu hình, chạy full `./mvnw test`, lưu Surefire log và hỗ trợ merge. Các file cấu hình liên quan gồm `src/main/resources/application.yml`, `compose.yaml` và `.env.example`. Log kiểm thử hiện lưu tại `docs/benchmark/phase2-step3-surefire-b4ca7bb.txt`; báo cáo tổng kết ghi nhận 143 test đạt trên MySQL 8.4.13.

Đây là bằng chứng kết quả kiểm chứng của bản tích hợp. Nếu cần chứng minh chính xác ai đã chạy lệnh hoặc commit từng file, cần đối chiếu lịch sử commit/log cá nhân của nhóm.

## 4. Báo cáo và benchmark

Theo `plan-final`, Thành viên 3 tổng hợp kết quả cache, invalidation, ma trận kiểm thử và giới hạn. Các đầu ra có trong repo:

- `team/member-3-cache/docs/menu-cache.md` — thiết kế, cấu hình, test, benchmark và giới hạn provenance.
- `report-final-phase2-cache.md` — số liệu cache lạnh/ấm, bật/tắt và đánh giá.
- `report-final-phase2.md` — phần cache trong báo cáo chung và kết quả tích hợp A1/A4/A2.

Benchmark A2 được kế hoạch giao Thành viên 1; A4 được giao Thành viên 2. Do đó hai phần này được nhắc đến ở đây như kết quả tích hợp/báo cáo của nhóm, không phải nhiệm vụ chính được giao riêng cho Thành viên 3.

## 5. Kết luận về phạm vi có thể ghi nhận

1. **Phụ trách chính:** cache Caffeine, invalidation, kiểm thử tích hợp liên quan đến cache/checkout và tổng hợp báo cáo cache.
2. **Theo kế hoạch triển khai:** đồng bộ cấu hình và kiểm chứng full test sau tích hợp.
3. **A1:** có thể thuộc phần Thành viên 3 vì phân công ghi Thành viên 2 hoặc 3; cần xác nhận với lịch sử commit hoặc nhóm để khẳng định cá nhân.
4. **Không ghi là phần phụ trách chính:** A4 (giao Thành viên 2) và benchmark A2 (giao Thành viên 1), dù Thành viên 3 có tham gia tổng hợp báo cáo chung.

> Danh sách file trên là các file liên quan đến hạng mục theo nội dung repository. Phân công trong tài liệu và sự hiện diện của code không đủ để xác định tác giả từng dòng code nếu không đối chiếu lịch sử commit.

---

# Hướng dẫn đọc hiểu từ đầu

Phần dưới đây giải thích mục đích và luồng chạy của các thay đổi bằng những khái niệm cơ bản. Bạn có thể đọc lần lượt: API là gì → cache là gì → cache menu hoạt động ra sao → AuthBulkhead là gì → test chứng minh điều gì.

## A. Một request đi qua ứng dụng như thế nào?

Hãy hình dung ứng dụng như một nhà hàng:

1. **Controller** là quầy nhận yêu cầu HTTP từ khách.
2. **Service** là nhân viên xử lý quy tắc nghiệp vụ.
3. **Repository** là người đi hỏi/lưu dữ liệu trong MySQL.
4. **Database (DB)** là sổ lưu dữ liệu chính thức.

Ví dụ khách gọi `GET /api/foods?categoryId=1`: request vào controller món ăn, controller gọi `FoodService`, service lấy danh sách qua cache hoặc `FoodRepository`, rồi trả `FoodDto` cho controller để gửi thành JSON.

Cache và AuthBulkhead giải quyết hai vấn đề khác nhau:

- **Cache menu** tránh hỏi DB lặp đi lặp lại khi dữ liệu đọc ít thay đổi.
- **AuthBulkhead** giới hạn bao nhiêu việc đăng nhập/đăng ký nặng CPU được chạy cùng lúc.

## B. Cache menu: giữ bản sao đọc nhanh

### Cache là gì?

Cache là vùng nhớ nhanh tạm thời, ở đây nằm trong RAM của tiến trình Java. Nếu nhiều người hỏi cùng danh sách món, lần đầu ứng dụng đọc DB và giữ kết quả trong cache. Những lần sau có thể trả kết quả từ RAM, không cần truy vấn DB.

Cache không phải nguồn dữ liệu gốc. MySQL vẫn là nơi quyết định giá, trạng thái và tồn kho khi checkout. Khi ứng dụng khởi động lại, cache trong RAM cũng mất; nó được tạo lại khi có request đọc.

### Hai loại dữ liệu được cache

Trong `FoodCacheConfiguration.java`, hai cache được đặt tên:

- `active-foods`: danh sách món ACTIVE. Khóa là `categoryId`; nếu lấy toàn bộ danh sách thì dùng chuỗi `all`.
- `active-food-details`: một món ACTIVE. Khóa là `foodId`.

Khóa giống nhãn dán trên ngăn tủ: với danh sách category 1, key là `1`; với danh sách mọi category, key là `all`. Chi tiết món id 12 được cất ở key `12` trong cache chi tiết.

### TTL, maximumSize và recordStats

`FoodCacheConfiguration.java` thiết lập:

- `expireAfterWrite(5 phút)`: entry hết hạn sau tối đa 5 phút kể từ lúc ghi vào cache. Đây là giới hạn tuổi của bản sao, không thay thế việc xóa cache khi dữ liệu đổi.
- `maximumSize(1_000)`: mỗi cache được giới hạn tối đa khoảng 1.000 entry để bộ nhớ không tăng mãi. Caffeine có thể tự loại entry khi cần giữ giới hạn.
- `recordStats()`: bật thống kê hit/miss/eviction để có thể quan sát cache. Cấu hình bật thống kê không tự nó tạo dashboard hay xuất số liệu ra log.

**Cache hit** nghĩa là tìm thấy dữ liệu trong cache. **Cache miss** nghĩa là chưa có dữ liệu, phải hỏi repository/DB rồi mới lưu lại.

### Luồng lấy danh sách và chi tiết trong `FoodService`

`getActiveFoods(categoryId)` làm theo các bước:

1. Chọn key: `all` nếu không truyền category, nếu có thì dùng chính `categoryId`.
2. Hỏi cache. Nếu tìm thấy danh sách, trả ngay.
3. Nếu không tìm thấy, hỏi repository: toàn bộ món ACTIVE hoặc món ACTIVE của category đó.
4. Nếu category có kết quả rỗng, kiểm tra category có tồn tại không để phân biệt “category hợp lệ nhưng chưa có món” với “không có category”.
5. Lưu kết quả vào cache rồi trả về.

`getFoodById(id)` tương tự, nhưng dùng cache chi tiết với key là id và khi miss thì gọi `findActiveDtoById`.

### Vì sao có khóa đọc/ghi trong `FoodService`?

`menuCacheLock` là khóa đồng bộ trong một backend instance:

- Nhiều request chỉ đọc cache được phép đi cùng lúc bằng **read lock**.
- Khi cache miss cần nạp dữ liệu, service lấy **write lock**. Sau khi lấy khóa, nó hỏi cache lần nữa. Việc hỏi lần hai rất quan trọng: có thể request khác vừa nạp xong trong lúc request hiện tại chờ khóa.
- Chỉ một request nạp cache tại một thời điểm; các request sau dùng kết quả vừa nạp.

Đây là cách tránh nhiều request cùng cache miss rồi đồng loạt truy vấn DB cho đúng một dữ liệu. Khóa này chỉ phối hợp bên trong một tiến trình Java, không khóa các backend instance khác.

### Invalidation: xóa bản sao cũ sau khi dữ liệu đổi

Nếu admin sửa giá món nhưng cache vẫn còn giá cũ, khách có thể nhìn thấy dữ liệu cũ. Vì vậy các thao tác tạo, sửa, ẩn món gọi `evictMenuCachesAfterCommit`:

- Xóa toàn bộ cache danh sách vì một món có thể làm thay đổi danh sách ở nhiều category hoặc trạng thái hiển thị.
- Nếu biết `foodId`, xóa cache chi tiết của món đó.
- Tạo món mới không cần xóa cache chi tiết theo id vì chưa có entry chi tiết cũ cho id đó; nhưng vẫn phải xóa danh sách.

Tên `AfterCommit` thể hiện một điểm an toàn quan trọng. Service đăng ký thao tác xóa cache chạy **sau khi transaction DB commit thành công**. Nếu transaction rollback, cache không bị xóa như thể dữ liệu đã được lưu. Nếu không có transaction synchronization, thao tác xóa chạy ngay.

Thay đổi tồn kho qua `reserveStock` và `releaseStock` cũng đăng ký xóa cache chi tiết/danh sách sau commit, vì tồn kho được hiển thị trên menu có thể thay đổi.

### Vì sao checkout không lấy tồn kho từ cache?

Cache menu có thể cũ trong vài khoảnh khắc và chỉ tồn tại trong một instance. Nếu dùng nó để quyết định bán hàng, hai request có thể cùng tin rằng còn một món. Do đó checkout đọc và cập nhật tồn kho bằng repository/transaction DB; cache chỉ phục vụ dữ liệu hiển thị và được xóa sau khi kho thay đổi.

### Tắt cache để làm gì?

`app.cache.enabled` trong `application.yml` lấy giá trị từ `APP_CACHE_ENABLED` (mặc định `true`). Khi bật, Spring tạo `CaffeineCacheManager`; khi tắt, tạo `NoOpCacheManager`, tức là API vẫn chạy nhưng cache không giữ dữ liệu. Chế độ này hữu ích để so sánh có cache/không cache hoặc điều tra lỗi.

### Các test cache đang chứng minh điều gì?

- `FoodCacheIntegrationTest`: cùng key được gọi hai lần thì repository được gọi một lần; category và `all` có key riêng; tạo/sửa/ẩn/trừ kho làm entry liên quan bị xóa và lần đọc sau lấy dữ liệu mới.
- `FoodCacheDisabledTest`: khi tắt cache, hai lần đọc gọi repository hai lần.
- `OrderIntegrationTest`: checkout không dựa vào cache cũ để quyết định giá/trạng thái/tồn kho; đồng thời có kiểm thử các luồng transaction checkout/hủy khác.

Tên “IntegrationTest” ở test cache cần hiểu đúng: test này khởi tạo Spring context và ghép các bean thật liên quan tới cache/service, nhưng repository được mock, không phải mỗi test trong file đều kết nối MySQL thật. Các test DB thật nằm trong `OrderIntegrationTest` với Testcontainers.

## C. A1 AuthBulkhead: giới hạn việc đăng nhập nặng

### Vấn đề nền tảng

Đăng nhập thường phải kiểm tra mật khẩu bằng BCrypt. Đây là phép tính cố ý tốn CPU để làm mật khẩu khó đoán. Nếu quá nhiều request đăng nhập chạy cùng lúc, chúng có thể chiếm hết CPU và làm API khác chậm theo.

### Bulkhead nghĩa là gì?

“Bulkhead” là vách ngăn chia khoang trên tàu. Nếu một khoang ngập nước, các khoang khác vẫn hoạt động. Trong ứng dụng, AuthBulkhead tạo giới hạn riêng cho phần đăng nhập/đăng ký để tải xác thực không chiếm toàn bộ tài nguyên.

### Semaphore, permit và hàng chờ

`AuthBulkhead.java` dùng `Semaphore` như một số lượng vé vào cửa:

- `maxConcurrent` là số permit (vé). Mặc định cấu hình là **3**, nên tối đa 3 tác vụ auth chạy bên trong bulkhead cùng lúc.
- Nếu hết vé, request có thể xếp hàng, tối đa `maxWaiting` (mặc định **80**).
- Request chờ tối đa `maxWaitMs` (mặc định **2500 ms**).
- Nếu hàng chờ đầy hoặc hết thời gian mà chưa có vé, bulkhead ném `OverloadedException`.
- Khi công việc kết thúc, khối `finally` trả permit về semaphore, kể cả khi xử lý bên trong ném lỗi. Nhờ vậy vé không bị mất vĩnh viễn.

`Semaphore` được tạo với chế độ công bằng (`true`), nghĩa là có xu hướng cấp vé theo thứ tự request chờ, tránh request mới liên tục chen lên trước.

Biến `waiting` đếm số request đang đợi. Khối đồng bộ quanh việc kiểm tra/tăng biến này ngăn nhiều thread cùng thấy “còn chỗ” rồi vượt quá giới hạn hàng chờ.

### AuthBulkhead được gọi ở đâu?

Trong `AuthController`:

- Với `/api/auth/token`, controller kiểm tra định dạng email/mật khẩu và rate limit trước, rồi gọi `bulkhead.execute(() -> login.login(...))`.
- Với `/api/auth/register`, controller kiểm tra/chuẩn hóa dữ liệu trước, rồi gọi `bulkhead.execute(() -> register.register(...))`.

Như vậy dữ liệu sai định dạng bị từ chối sớm, không chiếm chỗ xử lý auth. Phần nghiệp vụ thật chạy bên trong `execute` và chịu giới hạn đồng thời.

### Quá tải được trả thành HTTP 503 như thế nào?

`AuthBulkhead` không tự tạo HTTP response; nó chỉ ném `OverloadedException`. `AuthErrors` bắt exception này rồi trả:

- HTTP **503 Service Unavailable**;
- header `Retry-After` (mặc định 1 giây) để client biết có thể thử lại sau;
- JSON có code `AUTH_OVERLOADED`;
- `Cache-Control: no-store` để response lỗi xác thực không bị cache.

Đây là “từ chối có kiểm soát”: một số request auth quá tải bị từ chối nhanh, để dành tài nguyên cho phần còn lại của ứng dụng.

### Bật/tắt và tham số cấu hình

`AdapterConfiguration.java` đọc các thuộc tính:

- `byteme.auth.bulkhead.enabled` — bật/tắt, mặc định `true`.
- `max-concurrent` — mặc định 3.
- `max-waiting` — mặc định 80.
- `max-wait-ms` — mặc định 2500 ms.
- `retry-after-seconds` — mặc định 1 giây.

Các biến môi trường tương ứng được liệt kê trong `.env.example` và truyền qua `compose.yaml`. Khi bulkhead tắt, `execute` gọi thẳng tác vụ, không giới hạn.

### Test A1 đọc theo tình huống

- `rejectsWhenConcurrentAndWaitingCapacityAreFull`: giữ một tác vụ đang chạy, cho một tác vụ chờ, rồi xác nhận tác vụ thứ ba bị từ chối khi cấu hình chỉ cho một chỗ chạy và một chỗ chờ.
- `timesOutAndReleasesPermitWhenActionThrows`: xác nhận request chờ quá hạn bị từ chối; sau đó tác vụ đầu tiên ném lỗi nhưng permit vẫn được trả, tác vụ kế tiếp chạy được.
- `disabledModeBypassesLimits`: xác nhận tắt bulkhead thì gọi thẳng công việc.
- `AuthWebAndServiceTest`: xác nhận exception trở thành HTTP 503, có `Retry-After`, `no-store`, mã lỗi đúng; dữ liệu đăng nhập sai bị từ chối trước khi vào bulkhead.

## D. Cách trình bày ngắn gọn khi được hỏi

**Về cache:** “Em dùng Caffeine cache danh sách món ACTIVE theo category và chi tiết món theo id. Cache có TTL 5 phút, giới hạn 1.000 entry, bật thống kê và có cờ tắt. Khi dữ liệu món/tồn kho đổi, em xóa danh sách và detail liên quan sau khi transaction commit. Checkout vẫn đọc tồn kho trực tiếp từ DB để không quyết định bán hàng bằng cache có thể cũ.”

**Về A1:** “Em giới hạn phần BCrypt bằng AuthBulkhead: tối đa 3 auth chạy đồng thời, tối đa 80 request chờ trong 2,5 giây. Hết chỗ thì trả 503 `AUTH_OVERLOADED` kèm `Retry-After`. Permit luôn được trả trong `finally`; có test cho đầy tải, timeout, lỗi trong tác vụ, chế độ tắt và phản hồi HTTP.”

**Về phạm vi cá nhân:** “Cache là nhiệm vụ chính được giao rõ cho Thành viên 3. A1 trong kế hoạch ghi Thành viên 2 hoặc 3; em nhận A1 theo phân công nhóm. A4 và benchmark A2 là nhiệm vụ chính của Thành viên 2 và 1 theo kế hoạch.”

---

# Phụ lục học sâu: cấu trúc, công nghệ, luồng chạy và đọc code

## 1. Sơ đồ cấu trúc của phần việc

```text
Client (trình duyệt, app hoặc k6)
       |
       | HTTP: GET /api/foods, POST /api/auth/token
       v
Controller (FoodController / AuthController)
       |
       | gọi phương thức Java
       v
Service / cơ chế bảo vệ (FoodService / AuthBulkhead)
       |                         |
       | cache hit               | cache miss / cần dữ liệu chính thức
       v                         v
RAM của tiến trình Java      Repository / LoginService
                                 |
                                 v
                              MySQL

Khi admin ghi món: transaction MySQL commit xong -> xóa cache liên quan.
Khi auth quá tải: AuthBulkhead ném exception -> AuthErrors đổi thành HTTP 503.
```

Đây là kiến trúc phân tầng. Controller hiểu HTTP; service hiểu nghiệp vụ; repository hiểu cách truy vấn DB. Caffeine là bộ nhớ đệm nằm giữa service và repository cho một số thao tác đọc. AuthBulkhead nằm trên đường gọi nghiệp vụ xác thực để giới hạn tải trước khi BCrypt chạy.

## 2. Định nghĩa cấu trúc Spring Boot và các khái niệm Java cần biết

### HTTP, endpoint, request và response

- **HTTP** là giao thức để client gửi yêu cầu tới server.
- **Endpoint** là một địa chỉ và phương thức cụ thể. Ví dụ `GET /api/foods` đọc danh sách; `POST /api/foods` tạo món.
- **Request** là dữ liệu client gửi lên; **response** là status, header và nội dung server trả về.
- `200 OK` thường có nghĩa thao tác đọc/thay đổi thành công; `201 Created` nghĩa đã tạo tài nguyên; `204 No Content` nghĩa thành công nhưng không có body; `503 Service Unavailable` nghĩa server tạm thời không thể xử lý.
- `@RequestParam` lấy tham số trên URL, ví dụ `?categoryId=1`; `@PathVariable` lấy một phần của đường dẫn, ví dụ `/api/foods/12`; `@RequestBody` đọc JSON trong body.

### Controller, Service, Repository, DTO và Entity

- **Controller** nhận HTTP và chuyển dữ liệu sang lời gọi Java. Nó không nên tự viết quy tắc nghiệp vụ hoặc SQL.
- **Service** phối hợp nghiệp vụ: kiểm tra, đọc/ghi, gọi cache, bắt đầu transaction.
- **Repository** là abstraction để đọc/ghi DB. `FoodRepository` trả `FoodDto` cho các truy vấn đọc thực đơn.
- **Entity** (`Food`) là đối tượng gắn với bảng DB và thường được ORM quản lý.
- **DTO** (`FoodDto`) là hình dạng dữ liệu trả qua API. Dùng DTO giúp API không buộc phải trả trực tiếp toàn bộ entity.
- **ORM/JPA** ánh xạ object Java với bảng/row DB. `@Transactional` đánh dấu phần việc dùng chung một transaction DB; khi phương thức kết thúc bình thường thì commit, khi lỗi runtime phù hợp thì rollback theo cấu hình Spring.

### Dependency injection và Bean

Spring tạo các object được quản lý, gọi là **bean**, rồi truyền chúng vào nơi cần dùng. Ví dụ `FoodController` nhận `FoodService`; `FoodService` nhận repository và cache manager qua constructor. Việc này gọi là **dependency injection**. Lợi ích là mỗi lớp tập trung một trách nhiệm và test có thể thay repository thật bằng mock.

`@Configuration` đánh dấu lớp khai báo cấu hình Spring; `@Bean` đánh dấu phương thức tạo object do Spring quản lý; `@Service` và `@RestController` cũng giúp Spring nhận diện lớp ở tầng tương ứng.

### Từ khóa Java xuất hiện trong phần này

- **Interface** mô tả hành vi mà object cung cấp, không nhất thiết nói cách thực hiện. `CacheManager` là abstraction của Spring; hiện cấu hình có thể trả về manager Caffeine hoặc manager không cache.
- **Generic** như `Supplier<T>` cho phép viết hàm dùng được với nhiều kiểu kết quả. `execute(Supplier<T>)` nhận một tác vụ và trả lại kết quả cùng kiểu `T`.
- **Lambda** như `() -> login.login(command)` là cách viết ngắn cho một tác vụ chưa chạy. `AuthBulkhead` quyết định khi nào tác vụ đó được chạy.
- **Exception** là tín hiệu lỗi đi ngược qua call stack. `OverloadedException` báo rằng cơ chế bulkhead không nhận thêm công việc.
- **`finally`** luôn chạy khi rời khỏi khối `try`, dù thành công hay có lỗi. Vì vậy đây là nơi phù hợp để trả permit.
- **Thread** là luồng thực thi. Web server thường xử lý nhiều request bằng nhiều thread; nhiều thread có thể cùng chạy một đoạn code.
- **`AtomicInteger`** hỗ trợ tăng/giảm số nguyên an toàn khi nhiều thread cùng truy cập.
- **`synchronized`** tạo vùng loại trừ lẫn nhau: tại một thời điểm chỉ một thread đi vào phần code được khóa trên cùng object.

## 3. Công nghệ cache: Spring Cache và Caffeine

### Caffeine là gì?

Caffeine là thư viện cache cho Java. Nó lưu key/value trong bộ nhớ của ứng dụng, hỗ trợ giới hạn kích thước, hết hạn entry và thống kê. Trong dự án, dependency được khai báo trong `pom.xml` cùng `spring-boot-starter-cache`.

### Spring Cache là gì?

Spring Cache là lớp abstraction chung. Code service hỏi `CacheManager` và `Cache`, thay vì tự quản lý một `Map` toàn cục. `CaffeineCacheManager` nối abstraction đó với thư viện Caffeine. `NoOpCacheManager` có cùng API nhưng không giữ giá trị, nhờ đó có thể tắt cache mà không cần viết nhánh nghiệp vụ khác.

Lưu ý: code hiện tại gọi `cache.get`, `cache.put`, `cache.clear`, `cache.evict` trực tiếp trong `FoodService`; nó **không** dùng annotation kiểu `@Cacheable` để Spring tự bọc phương thức. `@EnableCaching` bật hạ tầng Spring Cache, còn thao tác cache cụ thể do service điều khiển.

### Đọc `FoodCacheConfiguration.java` từ trên xuống

1. `@Configuration`: đây là lớp cấu hình Spring.
2. `@EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)`: bật hạ tầng cache của Spring và đặt thứ tự cao cho advisor cache. Trong implementation này, thao tác cache vẫn được gọi tường minh trong service.
3. Hai hằng `FOOD_LIST_CACHE` và `FOOD_DETAIL_CACHE`: tên cache dùng chung để tránh gõ sai chuỗi ở nhiều nơi.
4. `@Bean foodCacheManager()`: tạo manager thật khi `app.cache.enabled=true`; `matchIfMissing=true` nghĩa thiếu cấu hình thì mặc định bật.
5. `manager.setCacheNames(...)`: chỉ đăng ký hai cache danh sách và chi tiết.
6. `Caffeine.newBuilder()`: tạo bộ quy tắc cho cache: tối đa 1.000 entry, hết hạn 5 phút sau lần ghi, bật thu thập thống kê.
7. `@Bean noOpFoodCacheManager()`: khi `app.cache.enabled=false`, Spring cung cấp manager không lưu dữ liệu.

Hai method bean có điều kiện đối nghịch nên trong cấu hình bình thường chỉ một `CacheManager` phù hợp được tạo.

### Cache key và tính đúng của key

Cache key phải phân biệt mọi đầu vào có thể làm thay đổi kết quả. Danh sách category 2 và category 9 không được dùng chung key. Danh sách tất cả món cũng phải có key riêng. Vì vậy `getActiveFoods` dùng `categoryId` hoặc chuỗi `all`.

Chi tiết món chỉ phụ thuộc vào `foodId`, nên id là key. Nếu trong tương lai response phụ thuộc thêm ngôn ngữ, cửa hàng, quyền người dùng hoặc bộ lọc khác thì key có thể phải chứa các thông tin đó nữa.

Cache hiện chỉ chứa kết quả thành công. Khi món không tồn tại, `getFoodById` ném lỗi trước khi `cache.put`, nên lỗi không bị cất như dữ liệu bình thường.

## 4. Phân tích từng luồng cache trong `FoodService`

### Luồng đọc danh sách: `getActiveFoods(categoryId)`

Phương thức được đánh dấu `@Transactional(readOnly = true)`. `readOnly` báo với Spring/ORM rằng đây là luồng đọc; nó không tự tạo cache và không thay đổi logic key.

**Lần đầu, cache miss:**

1. Chọn `key = "all"` khi category không truyền; nếu có thì key là số category.
2. Lấy cache `active-foods` từ `CacheManager`.
3. Lấy read lock để thử đọc cache. Nếu có `FoodDto` list, trả ngay.
4. Nếu không có, nhả read lock rồi lấy write lock. Không nâng cấp trực tiếp read lock lên write lock vì kiểu nâng cấp đó có thể gây deadlock giữa các reader.
5. Thử đọc cache lần nữa. Một thread khác có thể đã nạp dữ liệu trong lúc thread này chờ write lock.
6. Nếu vẫn miss, gọi query repository phù hợp: `findAllActiveDtos()` hoặc `findActiveDtosByCategoryId(categoryId)`.
7. Nếu category có danh sách rỗng, gọi `requireCategory` để xác nhận category tồn tại; category tồn tại nhưng không có món vẫn có thể là kết quả hợp lệ.
8. `cache.put(key, foods)` lưu list; trả list cho caller.
9. `finally` nhả write lock, kể cả khi repository ném lỗi.

**Lần sau, cache hit:** các bước dừng ở bước 3; repository không cần chạy.

### Luồng đọc chi tiết: `getFoodById(id)`

Luồng tương tự danh sách, nhưng dùng cache `active-food-details`, key là id, và gọi `findActiveDtoById(id)` khi miss. Repository chỉ tìm món ACTIVE; không tìm thấy thì `foodNotFound()` tạo lỗi nghiệp vụ 404.

### Luồng admin tạo món: `createFood(request)`

1. `@Transactional` mở transaction ghi.
2. Kiểm tra category tồn tại.
3. Chuẩn hóa tên và từ chối tên trùng.
4. Tạo entity `Food`, áp dụng giá trị mặc định cho stock/status nếu request không gửi.
5. `foodRepository.save(food)` lưu entity trong transaction.
6. Tạo DTO response.
7. Gọi `evictMenuCachesAfterCommit(null)`: đăng ký xóa cache danh sách sau commit; không truyền id vì id món mới không có detail cache cũ.
8. Khi transaction commit thành công, callback xóa toàn bộ `active-foods`. Nếu transaction rollback, callback `afterCommit` không được gọi.

### Luồng admin sửa và ẩn món

`updateFood` khóa/tải món bằng `findByIdForUpdate`, kiểm tra category và tên trùng, cập nhật các trường được phép rồi đăng ký xóa list cache và detail cache theo id sau commit.

`deleteFood` ở nghiệp vụ này là **ẩn mềm**, không xóa row vật lý: nó đặt `status` thành `INACTIVE`. Do query public chỉ lấy món ACTIVE, lần đọc tiếp theo sẽ không còn trả món đó. Cache danh sách và detail của món bị xóa sau commit.

### Luồng reserve/release stock

Checkout hoặc hủy đơn có thể làm tồn kho thay đổi. `reserveStock`/`releaseStock` cập nhật tồn kho trong transaction rồi đăng ký invalidation. Khi concurrency control bật, repository dùng các câu lệnh cập nhật DB; sau đó code đọc lại snapshot để tạo kết quả. Nếu cập nhật thất bại do thiếu hàng hoặc xung đột, ném `BusinessException`; transaction không commit và cache không bị xóa như thể cập nhật đã thành công.

Phần concurrency control thuộc phạm vi chính của Thành viên 2; phần liên quan của Thành viên 3 ở đây là bảo đảm cache menu không tiếp tục giữ tồn kho hiển thị cũ sau khi transaction kho commit.

### Phương thức `evictMenuCachesAfterCommit`

- Tạo một `Runnable` chứa thao tác xóa cache.
- Runnable lấy write lock để không chạy song song với quá trình cache-fill.
- Xóa toàn bộ list cache; nếu có foodId thì xóa detail entry đó.
- Nếu Spring đang theo dõi synchronization transaction, đăng ký callback `afterCommit`; nếu không, chạy ngay.

Ý đồ phối hợp khóa: cache-fill và invalidation dùng cùng write lock. Nhờ vậy một thread không thể xóa cache trong lúc thread khác đang nạp snapshot cũ rồi ghi snapshot đó trở lại sau khi invalidation hoàn tất.

## 5. Công nghệ đồng thời trong A1: Semaphore và giới hạn tải

### Vì sao `maxConcurrent` và `maxWaiting` là hai giới hạn khác nhau?

`maxConcurrent=3` giới hạn số tác vụ đang thực sự chạy trong vùng được bảo vệ. Các request chờ vẫn chiếm thread HTTP của server dù chưa chạy BCrypt, nên cũng cần chặn số lượng. `maxWaiting=80` giới hạn hàng chờ để không tích lũy vô hạn request/thread.

Ví dụ minh họa với cấu hình thật: 3 request đang dùng đủ 3 permit; tối đa 80 request kế tiếp có thể chờ tối đa 2,5 giây; request vượt quá chỗ chờ bị từ chối ngay. Nếu một request đang chờ quá 2,5 giây mà chưa lấy được permit, nó bị từ chối.

### Phân tích `AuthBulkhead.java` theo từng thành phần

1. `OverloadedException`: exception riêng để phân biệt “đang quá tải” với sai mật khẩu hay lỗi DB. Nó mang theo số giây client nên chờ trước khi thử lại.
2. `enabled`: cờ bỏ qua cơ chế khi tắt.
3. `Semaphore permits`: số vé chạy đồng thời; constructor tạo semaphore công bằng với `maxConcurrent` vé.
4. `AtomicInteger waiting`: đếm thread đang xếp hàng.
5. Constructor kiểm tra cấu hình vô lý: concurrent phải lớn hơn 0, waiting và wait time không âm, retry-after phải lớn hơn 0.
6. `execute(Supplier<T> action)`: phương thức generic nhận công việc cần giới hạn và trả kết quả của nó.
7. Nếu tắt, gọi ngay `action.get()`.
8. Nếu bật, thử `tryAcquire(0, MILLISECONDS)`: lấy permit ngay, không chờ.
9. Nếu không lấy được, đồng bộ trên `waiting`, kiểm tra hàng chờ đã đủ chưa, rồi tăng số đang chờ.
10. Gọi `tryAcquire(maxWaitMs, MILLISECONDS)`: chờ permit có thời hạn.
11. Sau khi chờ xong, giảm `waiting` dù lấy được permit hay timeout.
12. Nếu không lấy được permit, ném quá tải; nếu được, chạy `action.get()`.
13. Trong `finally`, nhả permit nếu đã lấy được. Nếu thread bị interrupt khi chờ, khôi phục cờ interrupt bằng `Thread.currentThread().interrupt()` rồi chuyển thành quá tải.

`Supplier<T>` rất hợp ở đây vì bulkhead cần nhận công việc dưới dạng “hàm chưa chạy”. Nếu controller tự chạy login trước rồi mới đưa kết quả vào bulkhead thì đã quá muộn: BCrypt đã tiêu thụ CPU trước khi giới hạn.

### Luồng HTTP A1 đầy đủ

`POST /api/auth/token` → `AuthController.login` → kiểm tra email/password → rate limit theo email → tạo lambda gọi `LoginService.login` → `AuthBulkhead.execute` xin permit → `LoginService` xác thực mật khẩu/BCrypt → trả token. Nếu hết chỗ, `execute` ném `OverloadedException` → `AuthErrors.overloaded` bắt exception → HTTP 503, `Retry-After: 1`, `Cache-Control: no-store`, body code `AUTH_OVERLOADED`.

`POST /api/auth/register` cũng gọi bulkhead quanh `register.register`. Việc kiểm tra/chuẩn hóa request xảy ra trước phần nặng, để input sai không chiếm permit.

### Tại sao trả 503 thay vì chờ mãi?

Chờ vô thời hạn khiến thread bị giữ lại, hàng chờ tiếp tục phình ra và làm dịch vụ suy giảm nặng hơn. Từ chối rõ ràng bằng 503 giới hạn thời gian tài nguyên bị giữ, đồng thời header `Retry-After` báo cho client thử lại sau. Đây là một lựa chọn đánh đổi: một phần request đăng nhập bị từ chối lúc đỉnh tải để phần còn lại của hệ thống có cơ hội phản hồi.

## 6. Cấu hình và cách chạy trong workspace

Các lệnh dưới đây dành cho PowerShell tại thư mục gốc repo `ByteMe-master`.

### Chạy ứng dụng

```powershell
.\mvnw.cmd spring-boot:run
```

Ứng dụng cần cấu hình MySQL và các secret theo `README.md`/`.env.example`. Nếu môi trường local chưa có DB/khóa RSA phù hợp, ứng dụng có thể không khởi động; đây là yêu cầu môi trường chứ không phải lỗi cache.

### Bật hoặc tắt cache

Trong cùng cửa sổ PowerShell có thể đặt biến trước khi chạy:

```powershell
$env:APP_CACHE_ENABLED = "true"
.\mvnw.cmd spring-boot:run
```

Để tắt:

```powershell
$env:APP_CACHE_ENABLED = "false"
.\mvnw.cmd spring-boot:run
```

Khi dùng Compose, `.env.example` mô tả biến; cần có file môi trường local tương ứng theo hướng dẫn dự án. Compose truyền `APP_CACHE_ENABLED` vào container backend.

### Chạy các test nhỏ đúng phần đang học

```powershell
.\mvnw.cmd -Dtest=FoodCacheIntegrationTest,FoodCacheDisabledTest test
.\mvnw.cmd -Dtest=AuthBulkheadTest test
.\mvnw.cmd -Dtest=AuthWebAndServiceTest test
```

Test cache `FoodCacheIntegrationTest` dùng Spring context nhưng mock repository; test `OrderIntegrationTest` có các ca DB/Testcontainers và có thể cần Docker đang chạy. Nếu muốn chạy đúng ca tích hợp checkout/cache:

```powershell
.\mvnw.cmd -Dtest=OrderIntegrationTest test
```

Không cần chạy lại test để hiểu code; các lệnh trên là cách tái hiện khi muốn xác minh trên máy. Chạy toàn bộ suite bằng `.\mvnw.cmd test` có thể cần Docker/Testcontainers và mất nhiều thời gian hơn.

### Gọi thử API

Sau khi ứng dụng chạy và có dữ liệu DB:

```powershell
Invoke-RestMethod "http://localhost:8080/api/foods"
Invoke-RestMethod "http://localhost:8080/api/foods?categoryId=1"
Invoke-RestMethod "http://localhost:8080/api/foods/1"
```

Gọi lần đầu và lần sau cùng URL để đi qua cache hit/miss, nhưng response giống nhau nên chỉ nhìn JSON không đủ chứng minh cache hit. Muốn chứng minh cần xem cache statistics/metrics hoặc kiểm tra số lần repository query bằng test. `recordStats()` đã bật thống kê trong cache, nhưng code hiện không tự xuất những số liệu đó thành endpoint/log.

## 7. Cách đọc test như một câu chuyện

### Cache test

Trong `FoodCacheIntegrationTest`, Mockito cấu hình repository trả các kết quả theo thứ tự. Test gọi cùng phương thức hai lần rồi `verify(..., times(1))`. Đây là bằng chứng lần hai lấy từ cache, không hỏi repository lại. Sau khi tạo/ẩn/sửa món, test kiểm tra entry đã bị xóa (`assertNull`) và lần đọc mới lấy kết quả mới.

### Bulkhead test

Test tạo `CountDownLatch` để cố ý giữ request thứ nhất bên trong `execute`. Latch thứ hai cho phép test quyết định khi nào thả request. Nhờ đó test tạo được trạng thái đồng thời có kiểm soát thay vì hy vọng các thread tình cờ chạy đúng lúc.

- Request thứ nhất lấy permit và bị giữ lại.
- Request thứ hai phải đợi.
- Request thứ ba bị từ chối khi hàng chờ đã đầy.
- Test thả latch, request thứ nhất kết thúc và permit được trả; request thứ hai tiếp tục.

Test timeout giữ permit quá thời gian cho phép để xác nhận request chờ bị từ chối. Sau khi tác vụ bên trong ném lỗi, test gọi lại để xác nhận permit vẫn được trả ở `finally`.

## 8. Những điểm nên nói chính xác khi thuyết trình

- Cache là **in-process**, ở RAM một instance; không phải Redis và không đồng bộ giữa nhiều instance.
- TTL 5 phút là thời gian sống tối đa dự phòng; tính đúng của thay đổi dữ liệu dựa vào invalidation sau commit, không chỉ chờ TTL.
- `recordStats()` bật thống kê ở Caffeine, nhưng source này chưa có dashboard hay endpoint trình bày hit ratio.
- Cache chỉ là bản sao tăng tốc đọc. Checkout lấy tồn kho/giá/trạng thái quyết định từ transaction DB.
- AuthBulkhead giới hạn auth, không giới hạn toàn bộ API. Nó giảm khả năng BCrypt chiếm CPU/thread quá mức nhưng không đảm bảo tuyệt đối các request auth khác không bao giờ chậm.
- HTTP 503 `AUTH_OVERLOADED` là phản hồi quá tải có chủ đích, khác lỗi sai mật khẩu (401) hoặc dữ liệu sai (400).
- Test chứng minh các kịch bản đã viết; không nên nói test đảm bảo mọi lịch chạy đồng thời có thể xảy ra trong production.

---

# So sánh luồng chạy và kết quả: Base so với sau cải tiến

## 1. Luồng đọc thực đơn trước và sau cache

### Base: request đọc nào cũng đi tới MySQL

```text
Client
  -> GET /api/foods?categoryId=1
  -> FoodController.getFoods(1)
  -> FoodService.getActiveFoods(1)
  -> FoodRepository.findActiveDtosByCategoryId(1)
  -> MySQL chạy query
  -> DTO quay lại client

Request tiếp theo cùng URL: lại đi qua repository và MySQL.
```

Trong Base chưa có lớp giữ kết quả đọc lặp lại. Nếu 100 request cùng hỏi category 1, cả 100 request đều cần đi tới DB. Khi DB hoặc CPU đang bận, request chờ lâu hơn; MySQL cũng phải lặp lại công việc lấy cùng tập dữ liệu.

### Sau cải tiến: cache miss nạp một lần, cache hit trả từ RAM

```text
Request đầu tiên
Client -> Controller -> FoodService -> cache miss
       -> Repository -> MySQL -> lưu DTO vào Caffeine -> response

Request lặp cùng key
Client -> Controller -> FoodService -> cache hit -> response
                                  (không gọi Repository/MySQL)
```

Khác biệt chính là bước giữa `FoodService` và `FoodRepository`. Với dữ liệu có sẵn trong cache, request dừng ở RAM của JVM. Nếu key chưa có hoặc entry hết TTL/bị invalidation thì service mới quay lại repository.

### Luồng ghi thực đơn sau cải tiến

```text
Admin -> POST/PUT/DELETE /api/foods
      -> FoodController -> FoodService mở transaction
      -> cập nhật MySQL
      -> đăng ký callback xóa cache
      -> DB commit thành công
      -> callback afterCommit xóa cache list và detail liên quan
      -> request đọc kế tiếp cache miss, nạp dữ liệu mới
```

Nếu ghi DB thất bại và rollback, callback `afterCommit` không xóa cache. Như vậy cache không bị làm mới dựa trên một thay đổi chưa được lưu chính thức.

## 2. So sánh benchmark cache

### Bộ benchmark Kaggle: Base → DB → db-cache

Báo cáo cache ghi cấu hình 50 VU/pacing 100 ms, dataset 6.000 món, MySQL 8.4.13; mỗi endpoint có ba lượt. Số liệu danh mục và chi tiết:

| Endpoint / mốc | P95 (ms) | Request/s | MySQL CPU trung bình |
| --- | ---: | ---: | ---: |
| Danh mục — Base | 150,68 | 241,58 | 184,5% |
| Danh mục — DB tối ưu | 125,10 | 268,83 | 202,2% |
| Danh mục — DB + cache ấm | 7,53 | 475,83 | 1,3% |
| Chi tiết — Base | 6,30 | 479,59 | 35,9% |
| Chi tiết — DB tối ưu | 6,33 | 477,78 | 40,0% |
| Chi tiết — DB + cache ấm | 4,35 | 484,08 | 1,3% |

Theo các số này, ở workload danh mục, P95 của mốc DB + cache ấm thấp hơn Base khoảng 95,0% (`(150,68 - 7,53) / 150,68`), throughput gần gấp 1,97 lần. MySQL CPU được báo cáo giảm từ 184,5% xuống 1,3%. Ở chi tiết món, P95 thấp hơn khoảng 31,0%, throughput gần như tương đương, còn MySQL CPU giảm từ 35,9% xuống 1,3%.

**Cách đọc đúng:** chỉ số `184,5% CPU` trên máy 4 vCPU có nghĩa tiến trình MySQL dùng trung bình tương đương khoảng 1,845 lõi CPU trong khoảng đo, không phải 184,5% của toàn bộ máy theo nghĩa vượt tổng năng lực máy. Báo cáo cũng ghi CPU host gần 99,2% ở Base/DB danh mục, nên máy gần bão hòa trong những lượt đó.

### Benchmark bật/tắt cache ở RATE=30

Một phép đo khác so sánh cache bật/tắt với workload gồm 40% toàn menu, 30% danh mục, 30% chi tiết. Báo cáo ghi P95 giảm:

| Nhóm request | Cache tắt P95 | Cache bật P95 | Mức giảm được báo cáo |
| --- | ---: | ---: | ---: |
| Toàn menu | 42.960 ms | 12.169 ms | 71,7% |
| Danh mục | 10.532 ms | 4.089 ms | 61,2% |
| Chi tiết món | 3.494 ms | 2.504 ms | 28,3% |

Cả sáu lượt trong báo cáo có 0 HTTP error và 0 dropped iteration. Tuy nhiên, ZIP raw của benchmark này không ghi source SHA, MySQL, Kaggle/runtime, CPU/RAM đầy đủ; vì vậy nên gọi đây là phép đo bật/tắt cache riêng có metadata hạn chế, không trộn thành cùng bộ cấu hình với benchmark Kaggle 50 VU.

### Giới hạn khi kết luận về cache

Kết quả Kaggle `db-cache` dùng SHA `02635a5...`; tài liệu ghi rõ cơ chế cache-fill/invalidation đã đổi trong source hiện tại. Vì vậy các số đó cho thấy tác dụng ở mốc triển khai cache lịch sử, nhưng không phải phép đo chính xác trên từng byte của source cuối. Mức cải thiện danh mục rất lớn cũng chịu ảnh hưởng của việc DB + cache so với baseline trong benchmark; không nên quy toàn bộ chênh lệch cho riêng Caffeine nếu mốc DB/query cũng thay đổi.

## 3. Luồng đăng nhập trước và sau A1

### Base: không có giới hạn đồng thời riêng cho BCrypt

```text
Request login -> AuthController kiểm tra input/rate limit
              -> LoginService xác minh mật khẩu bằng BCrypt
              -> trả kết quả
```

Khi nhiều request tới cùng lúc, nhiều phép BCrypt có thể chạy đồng thời. BCrypt cố ý tốn CPU; tranh chấp CPU làm login và các API đọc khác cùng chậm. Base không có giới hạn riêng ở vị trí chạy phép xác minh mật khẩu.

### Sau A1: cho qua bulkhead trước khi chạy nghiệp vụ auth

```text
Request login/register
  -> AuthController kiểm tra input (và login rate limit)
  -> AuthBulkhead xin permit
       | có permit: chạy LoginService/RegisterService -> trả kết quả -> nhả permit
       | hết permit nhưng còn chỗ chờ: chờ tối đa 2.500 ms
       | hàng chờ đầy / chờ quá hạn: ném OverloadedException
  -> AuthErrors đổi exception thành HTTP 503 + Retry-After
```

Ngưỡng tích hợp mặc định: 3 auth đang chạy, tối đa 80 request chờ, mỗi request chờ tối đa 2,5 giây. Vì 503 là từ chối chủ đích khi quá tải, dashboard k6 có thể tính nó vào `http_req_failed`; cần xem thêm `checks` và “lỗi ngoài dự kiến”, không đọc riêng tỷ lệ `http_req_failed` như thể mọi 503 đều là bug.

## 4. So sánh benchmark A1 — Base và Final tích hợp

Báo cáo A1 dùng Base và Final chạy cùng phiên Kaggle, cùng cấu hình 4 vCPU/31 GiB RAM, Java 21, MySQL 8.4.13, seed 18 món và tải tăng 50 → 200 → 500 VU. Mỗi vòng có foods, search, cart và auth token.

| Chỉ số tổng hợp | Base median | Final median | Chênh lệch / diễn giải |
| --- | ---: | ---: | --- |
| Throughput | 101,60 request/s | 740,23 request/s | Final cao hơn khoảng 7,29 lần |
| P50 tổng | 1.032,75 ms | 107,34 ms | Giảm khoảng 89,6% |
| P95 tổng | 8.190,25 ms | 362,53 ms | Giảm khoảng 95,6% |
| P99 tổng | 10.129,30 ms | 2.669,57 ms | Giảm khoảng 73,6%; đuôi trễ vẫn đáng kể |
| Java CPU trung bình | 369,83% | 286,43% | Giảm, nhưng Java vẫn dùng gần 2,86 lõi trung bình |
| AuthBulkhead 503 | 0 | median 32.027/lượt Final | Từ chối có chủ đích khi quá tải auth |

Theo endpoint, P95 foods giảm từ 3.394,34 xuống 293,25 ms; search giảm từ 2.990,71 xuống 254,34 ms; cart giảm từ 3.439,66 xuống 278,26 ms. Ba API này ghi nhận 0% lỗi ngoài dự kiến ở Final. Login P95 giảm từ 9.916,36 xuống 2.639,91 ms; trong số liệu này có cả các phản hồi 503 trả nhanh khi hệ thống quá tải.

### Cảnh báo quan trọng về quan hệ nhân quả

Benchmark này so sánh **Base với bản Final đã tích hợp nhiều thay đổi** (DB/index, cache, concurrency, A1, A4 và cấu hình liên quan), không phải thử nghiệm chỉ bật/tắt AuthBulkhead trên cùng một source. Vì vậy:

- Có thể kết luận bản Final tổng thể xử lý workload này tốt hơn Base theo số đo đã lưu.
- Có thể giải thích A1 được thiết kế để giới hạn BCrypt và bảo vệ tài nguyên cho API khác.
- Không thể quy toàn bộ mức tăng 7,29 lần throughput hoặc toàn bộ mức giảm P95 chỉ cho A1. Muốn cô lập tác động A1 cần A/B cùng commit, cùng máy, cùng dữ liệu, chỉ đổi `BYTEME_AUTH_BULKHEAD_ENABLED`.
- A1 đánh đổi việc nhận mọi request login bằng việc từ chối một phần quá tải với 503. Trong mỗi lượt Final, median 32.027 response 503; đây không phải thành công login mà là cơ chế bảo vệ tải hoạt động.

## 5. So sánh bản chất thay đổi: điều gì khác trong code?

| Chủ đề | Base | Sau cải tiến | Hiệu quả mong đợi và đánh đổi |
| --- | --- | --- | --- |
| Đọc danh sách/chi tiết | Mỗi lần gọi service truy vấn repository/DB | Kiểm tra Caffeine trước; chỉ miss mới truy vấn DB | Giảm truy vấn lặp và latency khi hit; dùng RAM và cần invalidation |
| Dữ liệu sau admin update | Không có cache để đồng bộ | Xóa list/detail liên quan sau DB commit | Lần đọc kế tiếp thấy dữ liệu DB mới; request đầu sau invalidation trả chậm hơn vì phải nạp lại |
| Tồn kho trong checkout | Đọc/ghi theo luồng giao dịch của DB | Vẫn quyết định bằng DB; cache menu chỉ là dữ liệu hiển thị | Đảm bảo cache không trở thành nguồn sự thật cho stock |
| Đăng nhập BCrypt đồng thời | Không có bulkhead riêng để giới hạn tác vụ BCrypt | Tối đa 3 chạy, tối đa 80 chờ trong 2,5 giây | Giảm cạnh tranh tài nguyên; một phần login cao điểm bị trả 503 |
| Quá tải xác thực | Nhiều request có thể tiếp tục tranh CPU/thread | Từ chối rõ ràng bằng `503 AUTH_OVERLOADED` và `Retry-After` | Client biết thử lại; cần client xử lý 503/retry phù hợp |

## 6. Câu trả lời mẫu khi được hỏi “Base khác Final ở đâu?”

“Ở Base, request đọc danh sách/chi tiết món nào cũng xuống MySQL; khi có nhiều lượt đọc trùng, DB lặp lại cùng công việc. Final kiểm tra Caffeine trước, cache theo category hoặc food id; cache có TTL 5 phút, tối đa 1.000 entry và được xóa sau commit khi món/tồn kho đổi. Checkout vẫn đọc tồn kho từ DB. Với đăng nhập, Base không giới hạn riêng số phép BCrypt chạy đồng thời; Final dùng AuthBulkhead cho tối đa 3 phép auth chạy cùng lúc, 80 request chờ trong tối đa 2,5 giây, rồi trả 503 có Retry-After nếu quá tải. Benchmark ghi nhận cải thiện Base–Final, nhưng Final gồm nhiều cải tiến cùng lúc nên em không quy toàn bộ chênh lệch cho riêng cache hoặc A1.”

---

# Hướng dẫn demo và chứng minh với giảng viên qua Swagger

## 1. Mục tiêu buổi demo

Dự án là **backend REST API**, không có giao diện web nghiệp vụ cho khách/nhân viên. Phần giao diện để trình diễn API là **Swagger UI**. Trong buổi bảo vệ, bạn dùng Swagger để gửi request và xem response; dùng code/test và báo cáo benchmark để chứng minh cơ chế bên trong.

Nên nói rõ ba lớp bằng chứng:

1. **Swagger chứng minh hợp đồng API và kết quả bên ngoài:** endpoint nào được gọi, request/response/status code ra sao, auth cần thiết không.
2. **Đọc code chứng minh cơ chế bên trong:** cache key/TTL/invalidation; AuthBulkhead/semaphore/giới hạn chờ.
3. **Test và benchmark chứng minh hành vi/hiệu năng đã đo:** test kiểm tra repository không bị gọi lại hoặc lỗi được ánh xạ đúng; benchmark cung cấp số liệu trước/sau.

Swagger không tự hiển thị cache hit hoặc CPU; chỉ nhìn hai response JSON giống nhau không chứng minh lần thứ hai lấy từ cache. Hãy kết hợp Swagger với test hoặc giải thích code, và nêu giới hạn này minh bạch.

## 2. Chuẩn bị trước ngày trình bày

### 2.1. Kiểm tra công cụ và tài liệu

- Có Java 21.
- Có Docker Desktop đang chạy nếu dùng Docker Compose/Testcontainers.
- Clone/mở đúng repo; mở sẵn `README.md`, `src/main/resources/static/openapi.yaml`, `FoodCacheConfiguration.java`, `FoodService.java`, `AuthBulkhead.java` và báo cáo cache/A1.
- Dùng Swagger UI tại `http://localhost:8080/swagger-ui/index.html`; file OpenAPI gốc được phục vụ tại `http://localhost:8080/openapi.yaml`.
- Trong Swagger, mở tag **Food** và **Auth**. Đây là tài liệu/thử API, không phải frontend nhà hàng.

### 2.2. Khởi chạy theo hướng dẫn repo trên Windows

Ưu tiên Docker Compose vì nó khởi chạy DB và backend cùng cấu hình. Trong PowerShell ở thư mục gốc repo:

```powershell
Copy-Item .env.example .env
```

Chuẩn bị RSA keys theo README (nếu môi trường chưa có):

```powershell
python -m venv .venv
.\.venv\Scripts\pip install cryptography==50.0.2
.\.venv\Scripts\python scripts/generate-keys.py
python scripts/prepare-docker-keys.py
```

Sau đó chạy:

```powershell
docker compose up --build -d
docker compose ps
```

Theo README, nạp dữ liệu `seed.sql` **một lần vào database trống**. Lệnh README dùng shell Linux bên trong container:

```powershell
docker compose exec mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" < /opt/byteme/seed.sql'
```

Đợi backend và MySQL healthy/running, rồi mở Swagger URL. Nếu Swagger không mở được, kiểm tra `docker compose ps` và log backend bằng `docker compose logs --tail 100 backend`. Không bắt đầu demo khi seed chưa nạp hoặc backend chưa kết nối DB.

> Nếu nhóm đã chuẩn bị sẵn môi trường demo có DB/keys/seed, không nạp seed lần nữa vào database đã có dữ liệu; seed là dữ liệu mẫu để nạp vào DB rỗng, không phải bước cần lặp lại mỗi lần chạy.

### 2.3. Cài đặt dữ liệu và tài khoản demo

README và `seed.sql` cung cấp tài khoản admin:

- Email: `admin@byteme.example`
- Mật khẩu: `ByteMeDemo!2026`
- Category id có sẵn: 1–6; dùng category 1 (Phở và bún) cho món demo.

Đây là tài khoản/dữ liệu phát triển của dự án. Chỉ dùng trong môi trường demo local, không dùng làm thông tin production.

### 2.4. Đăng nhập admin trên Swagger

1. Trong Swagger mở `POST /api/auth/token`.
2. Chọn **Try it out**.
3. Điền JSON:

   ```json
   {
     "email": "admin@byteme.example",
     "password": "ByteMeDemo!2026"
   }
   ```

4. Chọn **Execute**. Thành công trả `200` và JSON có `accessToken`.
5. Sao chép giá trị token. Chọn nút **Authorize** của Swagger; dán token vào ô Bearer JWT rồi xác nhận. Swagger tự gửi header `Authorization: Bearer <token>` cho endpoint có bảo vệ.
6. Chứng minh role: mô tả token trả về có user role `ADMIN`; các API tạo/sửa/ẩn món được khai báo `bearerAuth` và chỉ ADMIN được dùng.

Không dán tiền tố `Bearer ` vào ô nếu Swagger UI đã tự thêm scheme Bearer. Nếu gặp 401, kiểm tra token đã hết hạn/chưa, đã authorize chưa và có vô tình thêm hai lần tiền tố Bearer không.

## 3. Kịch bản demo cache bằng Swagger

Mục tiêu là cho thầy cô thấy API đọc thực đơn trả dữ liệu đúng trước/sau khi admin cập nhật, rồi giải thích cache hoạt động ở code. API public `GET /api/foods` và `GET /api/foods/{id}` không cần token; các thao tác `POST`, `PUT`, `DELETE /api/foods` cần token ADMIN.

### Nguyên tắc an toàn cho demo

- Tạo món thử với tên duy nhất, ví dụ `DEMO-CACHE-<ngày hoặc mã nhóm>`; tránh đụng unique name.
- Chỉ sửa/xóa đúng món vừa tạo, không sửa món seed thật.
- Ghi lại id do `POST` trả về để dùng cho GET/PUT/DELETE.
- Xóa món demo cuối buổi để trả DB về trạng thái gọn. `DELETE` là ẩn mềm, món chuyển `INACTIVE`, không xóa row vật lý.
- Nếu buổi demo bị gián đoạn, tìm món có prefix `DEMO-CACHE-` trong `GET /api/foods?categoryId=1` rồi dọn sau khi kết thúc.

### Demo A — Đọc thực đơn và tạo cache entry

1. Gọi `GET /api/foods?categoryId=1` hai lần bằng **Execute**.
2. Gọi `GET /api/foods/1` hai lần.
3. So sánh response: hai lần cùng URL phải có cùng dữ liệu nếu DB không đổi.
4. Giải thích: request đầu có khả năng cache miss, nên `FoodService` gọi repository/DB rồi lưu DTO. Request kế tiếp cùng key (`1` cho category hoặc `foodId=1`) có thể là cache hit. Dự án không thêm header “cache hit” vào response nên Swagger không thể tự chứng minh hit chỉ bằng JSON.
5. Mở `FoodService.getActiveFoods` và chỉ vào đoạn `cache.get` → repository khi miss → `cache.put`; sau đó mở test `FoodCacheIntegrationTest` chứng minh repository chỉ được gọi một lần cho các lần đọc cùng key.

### Demo B — Chứng minh invalidation sau khi admin tạo/sửa món

1. Gọi `POST /api/foods` với token ADMIN. Ví dụ body:

   ```json
   {
     "categoryId": 1,
     "name": "DEMO-CACHE-TEAM3-UNIQUE",
     "description": "Món thử để trình bày cache; sẽ ẩn sau demo.",
     "price": 12345,
     "stockQuantity": 12,
     "status": "ACTIVE"
   }
   ```

   Mong đợi `201 Created`; lưu `id` trong response.

2. Gọi `GET /api/foods?categoryId=1`. Response phải chứa món demo; thao tác này điền cache danh sách category 1.
3. Gọi `GET /api/foods/{id}` với id mới. Response có giá `12345` và tồn kho `12`; thao tác này điền cache chi tiết.
4. Gọi `PUT /api/foods/{id}` với body đầy đủ bắt buộc, thay đổi `price` thành `23456`, `stockQuantity` thành `9`:

   ```json
   {
     "categoryId": 1,
     "name": "DEMO-CACHE-TEAM3-UNIQUE",
     "description": "Đã cập nhật trong demo.",
     "price": 23456,
     "stockQuantity": 9,
     "status": "ACTIVE"
   }
   ```

   Mong đợi `200 OK`.

5. Gọi lại `GET /api/foods/{id}` và `GET /api/foods?categoryId=1`. Response phải phản ánh giá `23456`, tồn kho `9`, mô tả mới.
6. Giải thích chuỗi sự kiện: GET trước đó nạp snapshot cũ; PUT cập nhật DB; sau commit, `evictMenuCachesAfterCommit(id)` xóa cache danh sách và detail món; GET kế tiếp miss và nạp dữ liệu mới.

Lưu ý: chỉ nhìn response mới không đủ chứng minh cache đã bị invalidation, vì không cache thì DB cũng trả dữ liệu mới. Bằng chứng đầy đủ là kết hợp demo response với đoạn `afterCommit` trong `FoodService` và test invalidation trong `FoodCacheIntegrationTest`/`OrderIntegrationTest`.

### Demo C — Chứng minh ẩn món làm sạch cache

1. Gọi lại GET category và GET detail để đảm bảo có dữ liệu demo đọc được.
2. Gọi `DELETE /api/foods/{id}` bằng token ADMIN. Mong đợi `204 No Content`.
3. Gọi lại `GET /api/foods?categoryId=1`: món demo không còn trong danh sách ACTIVE.
4. Gọi `GET /api/foods/{id}`: mong đợi `404 FOOD_NOT_FOUND` vì API public chỉ trả món ACTIVE.
5. Giải thích: DELETE ở đây là soft delete, service chuyển status sang `INACTIVE`; transaction commit xong thì xóa cache list/detail. Row và tham chiếu lịch sử vẫn được giữ.

## 4. Kịch bản trình bày A1 AuthBulkhead

### Điều có thể chứng minh trực tiếp bằng Swagger

1. Thử đăng nhập admin hợp lệ; thấy `200` và access token.
2. Thử request login sai định dạng, ví dụ email `abc`; mong đợi `400`. Trong `AuthController`, validation chạy trước `bulkhead.execute`, nên input sai không tiêu permit.
3. Mở phần Responses của `POST /api/auth/token` trong Swagger/OpenAPI để chỉ ra response `503` khi quá tải.
4. Giải thích nếu bulkhead đầy: server trả `503 AUTH_OVERLOADED`, `Retry-After: 1`, `Cache-Control: no-store`.

**Không nên hứa rằng bấm Execute tuần tự vài lần trên Swagger chắc chắn tạo ra 503.** Request tuần tự kết thúc rồi mới bấm lần sau, nên thường không đồng thời chiếm hết ba permit. Swagger mô tả/gửi API; nó không phải công cụ tạo tải đồng thời chuyên dụng.

### Cách chứng minh giới hạn đồng thời đáng tin cậy

Trong buổi bảo vệ, mở `AuthBulkheadTest.java` và giải thích test dùng `CountDownLatch` để chủ động giữ request thứ nhất bên trong bulkhead:

1. Test cấu hình `maxConcurrent=1`, `maxWaiting=1` để kịch bản ngắn và dễ quan sát.
2. Request thứ nhất lấy permit; latch giữ nó chưa kết thúc.
3. Request thứ hai được đưa vào hàng chờ.
4. Request thứ ba bị ném `OverloadedException` vì hàng chờ đầy.
5. Test nhả latch; request một hoàn tất, permit được trả; request hai chạy tiếp.

Chạy kiểm chứng trước buổi demo:

```powershell
.\mvnw.cmd -Dtest=AuthBulkheadTest test
.\mvnw.cmd -Dtest=AuthWebAndServiceTest test
```

Sau đó mở Surefire output trên terminal hoặc báo cáo `report-final-phase2-a1.md`. Test web xác nhận exception được ánh xạ thành 503 + header/body đúng. Đây là bằng chứng đáng tin cậy hơn việc cố bấm nhanh trên Swagger.

### Nếu giảng viên hỏi benchmark A1

Mở `report-final-phase2-a1.md`, trình bày:

- Base và Final dùng cùng phiên Kaggle, 4 vCPU, Java 21, MySQL 8.4.13, seed 18 món; tải tăng qua 50, 200, 500 VU và có cả request auth.
- Base Java CPU trung bình 369,83%; P95 foods/search/cart lần lượt 3.394/2.991/3.440 ms.
- Final P95 foods/search/cart lần lượt 293/254/278 ms; các API này ghi 0% lỗi ngoài dự kiến.
- Final có median 32.027 response `503 AUTH_OVERLOADED` mỗi lượt. Nói rõ đây là từ chối có chủ đích để bảo vệ hệ thống; k6 tính 503 vào `http_req_failed`, nên không được gọi đó là “0 lỗi HTTP”. Báo cáo nói 0 lỗi ngoài dự kiến và checks đạt.
- Final gồm nhiều cải tiến cùng lúc, do đó số đo chứng minh Final tổng thể tốt hơn trong workload này; không cô lập được phần trăm đóng góp riêng của A1.

## 5. Kịch bản thuyết trình 5–7 phút

### Phút 0–1: Giới thiệu loại sản phẩm

“ByteMe là backend REST API, không có giao diện đặt món. Em dùng Swagger UI để gửi HTTP request và xem response. Code được chia controller, service, repository; dữ liệu lưu ở MySQL.” Mở Swagger UI và chỉ URL, tag Auth/Food.

### Phút 1–2: Đăng nhập và xác thực role

Gọi `POST /api/auth/token` với tài khoản seed admin; nhận JWT; bấm Authorize. Nói token chứng minh user đã xác thực và role ADMIN cho phép gọi API quản trị món.

### Phút 2–4: Demo cache và invalidation

Gọi GET category/detail; tạo món thử hoặc dùng món demo chuẩn bị trước; GET để nạp cache; PUT đổi giá; GET lại để thấy giá mới; DELETE món demo; GET category/detail để thấy món ẩn. Sau mỗi bước chỉ rõ status code và giá trị thay đổi.

Sau Swagger, mở `FoodService.java`: chỉ vào `cache.get` → miss thì repository → `cache.put`; tiếp đến chỉ `evictMenuCachesAfterCommit` và callback `afterCommit`. Mở `FoodCacheIntegrationTest.java` để cho thấy test kiểm tra số lần repository và cache bị xóa sau cập nhật.

### Phút 4–5: Giải thích A1

Mở `AuthBulkhead.java`, chỉ `Semaphore`, `maxWaiting`, `maxWaitMs`, `finally release`. Giải thích AuthController bọc `login.login(...)` trong `bulkhead.execute`, và `AuthErrors` đổi overload thành 503. Không cố tạo tải cao bằng cách click tay tuần tự.

### Phút 5–7: Bằng chứng và giới hạn

Mở `report-final-phase2-cache.md` và `report-final-phase2-a1.md`; chỉ bảng benchmark, giải thích một con số P95/CPU/throughput, rồi nêu giới hạn: benchmark cache cũ có provenance hạn chế/source SHA cũ; A1 Base–Final đo nhiều thay đổi tích hợp; 503 có chủ đích được tính vào HTTP failure metric.

## 6. Danh sách kiểm tra trước khi lên trình bày

- [ ] Docker/MySQL/backend khởi động; Swagger UI truy cập được.
- [ ] Seed có tài khoản admin và category 1; chưa nạp seed trùng vào DB đang có dữ liệu.
- [ ] Đăng nhập admin được và đã Authorize trong Swagger.
- [ ] Tên món demo chưa tồn tại; đã biết cách lưu id từ response.
- [ ] Chuẩn bị sẵn các tab source: `FoodService`, `FoodCacheConfiguration`, `AuthBulkhead`, `AuthErrors`.
- [ ] Chuẩn bị sẵn các test: `FoodCacheIntegrationTest`, `FoodCacheDisabledTest`, `AuthBulkheadTest`, `AuthWebAndServiceTest`.
- [ ] Chuẩn bị sẵn báo cáo cache và A1 để không tìm file trong lúc trình bày.
- [ ] Kết thúc demo bằng DELETE món thử; ghi lại nếu DB demo được giữ nguyên cho nhóm.
- [ ] Không tuyên bố Swagger trực tiếp cho thấy cache hit, hoặc A1 đóng góp toàn bộ chênh lệch benchmark.

---

# Kế hoạch kiểm thử và benchmark: công nghệ, quy trình, số liệu

## 1. Hai câu hỏi khác nhau: “đúng không?” và “nhanh đến đâu?”

Không nên dùng một loại kiểm thử để trả lời mọi câu hỏi:

| Câu hỏi | Công cụ phù hợp trong dự án | Bằng chứng nhận được |
| --- | --- | --- |
| Cache key, hit/miss, invalidation có đúng không? | JUnit + Spring Test + Mockito trong `FoodCacheIntegrationTest` | Số lần repository được gọi; entry nào còn/bị xóa; dữ liệu lần đọc sau cập nhật. |
| Tắt cache có thực sự bỏ qua cache không? | `FoodCacheDisabledTest` | Hai lần gọi cùng query dẫn đến hai lần gọi repository. |
| AuthBulkhead giới hạn concurrency, chờ và timeout đúng không? | JUnit + `CountDownLatch` + thread/executor trong `AuthBulkheadTest` | Tác vụ thứ ba bị từ chối khi chỗ chạy/chờ đầy; timeout; permit được trả sau lỗi. |
| API trả 503 đúng khi bulkhead từ chối không? | Spring Web test/MockMvc trong `AuthWebAndServiceTest` | HTTP status/header/body thực tế ở ranh giới web. |
| Hệ thống phản hồi ra sao khi có tải lớn? | k6 chạy workload HTTP trên Kaggle CPU | Latency distribution, throughput, lỗi/checks và dropped iterations. |
| CPU/RAM của các tiến trình hoặc máy thay đổi thế nào? | `pidstat`, `mpstat`, `vmstat` trên môi trường benchmark Linux | Mẫu CPU/RSS của Java, MySQL, k6 và tải CPU/bộ nhớ của host. |

**Unit/integration test** thường tạo kịch bản nhỏ, có kiểm soát và trả lời câu hỏi logic. **Load benchmark** gửi nhiều request trong một khoảng thời gian và đo hệ thống dưới tải. Benchmark không thay thế test correctness; test correctness cũng không dự đoán chính xác hiệu năng production.

## 2. Công nghệ benchmark dùng trong repository

### k6 là gì?

k6 là công cụ load testing. Kịch bản viết bằng JavaScript, nhưng không chạy trong trình duyệt: k6 tạo HTTP request trực tiếp tới backend, thu thời gian response, status, checks và các metric đã khai báo.

Trong repo có các script:

- `team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js`: workload đọc thực đơn hỗn hợp 40% toàn menu, 30% danh mục, 30% chi tiết; có custom Trend cho từng nhóm endpoint.
- `kaggle/benchmark/foods_read.js` + `run-read.sh`: workload đo riêng một endpoint, dùng 50 VU, pacing và thời gian đo theo biến môi trường; script shell lưu dữ liệu và metadata.
- `kaggle/benchmark/phase1_mixed.js` + `run-mixed-a2.sh`: workload hỗn hợp A2 gọi foods, search, cart và login, tăng tải tới 500 VU.

### JUnit, Spring Test, Mockito và Testcontainers

- **JUnit 5** chạy các test Java và báo pass/fail.
- **Spring Test** dựng một phần Spring context để kiểm tra wiring/controller/service.
- **Mockito** tạo mock cho repository hoặc dependency, cho phép xác nhận “đã gọi mấy lần” mà không cần DB thật.
- **Testcontainers** chạy dependency thật như MySQL trong container để integration test transaction/SQL. Nó cần Docker hoạt động.
- **CountDownLatch** là chốt đồng bộ trong test đa luồng: test chủ động giữ hoặc thả một luồng để tạo tình huống cùng lúc, thay vì phụ thuộc vào may rủi thời điểm chạy.

### Công cụ CPU/RAM

- `pidstat`: lấy mẫu tài nguyên theo tiến trình; hồ sơ benchmark ghi riêng `java-pidstat.txt`, `mysql-pidstat.txt`, `k6-pidstat.txt`.
- `mpstat`: lấy mẫu sử dụng CPU các lõi trên host.
- `vmstat`: lấy mẫu tổng quan tiến trình, bộ nhớ, swap, I/O và CPU.
- `environment.txt`: lưu cấu hình/hệ điều hành/phiên bản công cụ, CPU/RAM, hash file và một số metadata DB để người khác đánh giá hai lượt có so sánh được không.

Kaggle notebook là môi trường Linux cloud dùng cho benchmark đã ghi; PowerShell trên máy cá nhân phù hợp cho demo Swagger/test nhưng không tự tái tạo được kết quả Kaggle nếu phần cứng/dữ liệu/workload khác.

## 3. Kế hoạch kiểm thử cache theo thứ tự

### Bước 1 — Kiểm tra cache theo key

Trong `FoodCacheIntegrationTest`, gọi cùng danh sách/category hai lần, rồi xác nhận repository chỉ chạy một lần. Gọi category khác hoặc detail khác để xác nhận chúng không dùng nhầm key. Đây là kiểm tra logic cache hit và phân vùng key.

### Bước 2 — Kiểm tra invalidation

Nạp cache trước; thực hiện tạo/sửa/ẩn món hoặc cập nhật tồn kho; kiểm tra entry liên quan bị xóa; đọc lại và xác nhận query lấy dữ liệu mới. Trong test service đơn giản repository được mock để kiểm soát snapshot cũ/mới.

Điểm quan trọng là test cần đặt transaction/callback đúng để kiểm tra việc xóa sau commit. `afterCommit` là callback của Spring transaction synchronization: nó chỉ chạy sau khi DB commit thành công, không chạy như một lần ghi cache trước commit.

### Bước 3 — Kiểm tra cache off

`FoodCacheDisabledTest` đặt `app.cache.enabled=false`, gọi cùng API hai lần, xác nhận repository được gọi hai lần. Đây là phép kiểm tra chế độ benchmark “không cache”.

### Bước 4 — Kiểm tra DB/checkout thật

`OrderIntegrationTest` có test với MySQL/Testcontainers cho checkout và cache cũ. Mục tiêu là chứng minh cache chỉ phục vụ API menu; dữ liệu giá/trạng thái/tồn kho quyết định checkout được đọc từ DB và thay đổi tồn kho sẽ làm mới cache menu liên quan.

### Bước 5 — Chạy test và giữ lại bằng chứng

Ví dụ chạy trên Windows PowerShell:

```powershell
.\mvnw.cmd -Dtest=FoodCacheIntegrationTest,FoodCacheDisabledTest test
.\mvnw.cmd -Dtest=OrderIntegrationTest test
```

Lưu ý `OrderIntegrationTest` dùng Testcontainers/MySQL và có thể cần Docker. Kết quả cần giữ là dòng số test/pass/fail, phiên bản/source SHA nếu ghi được, log Surefire và lỗi nếu có. Không chỉ ghi “đã test” mà không lưu log/phiên bản.

## 4. Kế hoạch benchmark cache: đo bật/tắt

### Mục tiêu

Trả lời: với cùng API, dataset và tải, cache bật có giảm latency và giảm công việc phải gửi tới MySQL không? Phép đo này không chứng minh invalidation correctness; việc đó do integration test kiểm tra.

### Biến phải giữ giống nhau

- Cùng version/source backend, JVM, MySQL, schema, seed/dataset.
- Cùng BASE_URL, danh sách food/category id và số lượng ACTIVE.
- Cùng RATE, thời gian warm-up, thời gian đo, timeout và workload mix.
- Cùng máy/kích cỡ CPU/RAM, DB chạy cùng cách, k6 cùng version.
- Chỉ đổi cấu hình cache phía backend: `APP_CACHE_ENABLED=true` hoặc `false`.
- Chạy tuần tự, không chạy benchmark khác song song.

Nếu cache bật/tắt mà đổi thêm commit, dataset hoặc tải, chênh lệch không còn chỉ phản ánh cache.

### Quy trình mỗi lượt

1. Khởi động backend với cache bật **hoặc** tắt. Biến `MODE` của script chỉ gắn nhãn kết quả; nó không tự thay đổi cấu hình server. Phải cấu hình `APP_CACHE_ENABLED` cho tiến trình backend trước khi chạy k6.
2. Gọi health endpoint để chắc backend `UP`.
3. Preflight các API và ID để phát hiện dữ liệu sai trước khi tính kết quả.
4. Chạy warm-up, không đưa mẫu warm-up vào phần measure.
5. Ở chế độ cache bật, setup gọi các key được dùng để nạp cache; ở chế độ tắt, các request tương ứng chỉ làm nóng JVM/DB path.
6. Chạy workload đo trong thời lượng cố định và lưu output k6.
7. Lặp ba lần mỗi trạng thái. Báo từng lượt và median của ba lượt, không chỉ chọn lượt đẹp nhất.
8. Xác nhận checks, HTTP errors và dropped iterations trước khi so latency.

### Chạy script cache-toggle trong repo

Script dùng `BASE_URL`, `MODE`, `RATE`, `DURATION`, `WARMUP_RATE`, `WARMUP_DURATION`, `PRE_ALLOCATED_VUS`, `MAX_VUS`. Ví dụ cú pháp k6:

```powershell
k6 run -e BASE_URL=http://127.0.0.1:8080 -e MODE=warm -e RATE=30 -e DURATION=5m team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js
```

Để đo cache off, trước tiên khởi động lại backend với `APP_CACHE_ENABLED=false`, rồi chạy cùng lệnh/giá trị nhưng gắn `MODE=uncached`. Không chạy hai lượt đồng thời trên cùng backend. Tên `MODE` phân biệt/tag dữ liệu; chính cấu hình của backend mới quyết định cache thực sự bật hay tắt.

Script có executor `constant-arrival-rate`: k6 cố bắt đầu số iteration theo lịch `RATE` mỗi `timeUnit` (mặc định mỗi giây), và cấp VU để giữ tốc độ đó. Đây khác với “50 VU rồi mỗi VU sleep 0,1 giây”. Nếu k6 không đủ VU để theo kịp, có thể xuất hiện `dropped_iterations`; khi đó đã không tạo đủ tải mục tiêu và không nên so sánh như lượt hợp lệ.

Trong hồ sơ `benchmark-results.zip`, workload được báo cáo là RATE=30, ba lượt mỗi trạng thái, 40/30/30. Raw ZIP thiếu source SHA, MySQL/runtime/CPU/RAM đầy đủ. Vì vậy khi mô tả đây là kết quả lịch sử cần nêu provenance hạn chế; không gọi nó là phép đo tái lập hoàn toàn trên source cuối.

## 5. Kế hoạch benchmark cache lạnh/ấm và endpoint riêng

Benchmark Kaggle 50 VU là bộ khác với benchmark RATE=30.

- **Cache lạnh:** restart backend để cache RAM trống, sau đó để idle theo quy ước rồi mới bắt đầu đo; request đầu miss và có thể cần đọc DB/nạp cache.
- **Cache ấm:** restart backend, nạp cùng các key trước đo; phần đo chính đi vào cache hit nhiều hơn.
- MySQL vẫn chạy liên tục theo hồ sơ để không vô tình xóa buffer pool của DB khi chỉ muốn làm lạnh cache ứng dụng.
- Đo riêng `GET /api/foods?categoryId=1` và `GET /api/foods/1`; mỗi endpoint chạy ba lượt.
- `run-read.sh` mặc định đặt `VUS=50`, `THINK_TIME=0.1`, warm-up `2m`, measure `5m`, cooldown `120s`. `foods_read.js` thực hiện một GET, check status 200 và sleep think time.
- Script ghi `k6.csv`, `summary.json`, `k6.log`, server log, pidstat/mpstat/vmstat và environment metadata.

Pacing 0,1 giây nghĩa mỗi VU nghỉ khoảng 100 ms giữa iteration; tổng request/s phụ thuộc latency, số VU, thời gian xử lý và scheduling. Với 50 VU không có nghĩa chắc chắn đúng 500 request/s. Trong báo cáo, đo được khoảng 470–484 RPS tùy endpoint/mốc.

## 6. Kế hoạch benchmark A1/tải hỗn hợp

`phase1_mixed.js` là replay workload hỗn hợp có bốn API mỗi iteration: foods, search, cart (Bearer token lấy ở setup) và login bằng BCrypt. Kịch bản dùng `stages`:

| Giai đoạn | Thời gian | Target VU | Ý nghĩa |
| --- | ---: | ---: | --- |
| 1 | 30 giây | 50 | Tải bắt đầu thấp, cho ứng dụng chuyển dần vào tải. |
| 2 | 1 phút | 200 | Tăng concurrency để quan sát mức tải trung bình/cao. |
| 3 | 1 phút | 500 | Tạo đỉnh tải để bộc lộ tranh chấp CPU/thread. |
| 4 | 30 giây | 0 | Giảm tải và kết thúc lượt. |

Mỗi VU lặp lần lượt foods → search → cart → auth, rồi sleep think time mặc định 0,1 giây. Đây là kịch bản **tải hỗn hợp**; login liên tục gây tải BCrypt trong khi API đọc được đo cùng lúc.

`setup()` kiểm tra health và đăng nhập một lần lấy JWT để dùng gọi cart. Trong mỗi iteration, script:

1. Đo riêng duration foods/search/cart/login bằng custom Trend.
2. Check HTTP status cho mỗi endpoint.
3. Với login, chấp nhận 200 hoặc 503; nếu 503 thì tăng counter `auth_throttled_503` và không tính đó là lỗi ngoài dự kiến. Status khác được tính lỗi.
4. Cuối lượt k6 tổng hợp metric và report.

Để so Base/Final công bằng, script/dataset/VM/JVM/MySQL/workload phải giống nhau, DB reset về cùng seed trước mỗi lượt, chạy ba lượt mỗi bản tuần tự. Kế hoạch A2 ghi Base commit `510f641...`, Final commit được manifest/báo cáo ghi riêng; mỗi mốc ba lượt trên cùng phiên Kaggle. Benchmark A1 này đo Final tích hợp, không chỉ A1 riêng.

Trong phép đo A1, quota login theo IP/email được nâng cao như nhau cho Base và Final để rate limiter không chặn request trước khi chúng tới phần BCrypt/AuthBulkhead. Nếu không giữ điều kiện này, kết quả có thể chủ yếu phản ánh rate limiter thay vì giới hạn bulkhead. Khi đọc báo cáo, lưu ý đây là cấu hình benchmark, không phải đề nghị tắt bảo vệ rate limit trong vận hành thật.

## 7. Định nghĩa thông số và metric trong báo cáo

### Latency và percentile: p50, p95, p99

**Latency/response time** là thời gian k6 đo từ lúc gửi request đến khi nhận response theo metric được script ghi, đơn vị millisecond (ms). Các request được sắp từ nhanh nhất tới chậm nhất:

- **p50 (median):** 50% request nhanh hơn hoặc bằng mức này; mô tả request “điển hình”.
- **p95:** 95% request nhanh hơn hoặc bằng mức này; 5% chậm hơn. Hữu ích để thấy phần lớn người dùng nhưng vẫn nhìn được đuôi chậm.
- **p99:** 99% request nhanh hơn hoặc bằng mức này; 1% chậm hơn. Nhạy với tail latency và các đợt nghẽn ngắn.

P95 không phải “95% nhanh hơn 95 ms”; ví dụ p95=7,53 ms nghĩa 95% mẫu không vượt khoảng 7,53 ms, 5% có thể lâu hơn.

### RPS / throughput

**RPS** (requests per second) là số request trung bình hoàn thành mỗi giây trong cửa sổ đo. RPS cao hơn thường tốt khi so cùng workload/máy, nhưng phải xem cùng latency và lỗi. Tăng RPS bằng cách gửi tải mạnh hơn nhưng latency/error cũng tăng không tự động là cải thiện.

Trong `run-read.sh`, 50 VU, think time 0,1 giây là mô hình VU cố định; RPS là kết quả đo. Trong `menu-cache-k6.js`, `constant-arrival-rate` cố định iteration arrival rate. Đây là hai load model khác nhau; không gộp RPS của chúng thành cùng benchmark.

### VU, concurrency và think time

- **VU (virtual user)** là một luồng người dùng ảo trong k6 lặp kịch bản request.
- **Concurrency** là số việc đang đồng thời thực thi/đợi; không đồng nghĩa RPS.
- **Think time** là thời gian giả lập người dùng nghỉ giữa hành động; tăng think time thường giảm lượng request phát ra.
- 500 VU không có nghĩa 500 request/giây. Một VU có thể mất vài trăm ms cho vòng lặp, sleep và chờ server.

### Warm-up, settle, đo chính và cache cold/warm

- **Warm-up** cho JVM/JIT, connection pool, DB và hệ thống bắt đầu xử lý trước khi lấy mẫu chính. Lượt warm-up không nên trộn vào metric đo chính.
- **Settle** là khoảng đệm chờ hoạt động ổn định trước phase đo; script cache-toggle có `WARMUP_SETTLE_DURATION`.
- **Measure window** là cửa sổ đo được dùng tính bảng kết quả.
- **Cold/warm cache** nói về trạng thái cache ứng dụng lúc bắt đầu đo, không phải MySQL cold/warm. Cache cold cần xóa bằng restart backend trong bộ đo lịch sử; cache warm được nạp các key trước đo.

### Check, HTTP error, `http_req_failed`

- **Check** là điều kiện đúng/sai do script đặt, ví dụ response status phải là 200. Báo checks pass/fail để biết response có đáp ứng mục tiêu kịch bản không.
- **HTTP error/status** là response 4xx/5xx hoặc lỗi transport theo định nghĩa metric/script.
- **`http_req_failed`** là metric Rate của k6, không phải trực tiếp là số lượng request lỗi; cần đọc đúng summary/export và đối chiếu status/CSV. Ở A1, 503 được workload chấp nhận có chủ đích nhưng k6 vẫn có thể tính 503 vào `http_req_failed`; vì vậy báo cáo tách `auth_throttled_503`, lỗi ngoài dự kiến và checks.
- **Lỗi ngoài dự kiến** là phản hồi ngoài các status mà kịch bản chủ động chấp nhận. Final có thể có 503 chủ đích mà unexpected errors vẫn bằng 0.

### Dropped iterations

`dropped_iterations` là iteration k6 không thể bắt đầu đúng theo lịch tải, thường vì không đủ VU khả dụng để giữ arrival rate. Nó cho biết load generator không tạo đủ tải dự định. Nếu >0, phải ghi nhận và điều tra; không thể coi như đã đo đủ rate mục tiêu.

### CPU phần trăm và RSS/RAM

- **Process CPU %** trong pidstat thường biểu diễn số lõi CPU tương đương: 100% xấp xỉ một lõi bận toàn thời gian. Trên máy 4 vCPU, 300% xấp xỉ ba lõi; không phải “máy dùng 300% RAM”.
- **Host CPU %** từ mpstat là mức CPU của máy; giúp biết máy tổng thể có bão hòa hay không.
- **RSS** là resident set size: lượng RAM vật lý tiến trình đang cư trú gần thời điểm lấy mẫu; đây không nhất thiết bằng heap Java `-Xmx`.
- CPU trung bình là trung bình trong cửa sổ đo; nó có thể che spike ngắn, nên xem log mẫu/biểu đồ khi cần.

### Median của ba lượt

Mỗi lượt có p95 riêng. Báo cáo lấy **median của ba p95 theo lượt**, không gộp mọi raw request của ba lượt thành một percentile duy nhất. Median giảm ảnh hưởng của một lượt bất thường; vẫn phải giữ cả ba lượt để không che biến động.

### Tỷ lệ giảm phần trăm

Ví dụ p95 danh mục cache bật/tắt:

```text
giảm % = (p95_tắt - p95_bật) / p95_tắt × 100
       = (10.532 - 4.089) / 10.532 × 100
       ≈ 61,2%
```

Nói “P95 thấp hơn 61,2% trong phép đo này”; không nói “mọi request nhanh hơn 61,2%” vì phân bố request không đồng nhất.

## 8. Đọc các số đo cụ thể của phần người 3

### Cách đọc mục 8: ba phép đo, ba loại tải khác nhau

Các bảng bên dưới không phải ba lượt của cùng một benchmark. Chúng dùng workload khác nhau nên trả lời các câu hỏi khác nhau:

| Phép đo | Mô hình tải | API chính | Câu hỏi mà phép đo trả lời |
|---|---|---|---|
| Cache bật/tắt `RATE=30` | k6 cố bắt đầu 30 iteration mỗi giây; mỗi iteration gọi một GET | Toàn menu, danh mục, chi tiết | Cùng tải đọc menu, cache bật có giảm latency không? |
| Kaggle `50 VU` đọc riêng | 50 VU lặp một endpoint; mỗi VU nghỉ khoảng 0,1 giây giữa vòng | Một lượt chỉ đo foods category hoặc food detail | Một API đọc cụ thể hoạt động thế nào ở tải lặp lại, cache lạnh/ấm? |
| A1 hỗn hợp tới `500 VU` | k6 tăng dần số VU; mỗi vòng gọi bốn API tuần tự | Foods, search, cart, login | Khi tải toàn hệ thống tăng mạnh, bản Base và Final phản ứng ra sao? |

Không so trực tiếp P95 giữa các bảng này như thể chúng được đo cùng tải. RATE=30 đặt tốc độ iteration; VU là số luồng người dùng ảo. Dataset, endpoint, thời lượng và trạng thái cache cũng khác nhau.

#### `VU`, `RATE`, `iteration` và `request` khác nhau thế nào?

- **VU (virtual user)** là một luồng giả lập người dùng chạy kịch bản. Nó gửi request, chờ response, làm bước kế tiếp rồi lặp lại.
- **Iteration** là một lần chạy hết kịch bản của một VU. Một iteration có thể chứa một request hoặc nhiều request.
- **Request** là một lần gọi HTTP đến một endpoint.
- **RPS/throughput** là số request thực tế hoàn tất trong một giây. Đây thường là kết quả quan sát, trừ khi workload dùng arrival-rate executor để đặt mục tiêu.

Vì vậy `500 VU` không có nghĩa 500 request/giây. Một VU có thể phát nhiều request trong một giây nếu server trả lời nhanh; nếu server chậm, VU phải chờ và phát ít request hơn. Ngược lại `RATE=30` có nghĩa k6 cố giữ tốc độ **30 iteration bắt đầu mỗi giây**, không phải 30 VU.

### Chi tiết benchmark cache bật/tắt `RATE=30`

Script `team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js` dùng `constant-arrival-rate`, `rate=30`, `timeUnit='1s'`. Mỗi iteration trong script gọi đúng một GET, vì thế mục tiêu gần bằng 30 request/giây. Trong 5 phút đo chính, mục tiêu là khoảng `30 × 300 = 9.000` request. Có thêm warm-up 25 iteration/giây trong 1 phút và 30 giây settle; các số kết quả chính phải đọc ở phase `measure`, không trộn warm-up vào.

Một iteration chọn một API theo tỷ lệ cố định:

- 40% `GET /api/foods` — toàn menu, cache key `all`.
- 30% `GET /api/foods?categoryId=N` — một category trong danh sách cấu hình.
- 30% `GET /api/foods/{id}` — một food ID ACTIVE trong danh sách cấu hình.

Ở mức mục tiêu trung bình, 30 request/giây tương ứng khoảng 12 request/giây toàn menu, 9 request/giây danh mục, 9 request/giây chi tiết. Tỷ lệ này là tỷ lệ cả giai đoạn; không nhất thiết từng giây có đúng chính xác số request đó. Các Trend riêng `menu_all_duration`, `menu_category_duration`, `food_detail_duration` giúp báo P95 cho từng nhóm API. Không có search, cart hoặc login trong workload chính này.

`PRE_ALLOCATED_VUS=100` là số VU k6 chuẩn bị trước; `MAX_VUS=500` là trần có thể tăng tới để duy trì tốc độ. Hai số này không đổi mục tiêu RATE=30. Nếu k6 không đủ VU để phát request đúng lịch, `dropped_iterations` tăng; báo cáo lịch sử ghi nhận 0 dropped iteration. `MODE=warm` cũng chỉ là nhãn/workflow của script: backend vẫn phải thật sự khởi động bằng `APP_CACHE_ENABLED=true`; lượt cache-off phải dùng `APP_CACHE_ENABLED=false`.

P95 của bảng RATE=30 là percentile riêng từng nhóm API trong phase đo. Ví dụ P95 toàn menu cache tắt `42.960 ms` và bật `12.169 ms` nghĩa là ở từng cấu hình, 95% request thuộc nhóm toàn menu có latency không vượt ngưỡng tương ứng; 5% còn lại chậm hơn. Không có nghĩa mọi request đều mất đúng số mili giây đó. Ba lượt mỗi trạng thái được tóm tắt bằng median của ba P95 riêng.

### Chi tiết benchmark Kaggle `50 VU` cho cache

Đây là workload khác với RATE=30. Script `kaggle/benchmark/run-read.sh` chọn `ENDPOINT=foods` hoặc `ENDPOINT=food_detail`, rồi chạy **một endpoint cho mỗi lượt** bằng `--vus 50 --duration 5m`. `foods_read.js` gửi một GET cho mỗi iteration rồi `sleep(0.1)`, tức mỗi VU chờ khoảng 100 ms sau response trước khi lặp. Tổng RPS không được cố định bởi script; nó phụ thuộc latency server, 50 VU, thời gian nghỉ và scheduling. Vì thế báo cáo có thể thấy khoảng 470–484 RPS dù chỉ có 50 VU.

`foods` trong script là `GET /api/foods?categoryId=...`; `food_detail` là `GET /api/foods/{id}`. Mỗi endpoint chạy ba lượt. Warm-up có thể gửi request để làm cache ấm hoặc để idle nhằm giữ cache ứng dụng lạnh; database vẫn giữ nguyên theo quy trình. P95 danh mục và detail trong bảng là số đo của từng endpoint riêng, không phải P95 gộp mọi API.

Báo cáo lịch sử ghi dataset 6.000 món, MySQL 8.4.13, máy Kaggle 4 vCPU/31 GiB RAM. Mốc `db-cache` dùng source SHA cũ; tài liệu đã ghi cơ chế cache-fill/invalidation đổi sau đó. Do vậy số liệu giúp hiểu workload và xu hướng, nhưng không nên trình bày như benchmark của đúng source hiện tại.

### Chi tiết benchmark A1 hỗn hợp tới `500 VU`

Script `kaggle/benchmark/phase1_mixed.js` đặt các stage:

| Khoảng | Target cuối stage | Thay đổi tải |
|---|---:|---|
| 30 giây | 50 VU | từ 0 lên 50 |
| 1 phút | 200 VU | từ 50 lên 200 |
| 1 phút | 500 VU | từ 200 lên 500 |
| 30 giây | 0 VU | hạ tải về 0 |

Tổng lượt khoảng 3 phút. Stage tăng/giảm dần tới target. `500 VU` là đỉnh cuối giai đoạn tăng, **không phải 500 VU được giữ ổn định trong cả một phút**.

Mỗi VU lần lượt gọi bốn API trong mỗi iteration:

1. `GET /api/foods` — đọc danh sách món.
2. `GET /api/foods/search?q=Phở` — tìm món.
3. `GET /api/cart` — đọc giỏ hàng bằng Bearer token.
4. `POST /api/auth/token` — đăng nhập, có chi phí BCrypt.
5. Nghỉ `THINK_TIME=0.1` giây rồi lặp lại.

Các request trong một vòng là tuần tự đối với từng VU; nhiều VU khác nhau mới chạy đồng thời. Vì một vòng có bốn request, tổng request/s có thể lớn hơn số VU nếu server trả lời nhanh và VU kịp lặp nhiều vòng. Báo cáo ghi Base khoảng 101,6 RPS và Final khoảng 740,23 RPS; đây là throughput thực tế của tất cả request trong workload, không phải RPS foods riêng.

Trong bảng A1:

- `foods_duration`, `search_duration`, `cart_duration`, `login_duration` là latency riêng của từng API.
- P95 tổng là percentile tính trên các HTTP request trong workload; nó không phải trung bình hay tổng của bốn P95 riêng.
- `auth_throttled_503` đếm số lần login bị AuthBulkhead từ chối có chủ đích.
- `unexpected_http_errors` tách lỗi ngoài dự kiến khỏi 503 chủ đích.
- CPU Java/MySQL và CPU host được lấy mẫu trong thời gian chạy, không gắn với riêng một API.

Final có P95 riêng cho foods/search/cart khoảng 254–293 ms, còn login P95 khoảng 2.640 ms; P95 tổng khoảng 363 ms. Final cũng có median khoảng 32.027 response `503 AUTH_OVERLOADED` mỗi lượt. k6 mặc định tính HTTP 503 vào `http_req_failed`, dù benchmark đánh dấu 503 đó là hành vi chấp nhận được và ghi `unexpected_http_errors=0`. Vì vậy phải đọc cả metric lỗi tổng lẫn metric lỗi ngoài dự kiến.

### Cách hiểu các cột số liệu

- **P50/median:** một nửa request nhanh hơn hoặc bằng mức này, một nửa chậm hơn hoặc bằng.
- **P95:** 95% request nhanh hơn hoặc bằng ngưỡng này; 5% chậm hơn. Đây là cách xem phần đuôi chậm phổ biến, không phải thời gian của mọi request.
- **P99:** 99% request nhanh hơn hoặc bằng; 1% chậm hơn. P99 nhạy với những request rất chậm.
- **RPS:** request thực tế mỗi giây. Xem tên bảng để biết nó là tổng workload hay API riêng.
- **CPU Java/MySQL:** phần trăm CPU trung bình/đỉnh của tiến trình tương ứng. Trên máy 4 vCPU, Java `369,83%` nghĩa xấp xỉ 3,7 lõi CPU được dùng trung bình theo cách báo cáo Linux, không phải 369% toàn bộ máy.
- **HTTP error / check:** response ngoài status mong đợi hoặc assertion của k6 thất bại. Với A1, 503 chủ đích cần được tách riêng.
- **Dropped iteration:** k6 không khởi chạy được iteration đúng lịch trong arrival-rate workload; nếu khác 0 thì tải mục tiêu không được tạo đủ.
- **Cache cold/warm:** trạng thái cache ứng dụng khi bắt đầu đo; không có nghĩa database cũng cold/warm.
### Cache: bộ bật/tắt RATE=30

| Metric | Toàn menu | Danh mục | Chi tiết |
| --- | ---: | ---: | ---: |
| Cache tắt median p95 | 42.960 ms | 10.532 ms | 3.494 ms |
| Cache bật median p95 | 12.169 ms | 4.089 ms | 2.504 ms |
| Giảm p95 được báo cáo | 71,7% | 61,2% | 28,3% |

Ý nghĩa: dưới workload và artifact đó, đuôi latency ở percentile 95 thấp hơn khi backend cache bật. Sáu lượt có checks đạt, không ghi nhận HTTP lỗi/dropped iteration theo báo cáo. Phép đo không ghi đủ provenance nên mức độ tái lập độc lập bị giới hạn.

### Cache: bộ Kaggle 50 VU, dataset 6.000 món

| Endpoint | Base P95 | DB P95 | DB+cache ấm P95 | DB+cache ấm RPS | MySQL CPU Base → DB+cache ấm |
| --- | ---: | ---: | ---: | ---: | ---: |
| Danh mục | 150,68 ms | 125,10 ms | 7,53 ms | 475,83 | 184,5% → 1,3% |
| Chi tiết món | 6,30 ms | 6,33 ms | 4,35 ms | 484,08 | 35,9% → 1,3% |

`DB` là mốc đã có thay đổi query/index; `DB+cache` thêm cache. Vì vậy so Base với DB+cache là so toàn mốc, còn so DB với DB+cache gần hơn với tác động thêm cache nhưng vẫn cần lưu ý khác biệt commit/session. Đây là số lịch sử dùng SHA cache `02635a5...`, đã được tài liệu cảnh báo không phải source cache cuối hiện tại.

### A1: workload hỗn hợp Base/Final

| Metric | Base | Final | Cách giải thích |
| --- | ---: | ---: | --- |
| Java CPU trung bình | 369,83% | 286,43% | Base dùng gần 3,70 lõi; Final gần 2,86 lõi trên máy 4 vCPU. |
| P95 tổng | 8.190,25 ms | 362,53 ms | Tổng hợp tất cả request trong workload hỗn hợp; không riêng API menu. |
| P95 foods | 3.394,34 ms | 293,25 ms | API danh sách món trong tải đồng thời login/search/cart. |
| P95 search | 2.990,71 ms | 254,34 ms | API tìm kiếm trong tải hỗn hợp. |
| P95 cart | 3.439,66 ms | 278,26 ms | API giỏ hàng có JWT trong tải hỗn hợp. |
| AuthBulkhead 503 | 0 | median 32.027/lượt | Final từ chối có kiểm soát một phần login khi quá tải; không phải login thành công. |

Số đo này chứng minh khả năng phản hồi của bản Final tích hợp trong một tải có auth liên tục. Nó không chứng minh A1 một mình tạo toàn bộ chênh lệch, vì Final có nhiều thay đổi cùng lúc.

## 9. Cách đọc hồ sơ benchmark để trình bày

Khi thầy cô hỏi một con số, trả lời theo thứ tự:

1. **Metric này đo gì?** Ví dụ P95 là percentile 95 của response duration.
2. **Đo ở đâu/cấu hình nào?** Ví dụ Kaggle, 4 vCPU, 50 VU, 6.000 món, MySQL 8.4.13.
3. **So với mốc nào?** Base, DB, DB+cache; hoặc cache bật/tắt.
4. **Kết quả là gì?** Đọc p95/RPS/CPU và các lượt lặp.
5. **Kết quả chứng minh tới đâu?** Chỉ trong workload/môi trường đó; nêu giới hạn commit/session/artifact.

Ví dụ nói về cache danh mục: “Trong bộ Kaggle 50 VU với 6.000 món, P95 Base là 150,68 ms; mốc DB+cache ấm là 7,53 ms, RPS 475,83 và MySQL CPU trung bình 1,3%. Đây là bằng chứng cache giúp workload đọc danh mục lặp nhanh hơn và giảm việc MySQL phải làm trong lượt đo. Tuy vậy mốc cache dùng SHA lịch sử `02635a5`, source cache đã thay đổi, nên em trình bày là kết quả lịch sử bổ sung, không nhận là phép đo source cuối.”

Ví dụ nói về A1: “Trong A/B Base–Final cùng phiên Kaggle với tải hỗn hợp tới 500 VU, P95 foods giảm từ 3.394 ms xuống 293 ms và Final có 0% lỗi ngoài dự kiến ở API đọc; đồng thời có khoảng 32 nghìn 503 auth chủ đích mỗi lượt. Điều này phù hợp mục tiêu bulkhead bảo vệ API khác bằng cách giới hạn BCrypt, nhưng Final còn chứa các cải tiến khác nên số đo không cô lập tác dụng riêng của A1.”

## 10. Giới hạn và phần còn thiếu cần nói thật

- Cache bật/tắt RATE=30 có raw observations nhưng thiếu commit SHA và metadata môi trường đầy đủ.
- Kaggle Base/DB/db-cache có dữ liệu môi trường/summary tốt hơn nhưng mốc db-cache chạy SHA cũ; source cache hiện tại đã đổi.
- Kế hoạch nghiệm thu rút gọn trong `docs/plan-final.md` từng ghi còn thiếu ba lượt Final mới cho từng endpoint danh mục và chi tiết theo workload lịch sử. Báo cáo A2 hỗn hợp không thay thế benchmark read riêng đó.
- Benchmark cache cold/warm 50 VU khác workload cache-toggle RATE=30; không trộn hai bảng hoặc so trực tiếp như cùng cấu hình.
- A1 Base/Final là benchmark tích hợp nhiều cải tiến; không có thí nghiệm chỉ đổi bulkhead bật/tắt trên cùng commit để định lượng A1 riêng.
- Một benchmark tốt cần raw data, source SHA, script hash, máy, JVM/DB version, dataset hash, load parameters, health checks, logs và mọi lượt lặp. Nếu thiếu phần nào, ghi hạn chế thay vì suy đoán.
- Kế hoạch nêu Thành viên 3 xây ma trận rộng các ca tranh chấp. Trong code hiện tại, `OrderIntegrationTest` bao phủ nhiều ca checkout, nhưng nhiều cơ chế checkout thuộc phần Thành viên 2; nên mô tả là kiểm thử/tích hợp phối hợp, không tự nhận toàn bộ logic checkout là phần code của mình.
