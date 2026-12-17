# Phân tích code phần Thành viên 3

Tài liệu này giải thích code được liệt kê trong `team/member-3-cache/phantich.md`, theo luồng từ cấu hình đến request và kiểm thử. Phần cache là nhiệm vụ chính được ghi rõ. Nhóm file `AuthBulkhead` được phân công “Thành viên 2 (hoặc 3)” nên phần dưới giải thích đầy đủ cơ chế đang có trong repo, nhưng không thể kết luận chỉ từ source rằng cá nhân nào viết từng dòng.

## 1. Bức tranh tổng thể

Ứng dụng đi theo các lớp quen thuộc:

```text
HTTP request
    -> Controller (nhận request, validate, tạo HTTP response)
    -> Service (quy tắc nghiệp vụ, transaction, cache)
    -> Repository (truy vấn/cập nhật database)
    -> MySQL
```

Có hai cơ chế khác nhau trong phạm vi tài liệu:

- **Food cache:** giữ bản sao dữ liệu món ăn trong RAM để các request đọc menu lặp lại nhanh hơn.
- **AuthBulkhead:** giới hạn số tác vụ đăng nhập/đăng ký có thể chạy đồng thời, vì kiểm tra mật khẩu BCrypt tốn CPU.

Cache không quyết định giao dịch mua hàng; bulkhead cũng không phải cache hay rate limiter. Các phần tiếp theo lần lượt đi qua file và đường chạy thực tế.

## 2. Cache thực đơn

### 2.1 `FoodCacheConfiguration.java`: lắp bộ nhớ đệm

File: `src/main/java/org/example/platform/config/FoodCacheConfiguration.java`

`@Configuration` cho Spring biết đây là lớp khai báo cấu hình. `@EnableCaching` bật hạ tầng cache Spring. Bean `foodCacheManager()` được tạo khi `app.cache.enabled=true` hoặc không khai báo property:

```java
manager.setCacheNames(List.of(FOOD_LIST_CACHE, FOOD_DETAIL_CACHE));
manager.setCaffeine(Caffeine.newBuilder()
        .maximumSize(1_000)
        .expireAfterWrite(Duration.ofMinutes(5))
        .recordStats());
```

Hai tên cache là `active-foods` và `active-food-details`. `maximumSize(1_000)` áp dụng cho mỗi cache riêng, tức tối đa khoảng 1.000 entry danh sách và 1.000 entry chi tiết; nó không phải giới hạn bộ nhớ chính xác theo byte. `expireAfterWrite(5 phút)` tính tuổi từ lần ghi gần nhất, không kéo dài TTL chỉ vì có người đọc. `recordStats()` bật bộ đếm nội bộ hit/miss/eviction nhưng tự nó không tạo dashboard hoặc log.

Khi `app.cache.enabled=false`, bean thứ hai trả `NoOpCacheManager`. Đây là một manager cùng giao diện Spring nhưng không lưu giá trị. Nhờ đó service không cần viết hai phiên bản logic bật/tắt cache.

Cấu hình này không dùng `@Cacheable` để tự bọc phương thức. `FoodService` gọi API `CacheManager`/`Cache` trực tiếp, vì vậy code service chủ động thứ tự lấy khóa, kiểm tra cache, query repository và invalidation.

### 2.2 `FoodService.java`: cache miss, cache hit và key

File: `src/main/java/org/example/service/FoodService.java`

Service nhận `FoodRepository`, `CategoryRepository`, `ConcurrencyControl` và `CacheManager` qua constructor. Đây là dependency injection của Spring; trong test, repository có thể được thay bằng mock.

#### Đọc danh sách: `getActiveFoods(categoryId)`

1. Tạo key: nếu `categoryId == null` thì key là chuỗi `all`, còn lại key là ID danh mục. Vì vậy danh sách toàn bộ và danh sách từng danh mục không ghi đè nhau.
2. Lấy cache `active-foods`, lấy read lock và gọi `cache.get(key, List.class)`.
3. Nếu có giá trị, trả luôn: đó là **cache hit**, không gọi repository.
4. Nếu miss, nhả read lock, lấy write lock rồi kiểm tra cache lần nữa.
5. Nếu vẫn miss, gọi `findAllActiveDtos()` hoặc `findActiveDtosByCategoryId(categoryId)`.
6. Với danh sách category rỗng, `requireCategory` xác nhận category có tồn tại không; nhờ đó category không tồn tại được phân biệt với category hợp lệ nhưng chưa có món.
7. Ghi kết quả vào cache và trả về.

Lần kiểm tra thứ hai sau khi lấy write lock rất quan trọng: một request khác có thể đã nạp xong dữ liệu trong lúc request hiện tại chờ khóa.

#### Đọc chi tiết: `getFoodById(id)`

Cùng mẫu trên nhưng dùng cache `active-food-details` và key là `id`. Khi miss, gọi `findActiveDtoById(id)`. Repository chỉ trả món ACTIVE; nếu không có kết quả thì service ném lỗi not-found. Kết quả “không tồn tại” không được cache, nên gọi lại vẫn có thể query DB.

#### Tìm kiếm và dữ liệu checkout

`searchFoods` kiểm tra từ khóa rỗng/độ dài, escape `%`, `_` và ký tự escape `!`, rồi gọi truy vấn tìm kiếm trực tiếp. Tìm kiếm không vào cache vì không gian key theo từ khóa và danh mục lớn hơn, khó invalidation.

Các phương thức `getAvailableFood`, `lockAvailableFoodForCart`, `findByIds`, `reserveStock` và `releaseStock` đọc/cập nhật dữ liệu qua repository. Cache menu có thể chứa tồn kho cũ trong một khoảng ngắn; checkout cần dựa vào database/transaction để kiểm tra quyết định bán hàng.

#### Khóa `menuCacheLock`

`ReentrantReadWriteLock` có hai chế độ:

- Read lock cho phép nhiều request cùng kiểm tra cache hit.
- Write lock loại trừ request khác khi nạp cache sau miss và khi invalidation.

Đổi lại, write lock bao quanh cả truy vấn repository khi miss. Do chỉ có một khóa cho cả hai cache, cache miss ở key/danh mục khác nhau trong cùng `FoodService` cũng có thể phải xếp hàng. Khóa chỉ hoạt động trong một JVM; nó không phối hợp các backend instance khác nhau.

### 2.3 Ghi món và invalidation sau commit

Các phương thức tạo, sửa, ẩn món và đổi tồn kho gọi `evictMenuCachesAfterCommit`:

- `createFood`: xác nhận category, chuẩn hóa tên, kiểm tra trùng rồi lưu món. Xóa cache danh sách; không xóa detail vì món mới chưa có entry cũ.
- `updateFood`: khóa hàng món bằng repository, kiểm tra category/tên, cập nhật trường và xóa danh sách cùng detail của ID đó.
- `deleteFood`: đây là **soft delete**; status được đổi thành `INACTIVE`, row không bị xóa vật lý. Sau đó xóa danh sách và detail tương ứng.
- `reserveStock` / `releaseStock`: sau khi cập nhật tồn kho thành công, xóa cache menu và detail vì số tồn có thể được hiển thị ra ngoài. Nhánh lỗi không đăng ký xóa cache.

`evictMenuCachesAfterCommit` tạo một hành động xóa. Nếu Spring transaction synchronization đang hoạt động, hành động được đăng ký ở `afterCommit`; DB commit thành công mới xóa cache. Nếu transaction rollback thì callback không chạy. Nếu không có synchronization, xóa ngay. Khi xóa, toàn bộ `active-foods` bị clear vì thay đổi một món có thể ảnh hưởng danh sách `all` và category; detail chỉ evict đúng `foodId`.

Lưu ý về nhất quán: sau commit, instance xử lý ghi xóa cache cục bộ. Instance khác không nhận thông báo; cache tại đó có thể cũ tới lúc hết TTL hoặc bị xóa bởi request khác. Vì vậy đây là cache cục bộ có TTL, chưa phải cơ chế invalidation phân tán.

## 3. Bật/tắt cache qua cấu hình triển khai

### 3.1 `application.yml`

File: `src/main/resources/application.yml`

`app.cache.enabled: ${APP_CACHE_ENABLED:true}` nghĩa là đọc biến môi trường `APP_CACHE_ENABLED`; nếu không có thì mặc định `true`. Đây là property mà `@ConditionalOnProperty` trong `FoodCacheConfiguration` kiểm tra.

Cùng file cũng có các property `byteme.auth.bulkhead.*`, giải thích ở phần AuthBulkhead. Cú pháp `${TÊN_BIẾN:giá_trị_mặc_định}` là cách Spring lấy cấu hình ngoài source để mỗi môi trường có thể thay đổi thông số.

### 3.2 `compose.yaml` và `.env.example`

`compose.yaml` chuyển `APP_CACHE_ENABLED` từ môi trường Compose vào container backend, mặc định `true`. `.env.example` minh họa giá trị để người chạy biết biến cần thiết. Hai file này không chứa thuật toán cache; vai trò của chúng là đưa cấu hình tới tiến trình Java.

Nếu muốn thử chế độ không cache, backend phải được khởi động với `APP_CACHE_ENABLED=false`. Chỉ đặt biến `MODE=uncached` cho script benchmark không tự tắt cache ở server.

## 4. Test cache: đọc từng bằng chứng

### 4.1 `FoodCacheIntegrationTest.java`

File: `src/test/java/org/example/FoodCacheIntegrationTest.java`

Test dùng Spring test context và import `FoodService` cùng `FoodCacheConfiguration`, nhưng cung cấp `FoodRepository`/`CategoryRepository` dạng Mockito mock. Do đó đây là kiểm tra tích hợp giữa cấu hình Spring, service và cache manager; các test trong file không chứng minh truy vấn MySQL thật.

`listIsCachedPerCategoryAndAllAndAdminMutationsEvictLists` chuẩn bị các câu trả lời khác nhau theo từng lần gọi repository. Test gọi cùng key hai lần và verify repository chỉ bị gọi một lần. Sau `createFood`, kiểm tra key `all` và category đã bị xóa, detail cũ vẫn còn; lần đọc sau gọi repository lần nữa. Sau `deleteFood`, kiểm tra danh sách bị xóa.

`detailCacheIsEvictedOnlyForMutatedFoodAndUsesPhaseTwoStockUpdate` nạp detail của hai món, sửa một món rồi xác nhận chỉ detail món đó bị xóa. Test đọc lại để kiểm tra dữ liệu mới, cập nhật tồn kho để xác nhận detail được nạp lại, rồi ẩn món và xác nhận không còn đọc được.

Mock cho phép kiểm soát chính xác dữ liệu trước/sau và số lần gọi repository. Đổi lại, mock không chứng minh SQL, transaction commit thật, locking của MySQL hay hiệu năng.

### 4.2 `FoodCacheDisabledTest.java`

Test đặt `app.cache.enabled=false`, gọi hai lần cùng danh sách category và xác nhận repository được gọi hai lần. Đây là bằng chứng cache manager không lưu giữa các lần gọi ở chế độ tắt.

### 4.3 Các ca cache liên quan trong `OrderIntegrationTest.java`

`phantich.md` chỉ ra file này có các ca tích hợp transaction/checkout, trong đó một số test đặc biệt xác nhận checkout không tin giá, trạng thái hoặc tồn kho cũ ở menu cache. Đây là kiểm thử phạm vi rộng của nhóm: nhiều logic checkout được giao cho Thành viên 2, nên không nên quy toàn bộ file hay thuật toán checkout thành code riêng của Thành viên 3.

Test này bổ sung góc nhìn database thật/Testcontainers so với mock test cache: cache có thể phục vụ giao diện nhưng thao tác đặt hàng vẫn phải kiểm tra dữ liệu bền vững và đồng bộ tồn kho.

## 5. A1 AuthBulkhead (phân công có thể là Thành viên 3)

### 5.1 Vấn đề mà bulkhead xử lý

Đăng nhập phải so khớp mật khẩu với BCrypt, một phép tính cố ý tốn CPU. Khi lượng request tăng cao, nếu mọi request cùng chạy BCrypt, thread và CPU dành cho các API khác có thể cạn. `AuthBulkhead` giới hạn riêng vùng xác thực. `LoginRateLimiter` lại giới hạn tần suất theo email/IP; hai cơ chế khác nhau và có thể cùng tồn tại.

### 5.2 `AuthBulkhead.java`: semaphore, hàng chờ và timeout

File: `src/main/java/org/example/platform/security/AuthBulkhead.java`

Constructor nhận `enabled`, `maxConcurrent`, `maxWaiting`, `maxWaitMs`, `retryAfterSeconds`; giá trị không hợp lệ sẽ bị từ chối ngay bằng `IllegalArgumentException`. `Semaphore(maxConcurrent, true)` tạo đúng số permit chạy đồng thời và bật fairness để ưu tiên thread chờ lâu hơn.

`execute(Supplier<T> action)` là cổng bảo vệ:

1. Nếu tắt, chạy `action.get()` trực tiếp.
2. Thử lấy permit không chờ. Thành công nghĩa là request có chỗ chạy ngay.
3. Nếu chưa có permit, vào synchronized block trên bộ đếm `waiting`. Nếu đã đủ `maxWaiting`, ném `OverloadedException`; nếu chưa, tăng bộ đếm rồi thử lấy permit tối đa `maxWaitMs`.
4. Khi hết chờ, giảm `waiting` trong `finally` bên trong, bất kể lấy được permit hay bị timeout.
5. Chạy tác vụ khi có permit; khối `finally` ngoài luôn trả permit sau khi tác vụ hoàn thành hoặc ném lỗi.

Hai lớp `finally` giải quyết hai tài nguyên khác nhau: lượt trong hàng chờ và permit đang chiếm. Nếu thread bị interrupt khi chờ, code khôi phục cờ interrupt (`Thread.currentThread().interrupt()`) rồi đổi tình huống thành overload. `OverloadedException` mang số giây đề nghị thử lại; nó không tự tạo HTTP response.

Giới hạn này không tạo thread pool riêng. Request chờ vẫn chiếm một request thread của server trong tối đa `maxWaitMs`. `maxWaiting` chặn số lượng thread chờ để tránh hàng đợi vô hạn.

### 5.3 `AdapterConfiguration.java`: đưa bulkhead vào Spring

File: `src/main/java/org/example/platform/config/AdapterConfiguration.java`

Bean `authBulkhead` đọc các property qua `@Value`. Mặc định theo code là tối đa 3 tác vụ xác thực chạy cùng lúc, tối đa 80 request chờ, chờ nhiều nhất 2.500 ms và gửi `Retry-After: 1` nếu quá tải. `BYTEME_AUTH_BULKHEAD_ENABLED` cho phép bật/tắt.

Spring tạo một `AuthBulkhead` dùng chung trong ứng dụng và inject nó vào controller. Việc dùng chung là cần thiết: nếu mỗi request tự tạo semaphore thì giới hạn sẽ vô nghĩa.

### 5.4 `AuthController.java`: đặt cổng trước xử lý xác thực

File: `src/main/java/org/example/controller/AuthController.java`

Endpoint đăng ký và đăng nhập kiểm tra/chuẩn hóa dữ liệu trước khi gọi bulkhead. Với login, email và password được validate, rồi `limiter.email(email)` áp quota; chỉ sau đó mới gọi:

```java
bulkhead.execute(() -> login.login(new LoginCommand(email, request.password())))
```

Lambda trì hoãn việc gọi `LoginService` cho tới khi bulkhead cấp permit. Tương tự, đăng ký gọi `register.register(command)` bên trong bulkhead. Như vậy validation nhẹ và rate limit không chiếm chỗ trong vùng chạy BCrypt; phần nghiệp vụ xác thực nặng mới được giới hạn.

Khi thành công, endpoint trả token/account với `Cache-Control: no-store`, để response nhạy cảm không bị cache bởi client/proxy.

### 5.5 `AuthErrors.java`: đổi lỗi nội bộ thành HTTP

File: `src/main/java/org/example/controller/AuthErrors.java`

`@RestControllerAdvice(assignableTypes = AuthController.class)` chỉ xử lý exception của `AuthController`. Handler cho `AuthBulkhead.OverloadedException` trả:

- HTTP 503 Service Unavailable.
- JSON error code `AUTH_OVERLOADED`.
- Header `Retry-After` lấy từ exception.
- Header `Cache-Control: no-store`.

503 có nghĩa dịch vụ tạm thời không thể xử lý yêu cầu; `Retry-After` gợi ý client chờ trước khi thử lại. Các handler khác tách lỗi credentials (401), account inactive (403), quota (429) và xung đột tài khoản (409), tránh gộp mọi lỗi thành overload.

### 5.6 Test A1

`AuthBulkheadTest.java` là unit test trực tiếp cơ chế đồng thời. `CountDownLatch` giữ tác vụ đầu tiên bên trong cổng để test tạo trạng thái có kiểm soát, thay vì hy vọng các thread tình cờ chạy đúng lúc. Test kiểm tra: một permit đang bận, một request được chờ, request thứ ba bị từ chối khi hàng chờ đầy; một request timeout khi hết thời gian; permit được trả cả khi tác vụ ném exception; chế độ disabled chạy thẳng.

`AuthWebAndServiceTest.java` dùng MockMvc để kiểm tra đường HTTP: khi bulkhead ném overload, cả login và register phải trả 503, `Retry-After`, `no-store` và mã lỗi đúng. Test còn kiểm tra input sai bị chặn trước khi bulkhead được gọi. MockMvc xác nhận ánh xạ HTTP/controller advice, không phải benchmark khả năng chịu tải.

## 6. Cấu hình và kiểm chứng sau tích hợp

Theo `phantich.md`, phần phối hợp của Thành viên 3 còn gồm đồng bộ cấu hình môi trường, chạy full Maven test và lưu Surefire log. Các bằng chứng được liệt kê là `docs/benchmark/phase2-step3-surefire-b4ca7bb.txt` và báo cáo tích hợp. Đây là hồ sơ một lần chạy đã lưu; chỉ nên nói “log ghi nhận” kết quả đó, không diễn đạt như test vừa được chạy ở thời điểm hiện tại.

Các biến quan trọng:

| Biến | Tác dụng | Mặc định trong cấu hình |
|---|---|---:|
| `APP_CACHE_ENABLED` | Bật/tắt Caffeine | `true` |
| `BYTEME_AUTH_BULKHEAD_ENABLED` | Bật/tắt giới hạn auth | `true` |
| `BYTEME_AUTH_BULKHEAD_MAX_CONCURRENT` | Số tác vụ auth chạy đồng thời | `3` |
| `BYTEME_AUTH_BULKHEAD_MAX_WAITING` | Số request tối đa được xếp chờ | `80` |
| `BYTEME_AUTH_BULKHEAD_MAX_WAIT_MS` | Thời gian chờ permit tối đa | `2500` |
| `BYTEME_AUTH_BULKHEAD_RETRY_AFTER_SECONDS` | Giá trị Retry-After khi quá tải | `1` |

## 7. Những điều nên nhớ khi trình bày

- Cache là bản sao RAM, có TTL và invalidation; database vẫn là nguồn dữ liệu chính thức.
- Cache key có chủ đích: `all`, category ID và food ID thuộc các không gian cache tương ứng.
- Ghi dữ liệu xóa cache sau commit để không xóa theo một transaction chưa thành công.
- Khóa cache và Caffeine chỉ cục bộ trong một JVM; không đồng bộ nhiều instance.
- Unit/integration test với mock chứng minh tương tác service/cache; Testcontainers chứng minh thêm hành vi database ở các ca checkout đã nêu. Benchmark mới nói về độ trễ dưới workload cụ thể, không thay thế test đúng đắn.
- AuthBulkhead giới hạn đồng thời và số người chờ, còn rate limiter giới hạn tần suất. Khi bulkhead đầy, ứng dụng trả 503 có Retry-After.
- Source thể hiện cơ chế và file hiện diện, nhưng không chứng minh quyền tác giả cá nhân. Riêng A1, tài liệu phân công ghi Thành viên 2 hoặc 3.

## 8. Giải thích sâu các khái niệm nền

Phần này đi chậm hơn vào những khái niệm xuất hiện trong source. Có thể xem nó như từ điển đi kèm với các luồng ở trên.

### 8.1 Class, object, bean và dependency injection

`FoodService` là **class** (bản thiết kế). Khi ứng dụng chạy, Spring tạo một **object** từ class đó. Object do Spring quản lý được gọi là **bean**.

Service cần repository và cache manager để làm việc. Thay vì tự viết `new FoodRepository(...)` bên trong service, constructor khai báo các thứ cần có:

```java
public FoodService(FoodRepository foodRepository,
                   CategoryRepository categoryRepository,
                   ConcurrencyControl concurrency,
                   CacheManager cacheManager) { ... }
```

Spring tìm bean phù hợp rồi truyền vào constructor. Cách truyền này gọi là **dependency injection**. Lợi ích thực tế:

- Service tập trung vào quy tắc món ăn, không phải tự khởi tạo kết nối DB hay cache.
- Test có thể đưa repository giả (mock) vào để điều khiển kết quả.
- Cấu hình có thể đổi `CacheManager` giữa Caffeine và NoOp mà không cần đổi quy tắc đọc món.

`@Bean` trên một phương thức cấu hình có nghĩa “lấy giá trị phương thức trả về và đăng ký nó vào Spring container”. `@ConditionalOnProperty` làm cho bean chỉ tồn tại khi property có giá trị tương ứng. Khi bật cache, chỉ bean Caffeine thỏa điều kiện; khi tắt, bean NoOp thỏa điều kiện.

### 8.2 Annotation và proxy transaction

Annotation là metadata gắn trên class/phương thức để framework đọc. `@Transactional` yêu cầu Spring chạy lời gọi qua transaction manager. `readOnly = true` đánh dấu luồng đọc; nó không biến một hàm Java thành hàm chỉ đọc tuyệt đối, nhưng báo cho transaction manager/ORM mục đích của transaction.

Thông thường Spring thực hiện transaction qua **proxy**: controller gọi bean service, proxy mở transaction, gọi phương thức thật, sau đó commit nếu thành công hoặc rollback nếu exception làm transaction thất bại. Vì vậy `TransactionSynchronizationManager` có thể biết có transaction/synchronization hiện hành hay không.

Trong `evictMenuCachesAfterCommit`, code đăng ký callback thay vì clear cache ngay. Trình tự thành công:

```text
bắt đầu transaction
-> sửa entity / chạy UPDATE
-> đăng ký callback afterCommit
-> database commit
-> callback xóa cache
-> trả response
```

Nếu transaction rollback:

```text
bắt đầu transaction
-> sửa entity / chạy UPDATE
-> đăng ký callback
-> database rollback
-> không chạy afterCommit
```

Nếu xóa cache trước commit rồi DB rollback, không gây dữ liệu sai nhưng làm mất cache hữu ích. Nguy hiểm hơn là cập nhật cache với dữ liệu chưa commit. `afterCommit` giữ cho cache chỉ phản ánh thay đổi đã được xác nhận.

### 8.3 Cache, key, value, hit, miss và TTL

Cache là một cấu trúc tra cứu cặp **key → value**. Có thể hình dung như tủ hồ sơ:

| Ví dụ gọi hàm | Cache | Key | Value |
|---|---|---|---|
| `getActiveFoods(null)` | `active-foods` | `all` | danh sách tất cả món ACTIVE |
| `getActiveFoods(7L)` | `active-foods` | `7` | danh sách món ACTIVE category 7 |
| `getFoodById(42L)` | `active-food-details` | `42` | DTO món số 42 |

Cache name và key là hai tầng phân biệt. Có thể tồn tại key `7` trong cả hai cache mà không đụng nhau, vì cache name đã chia thành hai vùng riêng.

- **Hit:** key đã có value hợp lệ. Service dùng value trong RAM.
- **Miss:** không tìm thấy key, key đã hết hạn hoặc bị evict. Service phải lấy dữ liệu từ repository rồi mới có thể ghi cache.
- **TTL (time to live):** tuổi thọ tối đa được cấu hình cho entry. Ở đây entry được ghi lúc `t=0`, tới khoảng `t=5 phút` có thể hết hạn dù có nhiều lần đọc.
- **Eviction:** loại bỏ entry trước hoặc khi hết hạn. `maximumSize` có thể khiến Caffeine loại entry khi cache đạt giới hạn; invalidation chủ động cũng là eviction.

Cache thường giúp khi cùng dữ liệu được đọc lặp lại nhiều hơn dữ liệu bị thay đổi. Nếu mọi request có key riêng hoặc dữ liệu thay đổi liên tục, hit rate thấp và cache có thể không giúp nhiều.

DTO (`FoodDto`) là đối tượng mang dữ liệu để service/controller trao đổi, thay vì đưa entity quản lý bởi ORM ra API. Cache đang giữ DTO/danh sách DTO, không giữ kết nối hay truy vấn đang chạy.

### 8.4 Vì sao đọc hai lần cache khi có khóa?

Ví dụ hai request A và B cùng hỏi category 7, cache đang rỗng:

```text
A: đọc cache -> miss -> lấy write lock -> đọc DB -> ghi key 7 -> nhả lock
B: đọc cache -> miss -> chờ write lock --------------------> lấy lock
```

Nếu B không kiểm tra cache lần nữa sau khi lấy lock, B sẽ đọc DB lần nữa dù A vừa nạp xong. Do đó kiểm tra thứ hai biến B thành hit:

```text
B: lấy write lock -> đọc cache lần 2 -> thấy key 7 -> trả kết quả
```

Đây là mẫu **double-check after lock**. Nó giảm truy vấn trùng cho cùng cache key. Vì lock là một `menuCacheLock` chung, nó cũng chặn một miss ở detail trong lúc miss ở list đang truy vấn; đây là đánh đổi để cách phối hợp đơn giản.

**Read lock** phù hợp cho đường hit vì chỉ đọc cache, nhiều luồng có thể cùng giữ. **Write lock** độc quyền, dùng khi cache có khả năng được ghi hoặc xóa. `finally` nhả lock bảo đảm lock không bị giữ mãi nếu repository ném lỗi.

### 8.5 Cục bộ và phân tán

Caffeine lưu trong heap của tiến trình Java. Nếu chạy hai backend:

```text
Backend A: cache riêng A
Backend B: cache riêng B
```

Request PUT đi qua A có thể xóa cache A. B không tự biết chuyện đó và có thể trả dữ liệu cũ đến TTL. `ReentrantReadWriteLock` cũng chỉ bảo vệ thread trong A hoặc trong B, không phải khóa liên máy.

Muốn mọi instance thấy invalidation gần như ngay lập tức thường cần cache dùng chung (ví dụ Redis) hoặc phát sự kiện invalidation qua message/event. Source hiện tại không làm các việc đó, nên không nên mô tả nó như cache phân tán.

### 8.6 Database transaction, row lock và tồn kho

Database là nơi lưu trạng thái bền vững. Transaction gom nhiều câu lệnh thành một đơn vị: hoặc commit cả đơn vị, hoặc rollback phần chưa thành công. `@Transactional` trên phương thức service thường bao quanh cả chuỗi gọi repository.

Tên `findByIdForUpdate`/`readForStockUpdate` gợi ý truy vấn khóa hàng (row lock) trong DB; mục đích là phối hợp những transaction cùng sửa một món. Các lệnh `decreaseStock`/`increaseStock` thường thực hiện cập nhật có điều kiện để không giảm dưới mức cho phép. Cần xem định nghĩa query trong repository để biết chính xác SQL và điều kiện; `FoodService` ở đây chủ yếu điều phối kết quả và chuyển điều kiện thất bại thành lỗi nghiệp vụ.

Ví dụ còn 1 phần ăn, hai checkout cùng lúc:

```text
A đọc/cập nhật tồn kho có điều kiện: thành công, còn 0
B thử cập nhật: không thỏa điều kiện, không thể bán thêm
```

Menu cache có thể cả A và B cùng hiển thị snapshot “còn 1”; đó chỉ là thông tin hiển thị. Checkout kiểm tra DB mới là nơi phân xử. Đây là lý do không dùng cache làm khóa tồn kho.

### 8.7 Mock, integration test và Testcontainers

- **Unit test:** kiểm tra một đơn vị nhỏ, thường thay phụ thuộc bằng mock.
- **Mock:** đối tượng giả do test điều khiển; có thể đặt trước “lần 1 trả món cũ, lần 2 trả món mới” và đếm số lần gọi.
- **Spring context test:** khởi tạo một phần container Spring thật để xác nhận bean/configuration/wiring hoạt động.
- **Testcontainers:** khởi động dependency thật (ở đây MySQL trong container) để kiểm tra SQL/transaction gần môi trường thực.

`FoodCacheIntegrationTest` có Spring context và cache manager thật nhưng repository mock. Vì vậy tên IntegrationTest không có nghĩa mọi dependency đều là MySQL thật. Các test checkout trong `OrderIntegrationTest` mới là nơi cần xem để xác nhận các kịch bản DB thật đã được cấu hình.

Test chỉ chứng minh những assertion được viết. Ví dụ verify repository gọi một lần chứng minh một key được cache trong kịch bản đó; nó không chứng minh cache hit rate trong production.

## 9. Giải thích sâu AuthBulkhead

### 9.1 Thread, tác vụ và semaphore

HTTP server nhận request và thường xử lý nó trên một **thread**. Thread là luồng thực thi; nhiều thread giúp nhiều request tiến triển đồng thời. BCrypt tiêu thụ CPU, nên quá nhiều tác vụ BCrypt cùng chạy có thể tranh CPU.

`Supplier<T>` là một giao diện Java biểu diễn “một việc sẽ chạy và trả về kết quả kiểu T”. `() -> login.login(command)` là lambda tạo `Supplier` mà chưa chạy ngay. `bulkhead.execute(...)` quyết định lúc nào gọi `get()`.

`Semaphore` giống số vé giới hạn:

- `maxConcurrent=3` tạo ba permit.
- Muốn vào vùng xác thực phải lấy một permit.
- Chạy xong hoặc lỗi thì trả permit.
- Permit thứ tư không có ngay thì request được phép chờ theo giới hạn.

Khác với `synchronized`, semaphore cho phép nhiều người vào cùng lúc (tối đa số permit), không chỉ một người.

### 9.2 Bốn con số không cùng ý nghĩa

Với mặc định hiện tại:

- `maxConcurrent=3`: tối đa ba lambda xác thực chạy đồng thời.
- `maxWaiting=80`: tối đa 80 request bổ sung được đăng ký chờ permit.
- `maxWaitMs=2500`: mỗi request chờ tối đa 2,5 giây.
- `retryAfterSeconds=1`: giá trị gợi ý client chờ 1 giây khi bị từ chối.

Nếu 3 tác vụ đang chạy và 80 request đã chờ, request tiếp theo bị từ chối ngay. Nếu còn chỗ trong hàng chờ nhưng không ai trả permit trước 2,5 giây, request chờ timeout và cũng bị từ chối. Vì thread chờ vẫn là thread của HTTP server, con số 80 cần cân nhắc với kích thước thread pool tổng thể.

### 9.3 AtomicInteger và synchronized

`waiting` là `AtomicInteger`, một số nguyên hỗ trợ thao tác thread-safe. Nhưng kiểm tra “đã đạt max chưa?” rồi tăng số đếm là một chuỗi gồm nhiều bước. Chỉ dùng `get()` rồi `incrementAndGet()` riêng rẽ có thể để hai thread đồng thời cùng thấy còn một chỗ và cả hai cùng tăng, vượt giới hạn.

Vì thế code bọc kiểm tra và tăng trong `synchronized (waiting)`. Chỉ một thread tại một thời điểm chạy đoạn quyết định nhận vào hàng chờ. `AtomicInteger` vẫn hữu ích cho đọc/giảm bộ đếm an toàn ở các đoạn khác. Khi chờ xong, `finally` giảm số người chờ để chỗ được tái sử dụng.

### 9.4 Interrupt và finally

Thread có thể bị interrupt khi đang chờ. `tryAcquire(timeout)` ném `InterruptedException`; code gọi `interrupt()` lại để giữ dấu hiệu ngắt cho tầng trên, sau đó ném overload. `finally` bên ngoài vẫn chạy. Nếu đã có permit thì permit được trả, tránh “rò vé” khiến bulkhead tưởng chỗ vẫn bận vĩnh viễn.

Tương tự, nếu `action.get()` ném exception do sai mật khẩu, lỗi DB hoặc lỗi bất kỳ, `finally` vẫn trả permit. Permit đại diện cho quyền sử dụng đồng thời, không phụ thuộc tác vụ thành công hay thất bại.

### 9.5 Bulkhead so với rate limiter và circuit breaker

- **Bulkhead:** giới hạn số tác vụ đang chạy và số người đang chờ.
- **Rate limiter:** giới hạn số request trong một khoảng thời gian, thường theo IP/tài khoản. Dự án có `LoginRateLimiter` cho quota login.
- **Circuit breaker:** tạm dừng gọi một dependency sau nhiều lỗi để tránh tiếp tục gây tải; AuthBulkhead không theo dõi tỷ lệ lỗi và không mở/đóng circuit.

Một người có thể gửi ít request nhưng mỗi request chạy lâu: bulkhead hữu ích. Một người gửi request ngắn nhưng hàng nghìn lần: rate limiter hữu ích. Hai cơ chế giải quyết hai chiều tải khác nhau.

## 10. Một lượt request hoàn chỉnh

### GET menu khi cache đã có dữ liệu

```text
Client -> FoodController -> FoodService.getActiveFoods(7)
       -> CacheManager lấy active-foods
       -> cache.get(7) tìm thấy DTO list
       -> trả list -> JSON response
```

Repository/DB không bị gọi trong lượt hit đó.

### GET menu khi cache miss

```text
Client -> Controller -> Service
       -> cache miss -> write lock -> kiểm tra lần nữa
       -> FoodRepository -> MySQL
       -> ghi DTO vào cache -> nhả lock -> response
```

### Admin cập nhật món

```text
PUT -> Controller kiểm tra quyền/request -> FoodService.updateFood
    -> transaction mở -> đọc/khóa món -> sửa entity
    -> đăng ký invalidation afterCommit -> commit DB
    -> xóa active-foods và detail của món -> trả response
```

### Login khi bulkhead đầy

```text
POST login -> validate -> LoginRateLimiter
            -> AuthBulkhead thử permit
            -> không có permit và hàng chờ đầy/timeout
            -> OverloadedException
            -> AuthErrors ánh xạ thành HTTP 503 + Retry-After
```

Nếu có permit, lambda mới gọi `LoginService`; khi xong dù thành công hay lỗi, permit được trả.

## 11. Cách đọc source khi tự học

Một thứ tự thực tế để lần theo code:

1. Mở `FoodCacheConfiguration.java`, ghi lại cache name, property và thông số.
2. Mở `FoodService.getActiveFoods`, lần theo key → get → repository → put.
3. Mở `evictMenuCachesAfterCommit`, lần theo callback transaction và hai thao tác clear/evict.
4. Mở `FoodCacheIntegrationTest`, đối chiếu mỗi bước với `verify`, `assertNull`, `assertNotNull`.
5. Với auth, bắt đầu ở `AuthController`, theo lambda vào `AuthBulkhead.execute`, sau đó theo `OverloadedException` sang `AuthErrors`.
6. Đọc `AuthBulkheadTest` để xem test dựng tải cạnh tranh bằng latch như thế nào.

Khi gặp một dòng chưa rõ, hãy hỏi ba điều: dữ liệu đi vào là gì, dòng này thay đổi trạng thái nào, và test nào quan sát được thay đổi đó. Cách này giúp nối source với hành vi thay vì học thuộc tên class.

## 12. Bản hướng dẫn cho người mới đọc Java

Nếu bạn mới code Java, đừng cố hiểu mọi dòng cùng lúc. Hãy coi code như một quy trình: **request vào cửa nào → dữ liệu được xử lý ở đâu → kết quả đi ra thế nào**. Mục này giải thích cú pháp tối thiểu rồi đọc lại các đoạn quan trọng bằng lời thường.

### 12.1 Một số ký hiệu Java thường gặp trong các file

| Cú pháp | Đọc nôm na | Ví dụ ở dự án |
|---|---|---|
| `class FoodService` | Khai báo một loại đối tượng tên FoodService | Lớp xử lý nghiệp vụ món ăn |
| `private final FoodRepository repo;` | Khai báo biến chỉ dùng bên trong lớp; sau khi gán ban đầu thì không đổi sang object khác | Service giữ repository để hỏi DB |
| `public` / `private` | `public`: nơi khác có thể gọi; `private`: chỉ dùng trong lớp này | Controller gọi phương thức `public` của service |
| `Long` | Kiểu số nguyên dạng object; có thể nhận `null` | `categoryId == null` biểu thị không lọc danh mục |
| `List<FoodDto>` | Danh sách các đối tượng FoodDto | Kết quả nhiều món |
| `Map<Long, FoodDto>` | Bảng tra cứu: key Long trỏ tới một FoodDto | Kết quả tra nhiều món theo ID |
| `if (...) { ... }` | Nếu điều kiện đúng thì chạy khối lệnh | Nếu key không có thì query repository |
| `return x;` | Kết thúc hàm và gửi giá trị x về nơi gọi | Trả danh sách cho controller |
| `void` | Hàm không trả dữ liệu | `deleteFood` chỉ thực hiện xóa mềm |
| `new Something(...)` | Tạo object mới từ class | Tạo `AuthBulkhead` trong cấu hình |
| `@Something` | Annotation: nhãn để Spring/JUnit hiểu cần xử lý gì | `@Transactional`, `@GetMapping` |
| `this.x = x;` | Lưu giá trị tham số bên phải vào biến của object bên trái | Constructor lưu repository vào service |
| `null` | Chưa có/không cung cấp giá trị | Không có category filter |
| `==` | So sánh primitive hoặc kiểm tra cùng tham chiếu; với null thường dùng `x == null` | Kiểm tra category chưa chọn |
| `equals` | So sánh nội dung object | `ACTIVE.equals(status)` so sánh chữ trạng thái |

Java dùng `{` và `}` để bao vùng lệnh. Dấu `;` thường kết thúc một lệnh. Dấu `.` gọi một hàm hoặc truy cập một thành phần: `foodRepository.findAllActiveDtos()` nghĩa là gọi hàm `findAllActiveDtos` trên object `foodRepository`.

### 12.2 Đọc endpoint GET danh sách từ Controller

Đoạn rút gọn trong `FoodController.java`:

```java
@GetMapping
public ResponseEntity<List<FoodDto>> getFoods(
        @RequestParam(required = false) Long categoryId) {
    return ResponseEntity.ok(foodService.getActiveFoods(categoryId));
}
```

Đọc từng phần:

1. `@GetMapping`: phương thức này nhận HTTP GET tại đường dẫn gốc `/api/foods` (đường dẫn gốc được đặt bằng `@RequestMapping` trên class).
2. `@RequestParam`: đọc query string trên URL. Ví dụ `/api/foods?categoryId=7` thì `categoryId` nhận số 7.
3. `required = false`: tham số được phép vắng mặt. `/api/foods` không truyền category nên giá trị Java là `null`.
4. `ResponseEntity<List<FoodDto>>`: hàm sẽ tạo HTTP response có body là danh sách FoodDto. `List<FoodDto>` là danh sách món.
5. `foodService.getActiveFoods(categoryId)`: controller chuyển việc xử lý cho service.
6. `ResponseEntity.ok(...)`: đóng gói kết quả với HTTP status 200.

Controller giống quầy tiếp nhận: nó hiểu HTTP và chuyển việc vào service. Nó không tự query cache hay SQL trong đoạn này.

### 12.3 Đọc GET danh sách trong FoodService như pseudo-code

Đoạn source thật có lock và exception; rút gọn ý tưởng thành:

```java
Object key = categoryId == null ? "all" : categoryId;
Cache cache = cacheManager.getCache("active-foods");

FoodDto[]? cached = cache.get(key);
if (cached exists) return cached;

List<FoodDto> foods = repository.query(categoryId);
cache.put(key, foods);
return foods;
```

Dòng `condition ? valueA : valueB` là toán tử ba ngôi: nếu điều kiện đúng chọn `valueA`, nếu sai chọn `valueB`. Vì thế:

- Không có category → key bằng `all`.
- Có category 7 → key bằng 7.

Trong code thật, kiểu trả về lúc đầu được ghi `Object` vì key có thể là chuỗi hoặc Long. Cache value được lấy thành `List.class`; Java generic ở đây không giữ đầy đủ kiểu phần tử khi chạy, nên service biết theo quy ước rằng list đó chứa DTO món.

Hãy hình dung lần gọi đầu `/api/foods?categoryId=7`:

```text
cache active-foods có ngăn số 7 chưa? Chưa.
-> gọi repository hỏi DB.
-> nhận danh sách món category 7.
-> bỏ danh sách vào ngăn số 7.
-> trả danh sách.
```

Lần gọi thứ hai cùng URL:

```text
cache active-foods có ngăn số 7 chưa? Có.
-> trả danh sách đang giữ.
-> không cần gọi repository.
```

Nhưng nếu request là `/api/foods?categoryId=8`, key khác, nên đó là entry khác. Đây là lý do key phải được chọn cẩn thận: key thiếu category có thể khiến trả nhầm món của danh mục khác.

### 12.4 Caffeine config đọc như một bảng cài đặt

```java
Caffeine.newBuilder()
    .maximumSize(1_000)
    .expireAfterWrite(Duration.ofMinutes(5))
    .recordStats()
```

Đây là cú pháp nối nhiều cài đặt; mỗi dòng kết thúc bằng dấu chấm vì gọi tiếp phương thức trên object builder.

- `maximumSize(1_000)`: tối đa khoảng một nghìn cặp key-value trong cache đó.
- `expireAfterWrite(...)`: entry quá năm phút từ lúc ghi sẽ hết hạn.
- `recordStats()`: bật bộ đếm nội bộ.

Số `1_000` dùng dấu gạch dưới để dễ đọc; Java hiểu giống `1000`.

`List.of(...)` tạo danh sách không sửa được chứa hai tên cache. Chỗ đó chỉ khai báo tên vùng nhớ, chưa lưu món ăn nào.

### 12.5 Đọc `cache == null` và NoOpCacheManager

Trong service có đoạn:

```java
Cache cache = cacheManager.getCache("active-foods");
List<FoodDto> cached = cache == null ? null : cache.get(key, List.class);
```

`?:` ở đây cũng là toán tử ba ngôi. Nếu không lấy được cache thì đặt `cached` thành null; nếu có cache mới đọc giá trị. Lý do phải kiểm tra null là cache có thể không được cấu hình hoặc manager không có tên đó.

Ở chế độ `NoOpCacheManager`, cache no-op không lưu dữ liệu; thao tác đọc không đem lại entry cũ và thao tác put không giữ entry cho request tiếp theo. Vì vậy service vẫn chạy đường repository bình thường. Cache không bật/tắt bằng một `if (APP_CACHE_ENABLED)` viết trong từng endpoint; Spring chọn manager khi khởi tạo ứng dụng.

### 12.6 Hiểu `try/finally` trong lock và semaphore

Mẫu:

```java
lock.lock();
try {
    // làm việc
} finally {
    lock.unlock();
}
```

Đọc là: “lấy khóa, làm việc, dù làm xong bình thường hay gặp lỗi thì vẫn nhả khóa”. Nếu bỏ `finally`, một exception có thể làm khóa không được nhả, khiến request khác đứng chờ mãi.

Bulkhead dùng mẫu tương tự:

```java
try {
    return action.get();
} finally {
    if (acquired) permits.release();
}
```

`return` không bỏ qua `finally`: Java vẫn chạy `finally` trước khi thực sự trả kết quả. Vì vậy permit được trả sau khi action xong. Đây là một điểm rất quan trọng khi đọc code đồng thời.

### 12.7 Lambda và `<T>` trong AuthBulkhead

Định nghĩa:

```java
public <T> T execute(Supplier<T> action)
```

- `Supplier<T>` là “một công việc có thể chạy sau và trả kết quả kiểu T”.
- `<T>` cho biết hàm dùng kiểu tổng quát; nếu action trả `TokenResult`, hàm trả `TokenResult`; nếu trả chuỗi, hàm trả chuỗi.
- Lambda `() -> login.login(command)` là cách ngắn để viết một Supplier. `()` nghĩa không nhận tham số; phần sau `->` là việc sẽ làm.

Điểm mấu chốt là controller không gọi `login.login(...)` trước khi xin permit. Nó đưa công việc vào bulkhead; bulkhead có quyền chạy hoặc từ chối nó. Nếu code viết `bulkhead.execute(login.login(command))` thì login đã chạy trước khi gọi bulkhead, sai mục tiêu. Dùng lambda tránh lỗi đó.

### 12.8 Biến trạng thái trong execute

```java
boolean acquired = false;
boolean queued = false;
```

Đây là hai cờ ghi nhớ điều gì đã xảy ra:

- `acquired`: request hiện tại đã lấy được permit chưa? Cuối hàm chỉ trả permit nếu cờ này true.
- `queued`: request hiện tại đang được tính là người chờ chưa? Cần giảm bộ đếm nếu thoát giữa chừng.

Trong đoạn:

```java
acquired = permits.tryAcquire(0, TimeUnit.MILLISECONDS);
```

`tryAcquire` hỏi semaphore “có permit ngay không?”. Số `0` nghĩa là không đợi. `TimeUnit.MILLISECONDS` nói đơn vị thời gian là mili giây.

Nếu không lấy ngay, code kiểm tra chỗ trong hàng đợi rồi thử lại với `maxWaitMs`. Nếu không lấy được trước khi hết giờ, `acquired` vẫn false và code báo quá tải.

### 12.9 Exception không phải HTTP response

`throw overloaded()` tạo và ném một exception Java. Tại thời điểm đó `AuthBulkhead` chưa biết HTTP, JSON hay controller là gì; nó chỉ báo “không nhận được công việc”. Exception đi ngược lên ngăn xếp gọi:

```text
AuthBulkhead ném OverloadedException
-> AuthController không bắt exception này
-> Spring tìm @ExceptionHandler phù hợp trong AuthErrors
-> AuthErrors tạo HTTP 503 + JSON + header
```

Đây là cách tách phần giới hạn tải khỏi phần trình bày HTTP. Nếu bulkhead tự dựng `ResponseEntity`, nó sẽ bị phụ thuộc vào Spring MVC và khó test độc lập.

### 12.10 HTTP status dễ nhầm

- `200 OK`: GET/login thành công.
- `201 Created`: tạo món hoặc đăng ký tạo tài nguyên thành công.
- `204 No Content`: xóa mềm món thành công, response không có body.
- `400 Bad Request`: request gửi sai dữ liệu.
- `401 Unauthorized`: xác thực không thành công/credentials không đúng.
- `403 Forbidden`: đã nhận diện được yêu cầu nhưng tài khoản không được phép hoạt động.
- `409 Conflict`: dữ liệu xung đột, ví dụ tên món trùng hoặc tồn kho vừa thay đổi.
- `429 Too Many Requests`: vượt quota tần suất login.
- `503 Service Unavailable`: auth tạm thời không nhận thêm việc do bulkhead đầy.

`Retry-After` là header dạng chuỗi, ví dụ `1`, gợi ý client thử lại sau một giây. Nó không bắt client phải thử lại và cũng không bảo đảm lần kế tiếp chắc chắn thành công.

### 12.11 Một ví dụ xuyên suốt với dữ liệu cụ thể

Giả sử DB có món “Phở” ID 42, category 7, giá 50.000, tồn kho 3.

1. Người dùng gọi `GET /api/foods?categoryId=7`.
2. Controller chuyển `categoryId=7` vào service.
3. Service dùng key số 7 trong `active-foods`.
4. Nếu miss, repository đọc DB và service lưu danh sách. Nếu hit, service dùng danh sách đã lưu.
5. Người dùng gọi `GET /api/foods/42`; cache chi tiết dùng vùng khác và key 42.
6. Admin đổi giá thành 55.000. `updateFood` cập nhật entity trong transaction và đăng ký xóa key.
7. DB commit xong, callback xóa toàn bộ danh sách và detail key 42 trong instance hiện tại.
8. GET tiếp theo miss và đọc giá 55.000 từ DB.
9. Nếu người dùng checkout, service order vẫn cần đọc/giữ/cập nhật tồn kho ở DB. Một menu cache còn “3” không cấp quyền bán ba phần nếu DB đã thay đổi.

### 12.12 Cách hiểu test bằng ví dụ

Một test có thể gồm ba phần:

```java
when(repository.findAllActiveDtos()).thenReturn(List.of(food)); // chuẩn bị
service.getActiveFoods(null);                                  // gọi lần 1
service.getActiveFoods(null);                                  // gọi lần 2
verify(repository, times(1)).findAllActiveDtos();              // kiểm tra
```

- `when(...).thenReturn(...)`: dạy mock trả kết quả đã định.
- Gọi service hai lần: mô phỏng hai request cùng key.
- `verify(..., times(1))`: xác nhận repository chỉ bị gọi một lần.

Test này chứng minh cache đã tránh lần gọi thứ hai trong test đó. Nó không đo số mili giây nhanh hơn bao nhiêu. Đo độ trễ cần benchmark; benchmark lại không thay thế test logic invalidation.

### 12.13 Những câu hỏi tự kiểm tra

Bạn có thể tự trả lời các câu này sau khi đọc tài liệu:

1. Vì sao request không truyền `categoryId` dùng key `all` chứ không dùng key null?
2. Hai cache có thể cùng có key `42` không? Vì sao không đụng nhau?
3. Nếu `updateFood` xóa cache trước commit rồi DB rollback, chuyện gì không tối ưu?
4. Vì sao checkout không tin số tồn kho đã cache trên menu?
5. Khi `AuthBulkhead` đầy, class nào biết cách đổi lỗi Java thành HTTP 503?
6. Nếu action trong bulkhead ném lỗi, permit có được trả không? Hãy chỉ vào `finally`.
7. Cache bị xóa ở backend A thì backend B có nhận biết ngay không?

Nếu bạn giải thích được câu trả lời bằng cách lần theo file, bạn đã nắm được luồng chính; chưa cần thuộc từng API của Java.
