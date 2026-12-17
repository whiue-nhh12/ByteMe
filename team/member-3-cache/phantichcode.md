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

Mục này giải thích từng khái niệm xuất hiện trong code bằng ba lớp: **khái niệm là gì**, **nó chạy thế nào**, và **nó liên quan đến file nào trong dự án**. Không cần học thuộc thuật ngữ; mục tiêu là hiểu vì sao dòng code đó có mặt và chuyện gì xảy ra khi chương trình chạy.

### 8.1 Class, object, bean và dependency injection

#### Class và object khác nhau thế nào?

**Class** là bản mô tả/công thức. **Object** là một thứ cụ thể được tạo ra từ công thức đó.

Ví dụ: `FoodService` là class; khi ứng dụng chạy, có một object `FoodService` thực sự giữ các phụ thuộc và xử lý request. Tương tự, `FoodCacheConfiguration` là class mô tả cách cấu hình cache, còn `CaffeineCacheManager` là object quản lý cache được tạo ra từ thư viện.

Một class thường chứa:

- **Field**: biến thuộc về object, giữ trạng thái hoặc phụ thuộc. Ví dụ `private final FoodRepository foodRepository;`.
- **Constructor**: hàm chạy khi tạo object, thường nhận các phụ thuộc và lưu chúng vào field.
- **Method**: hành động object có thể làm. Ví dụ `getActiveFoods`.

#### Đọc khai báo field

```java
private final FoodRepository foodRepository;
```

- `private`: code bên ngoài `FoodService` không được truy cập trực tiếp field này.
- `final`: sau khi constructor gán repository, field không thể trỏ sang repository object khác. Nó không làm cho dữ liệu trong repository “bất biến”; chỉ khóa việc gán lại biến tham chiếu.
- `FoodRepository`: kiểu của biến, cho biết object này cung cấp các thao tác truy cập dữ liệu món.
- `foodRepository`: tên biến.

#### Constructor và dependency injection

Constructor của `FoodService` có dạng:

```java
public FoodService(FoodRepository foodRepository,
                   CategoryRepository categoryRepository,
                   ConcurrencyControl concurrency,
                   CacheManager cacheManager) {
    this.foodRepository = foodRepository;
    this.categoryRepository = categoryRepository;
    this.concurrency = concurrency;
    this.cacheManager = cacheManager;
}
```

Đọc theo thứ tự:

1. Constructor nói `FoodService` không thể làm việc nếu chưa có bốn dependency này.
2. Spring tìm object tương ứng đã được đăng ký trong ứng dụng.
3. Spring gọi constructor và đưa các object đó vào.
4. `this.foodRepository` là field của object hiện tại; `foodRepository` bên phải là tham số vừa nhận.

Cách để framework đưa dependency vào được gọi là **dependency injection (DI)**. Nếu không dùng DI, service có thể tự tạo phụ thuộc bằng `new`, khiến service phải biết cách cấu hình từng phụ thuộc. DI giúp thay repository thật bằng mock khi test và thay cache manager bằng bản no-op khi tắt cache.

#### Bean là gì?

**Bean** là object do Spring tạo và quản lý. Spring giữ danh sách bean trong một vùng quản lý gọi là Application Context. Ví dụ `FoodService`, `FoodRepository`, `CacheManager` có thể là bean. Khi một bean cần bean khác, Spring nối chúng lại.

- `@Service` trên `FoodService`: báo Spring đây là lớp nghiệp vụ cần tạo thành bean.
- `@Repository` trên lớp truy cập dữ liệu: báo Spring đây là lớp repository.
- `@Configuration`: đánh dấu lớp chứa cấu hình Spring.
- `@Bean` trên method: gọi method và đăng ký object method trả về thành bean.

Trong `FoodCacheConfiguration`, method `foodCacheManager()` trả `CaffeineCacheManager`; Spring giữ manager đó và đưa cho `FoodService` qua constructor.

#### Hai CacheManager và điều kiện chọn

`@ConditionalOnProperty(name = "app.cache.enabled", havingValue = "true", matchIfMissing = true)` có nghĩa:

- Nếu property `app.cache.enabled` là `true`, tạo manager Caffeine.
- Nếu không khai báo property, coi như điều kiện `true` vì `matchIfMissing = true`.

Bean còn lại dùng `havingValue = "false"`, nghĩa là chỉ tạo `NoOpCacheManager` khi người vận hành tắt cache. Vì trong cùng một lần khởi động property chỉ có một giá trị, thông thường chỉ một cấu hình manager được chọn.

`NoOp` viết tắt của “no operation”: API nhận lệnh get/put nhưng không giữ entry qua lần gọi sau. Điều này cho phép service giữ cùng luồng code khi cache tắt.

### 8.2 Annotation, Spring proxy và transaction

#### Annotation là gì?

Annotation là nhãn đặt trước class hoặc method để framework đọc. Bản thân nhãn thường không tự chạy câu lệnh; Spring nhìn nhãn đó để áp dụng hành vi bổ sung.

Ví dụ:

- `@Transactional`: Spring quản lý transaction khi method được gọi qua Spring bean.
- `@GetMapping`: Spring MVC nối method controller với HTTP GET.
- `@RequestParam`: lấy giá trị từ query string.
- `@Test`: JUnit xem method là một test.

#### Transaction làm gì?

Transaction (giao dịch DB) gom một hoặc nhiều thao tác dữ liệu thành một đơn vị. Ta muốn kết quả kiểu “tất cả cùng thành công” hoặc “nếu thất bại thì hoàn tác”.

Ví dụ `updateFood` thay tên, giá, category và status. Nếu cập nhật giữa chừng gặp lỗi, database không nên lưu một nửa thay đổi. Transaction giúp rollback các thay đổi chưa commit.

Các từ thường gặp:

- **Begin**: bắt đầu transaction.
- **Commit**: xác nhận thay đổi và lưu bền vững.
- **Rollback**: hủy các thay đổi trong transaction chưa commit.
- **Read-only**: transaction chủ yếu dùng để đọc; đây là chỉ dẫn/ý định cho framework, không phải cơ chế bảo mật cấm tuyệt đối mọi lệnh ghi.

#### `@Transactional` chạy ở đâu?

Spring thường dùng một **proxy** (object đứng giữa caller và service thật). Khi controller gọi service:

```text
Controller -> proxy của FoodService -> method thật -> database
```

Proxy đọc `@Transactional`, mở transaction trước khi vào method, rồi commit khi method kết thúc bình thường hoặc rollback theo quy tắc transaction khi có exception. Mặc định, exception unchecked như `RuntimeException` thường làm rollback; exception checked có thể cần cấu hình rollback riêng.

Chi tiết proxy quan trọng: lời gọi phải đi qua bean Spring. Gọi một method transactional khác bằng `this.method()` bên trong cùng object thường không đi qua proxy, nên không nhất thiết mở transaction mới. Code đang giải thích có controller gọi `FoodService` bean nên đường gọi chính đi qua proxy.

`@Transactional(readOnly = true)` ở `getActiveFoods` nói với Spring rằng đây là luồng đọc. Nó không có nghĩa hàm không được ghi cache: Caffeine là RAM ứng dụng, không phải ghi DB. Repository query vẫn chạy bình thường.

#### Vì sao invalidation dùng `afterCommit`?

Trong `FoodService`, `evictMenuCachesAfterCommit` tạo một việc xóa cache và đăng ký callback với `TransactionSynchronizationManager` khi synchronization đang hoạt động.

Thành công:

```text
1. Spring mở transaction
2. updateFood sửa món / repository ghi DB
3. service đăng ký callback xóa cache
4. method trả về cho proxy
5. proxy commit DB thành công
6. Spring gọi afterCommit
7. callback xóa cache liên quan
```

Thất bại:

```text
1. transaction mở
2. có thay đổi tạm trong transaction
3. callback afterCommit đã đăng ký
4. exception làm DB rollback
5. afterCommit không được gọi
6. cache không bị xóa như thể thay đổi đã thành công
```

Nếu xóa cache trước commit, rồi DB rollback, kết quả DB vẫn đúng nhưng cache bị xóa thừa, gây lần đọc tiếp theo phải query DB. Nếu ghi snapshot mới vào cache trước commit thì còn có nguy cơ cache chứa dữ liệu DB chưa xác nhận. Vì thế callback sau commit là ranh giới phù hợp.

Nếu không có transaction synchronization, code chạy eviction ngay. Đây là đường dự phòng cho trường hợp service được gọi ngoài transaction được Spring quản lý.

### 8.3 Cache, key, value, hit, miss và TTL

#### Cache lưu cái gì?

Cache là một vùng nhớ để tra cứu cặp **key → value**. Key là nhãn tìm kiếm; value là dữ liệu được lưu dưới nhãn đó.

Trong code, có hai vùng độc lập:

| Lời gọi | Tên cache | Key | Value dự kiến |
|---|---|---|---|
| `getActiveFoods(null)` | `active-foods` | chuỗi `all` | danh sách tất cả món đang ACTIVE |
| `getActiveFoods(7L)` | `active-foods` | số `7` | danh sách món ACTIVE của category 7 |
| `getFoodById(42L)` | `active-food-details` | số `42` | DTO món có ID 42 |

Tên cache giống tên tủ; key giống ngăn trong tủ. Key `42` trong tủ `active-foods` không trùng key `42` trong tủ `active-food-details`.

#### Vì sao key `all` chứ không dùng null?

Service chọn key bằng toán tử ba ngôi:

```java
Object key = categoryId == null ? "all" : categoryId;
```

Toán tử `điều_kiện ? giá_trị_nếu_đúng : giá_trị_nếu_sai` nghĩa là:

- `categoryId == null` đúng → key là chuỗi `all`.
- Có category ID → key là ID đó.

Một key rõ ràng như `all` tránh phụ thuộc vào cách cache provider xử lý key null, và làm ý nghĩa entry dễ đọc khi debug.

#### Hit và miss

- **Cache hit**: cache tìm thấy key và value chưa hết hạn. Service có thể trả value, không gọi repository cho lần đọc đó.
- **Cache miss**: key chưa từng được lưu, đã hết hạn, hoặc đã bị xóa/evict. Service phải lấy dữ liệu từ repository/database, rồi có thể ghi cache.

Ví dụ category 7 lần đầu:

```text
get(7) -> không thấy -> repository hỏi DB -> put(7, danh sách) -> trả danh sách
```

Lần hai cùng key:

```text
get(7) -> thấy danh sách -> trả ngay; không gọi repository
```

Category 8 dùng key khác, nên lần nạp category 7 không làm category 8 thành hit.

#### Value là DTO vì sao?

`FoodDto` là **Data Transfer Object**: một gói dữ liệu dùng để chuyển thông tin giữa service/controller/API. Nó khác entity ORM thường được dùng để biểu diễn row database và có thể mang trạng thái quản lý bởi ORM.

Cache lưu DTO/danh sách DTO để trả dữ liệu menu. Điều đó tạo snapshot: nếu DB đổi mà entry chưa bị xóa hoặc hết hạn, DTO vẫn chứa giá trị cũ. Đây chính là lý do cần invalidation và vì sao checkout không nên dựa vào menu cache.

#### TTL, `expireAfterWrite`, `maximumSize`, `recordStats`

Cấu hình Caffeine hiện tại:

```java
.maximumSize(1_000)
.expireAfterWrite(Duration.ofMinutes(5))
.recordStats()
```

- `maximumSize(1_000)`: đặt giới hạn số entry cho **mỗi cache**, không phải 1.000 entry tổng cho cả hai. Một entry có thể là cả một danh sách dài, do đó số entry không cho biết chính xác số byte RAM. Khi cần giữ giới hạn, Caffeine có thể chọn entry để loại bỏ.
- `expireAfterWrite(5 phút)`: entry hết hạn sau tối đa khoảng 5 phút tính từ lúc được ghi vào. Đọc entry không đặt lại đồng hồ trong chính sách này. Nếu lấy lại dữ liệu và `put` lại thì thời điểm ghi mới bắt đầu TTL mới.
- `recordStats()`: bật thống kê trong Caffeine như hit/miss/eviction. Nó chỉ thu thập số liệu nội bộ; muốn xem số liệu phải có code/actuator/metrics nối ra ngoài. Chỉ bật dòng này không tự sinh dashboard.

TTL là lưới an toàn cho entry cũ, nhưng không thay thế invalidation. Ví dụ admin đổi giá sau 10 giây thì clear sau commit làm entry biến mất ngay trên instance đó; nếu bỏ clear, entry có thể giữ giá cũ gần 5 phút.

#### Cache giúp khi nào?

Cache có lợi khi cùng key được đọc lại nhiều lần và dữ liệu không đổi quá thường xuyên. Nếu mỗi request dùng một key mới hoặc dữ liệu đổi liên tục, đa số request vẫn miss; khi đó ứng dụng vừa phải quản lý cache vừa phải query DB. Hiệu quả cần đo bằng workload thực, không suy ra chỉ từ việc code có cache.

### 8.4 Read/write lock và kiểm tra cache hai lần

#### Lock giải quyết vấn đề gì?

Nhiều request chạy song song. Nếu hai request cùng thấy cache rỗng, cả hai có thể cùng query DB và cùng ghi một kết quả. Đây gọi là **cache stampede** ở quy mô nhỏ: nhiều công việc giống nhau bị kích hoạt bởi một cache miss.

`FoodService` có:

```java
private final ReentrantReadWriteLock menuCacheLock = new ReentrantReadWriteLock();
```

Đây là lock trong bộ nhớ của object `FoodService`; nó phối hợp thread trên cùng JVM.

#### Read lock

Read lock cho phép nhiều thread cùng giữ khi chỉ đọc. Code dùng nó để thử cache hit:

```java
menuCacheLock.readLock().lock();
try {
    List<FoodDto> cached = cache == null ? null : cache.get(key, List.class);
    if (cached != null) return cached;
} finally {
    menuCacheLock.readLock().unlock();
}
```

Nếu có hit, method trả kết quả. Dù có `return` bên trong `try`, Java vẫn chạy `finally` trước khi thật sự rời method, nên lock được nhả.

#### Write lock và lần kiểm tra thứ hai

Khi miss, code nhả read lock và lấy write lock. Write lock chỉ cho một thread vào vùng độc quyền:

```text
Request A lấy write lock -> query DB -> put vào cache -> nhả lock
Request B đang chờ -----------------------------> lấy lock sau A
```

Sau khi B lấy được lock, nó **kiểm tra cache lần hai**. A có thể vừa nạp xong trong lúc B chờ. Nếu thấy entry thì B trả luôn; nếu không có thì B mới query DB. Đây là cách tránh nhiều request cùng key cùng tải một dữ liệu.

#### Vì sao phải nhả read lock trước khi lấy write lock?

Read/write lock không tự nâng read lock hiện có thành write lock an toàn trong mẫu này. Code nhả read lock trước, rồi lấy write lock riêng. Sau khi chờ, nó kiểm tra lại dữ liệu vì trạng thái có thể đã đổi trong khoảng trống giữa hai khóa.

#### `finally` và nguy cơ deadlock

`finally` bảo đảm `unlock()` được gọi kể cả khi `cache.get` hoặc repository ném exception. Nếu quên nhả khóa, thread khác có thể chờ mãi. Tình trạng nhiều thread chờ khóa lẫn nhau gọi là **deadlock**; mẫu `try/finally` giúp tránh lỗi quên nhả khóa trong luồng này.

#### Đánh đổi của một lock chung

`menuCacheLock` được dùng cho cả danh sách và chi tiết, cho tất cả key. Vì vậy nếu cache miss danh sách đang giữ write lock để query DB, miss chi tiết cũng phải chờ, dù key khác. Cách này dễ phối hợp correctness, nhưng có thể giảm song song khi có nhiều cache miss. Hit vẫn dùng read lock và có thể chạy đồng thời.

### 8.5 Cache cục bộ và cache phân tán

#### “Cục bộ” nghĩa là gì?

Caffeine lưu dữ liệu trong RAM/heap của một tiến trình Java. Nếu chạy backend A và backend B, mỗi tiến trình có Caffeine riêng:

```text
A: active-foods[7] = snapshot A
B: active-foods[7] = snapshot B
```

Hai bản sao có thể khác nhau. Request sửa món chạy vào A thì callback xóa cache của A. A không có kết nối nào trong code hiện tại để báo cho B xóa cache.

#### Lock cũng cục bộ

`ReentrantReadWriteLock` là object Java trong RAM. Nó chỉ điều phối các thread cùng dùng object lock đó, thường là các thread trong một JVM. Nó không khóa database row, không khóa máy khác và không đồng bộ Redis.

#### Nếu nhiều instance thì sao?

Trong ví dụ A/B, sau khi cập nhật, B có thể còn trả snapshot cũ đến khi entry hết TTL hoặc bị loại bỏ. TTL 5 phút giới hạn tuổi tối đa cấu hình, nhưng độ mới tức thời giữa instance không được đảm bảo.

Muốn đồng bộ invalidation giữa nhiều instance, thường cần cache dùng chung hoặc phát event/message khi dữ liệu đổi. Đó là hướng kiến trúc khác; không nên nói source Caffeine hiện tại đã có đồng bộ đó.

### 8.6 Transaction DB, row lock và tồn kho

#### Transaction không phải cache

Transaction bảo vệ thay đổi trong database. Cache là bản sao RAM để đọc nhanh. Hai cơ chế có vai trò khác nhau:

- Transaction: “thay đổi DB có commit/rollback đúng không?”
- Cache: “lần đọc sau có thể dùng bản sao RAM không?”

`@Transactional` bao quanh luồng service/repository theo cấu hình Spring. Cache invalidation được đặt sau commit để nối hai cơ chế đúng thứ tự.

#### Row lock là gì?

Row là một dòng trong bảng, ví dụ dòng món Phở ID 42. Row lock là khóa database áp lên dòng đó để các transaction khác không thể cùng sửa dòng theo cách gây xung đột trước khi transaction hiện tại kết thúc.

Tên repository như `findByIdForUpdate` thường biểu thị query kiểu `SELECT ... FOR UPDATE`. Cần mở repository để xác nhận annotation/SQL thực tế; chỉ nhìn tên method chưa đủ kết luận chính xác DB lock nào được dùng.

#### Cập nhật tồn kho có điều kiện

Ví dụ còn một phần, hai khách cùng mua một phần:

```text
DB ban đầu: stock = 1
A gửi UPDATE giảm 1 với điều kiện stock >= 1 -> cập nhật 1 row, stock còn 0
B gửi cùng điều kiện -> điều kiện stock >= 1 không còn đúng, cập nhật 0 row
```

Service nhìn số row cập nhật để phân biệt thành công/thất bại rồi đọc snapshot để đưa ra lỗi phù hợp như thiếu tồn kho hoặc xung đột cập nhật. Chi tiết SQL nằm ở `FoodRepository`, không phải trong `FoodService`.

#### Vì sao không đọc stock từ cache khi checkout?

Hai request có thể cùng đọc cache “còn 1” trước khi một request nào kịp invalidation. Nếu cả hai dùng snapshot đó như quyết định cuối, cả hai có thể bán cùng phần hàng. Database transaction/conditional update là nơi đồng bộ và phân xử; cache menu chỉ giúp hiển thị nhanh.

### 8.7 Unit test, mock, Spring context test và Testcontainers

#### Unit test

Unit test tập trung vào một lớp hoặc một quy tắc nhỏ. Nó thường thay các hệ thống bên ngoài bằng mock để test nhanh, lặp lại ổn định. Ví dụ test `AuthBulkhead` không cần web server hay database.

#### Mock là gì?

Mock là object giả có thể lập trình hành vi và theo dõi lời gọi. Ví dụ:

```java
when(repository.findAllActiveDtos()).thenReturn(List.of(food));
```

Nghĩa là: “khi service gọi method này trên mock repository, trả danh sách `food` đã chuẩn bị”. Sau đó:

```java
verify(repository, times(1)).findAllActiveDtos();
```

nghĩa là: “xác nhận method đó được gọi đúng một lần”.

Mock tốt để kiểm tra service có gọi dependency đúng số lần và xử lý kết quả ra sao. Nhưng mock không chạy SQL, không kiểm tra index, không mô phỏng lock thật của MySQL.

#### Spring context test

`FoodCacheIntegrationTest` dùng `@SpringJUnitConfig`, import `FoodService` và `FoodCacheConfiguration`. Như vậy Spring thật tạo bean và wiring; cache manager Caffeine cũng thật. Tuy nhiên test tự khai báo repository bằng Mockito mock. Vì thế mức test là:

```text
Spring wiring thật + cache thật + repository giả
```

Nó kiểm tra tích hợp giữa service và cache/config, nhưng không phải test DB thật dù tên class có từ “Integration”.

#### Testcontainers

Testcontainers có thể khởi động MySQL trong container để test truy vấn, transaction và lock với database thật. Đây gần production hơn mock, nhưng vẫn không tự chứng minh mọi tình huống production; cấu hình, version và workload test vẫn quan trọng.

#### Test chứng minh gì và không chứng minh gì?

- Test verify repository gọi một lần: chứng minh cache tránh query lặp trong kịch bản và key test đó.
- Test kiểm tra cache entry null sau update: chứng minh entry bị evict trong setup test đó.
- Test MySQL/Testcontainers: kiểm tra hành vi SQL/transaction được bao phủ.
- Benchmark: đo latency/throughput dưới tải và điều kiện đã chạy.

Một loại bằng chứng không thay thế loại kia. Unit test không nói tốc độ production; benchmark tốt không chứng minh mọi transaction edge case; Spring mock test không chứng minh SQL MySQL đúng.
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

## 13. Đọc benchmark: 500 VU, RATE=30 và các số đo

Hai con số `500 VU` và `RATE=30` không phải hai cách viết của cùng một tải. Chúng đến từ các script k6 khác nhau, dùng cách tạo request khác nhau và trả lời câu hỏi khác nhau.

### 13.1 VU là gì?

**VU** viết tắt của *virtual user* — người dùng ảo do k6 điều khiển. Hãy tưởng tượng mỗi VU là một nhân viên robot làm theo kịch bản:

```text
gửi request -> chờ response -> làm bước tiếp theo -> nghỉ think time -> lặp lại
```

Một VU không đồng nghĩa một request/giây. Nếu server trả lời chậm, VU đó mất nhiều thời gian chờ và tạo ít request hơn. Nếu server trả lời nhanh, VU hoàn thành vòng lặp nhanh hơn và có thể gửi nhiều request hơn trong cùng một giây.

VU cũng không nhất thiết là người dùng thật hay một kết nối HTTP luôn bận. Nó là một luồng thực hiện kịch bản trong bài tải.

### 13.2 Benchmark hỗn hợp “500 VU” chạy thế nào?

Script: `kaggle/benchmark/phase1_mixed.js`; cách chạy và lưu log: `kaggle/benchmark/run-mixed-a2.sh`.

Trong `options.stages`, tải thay đổi như sau:

| Thời gian | Target ở cuối giai đoạn | Diễn giải |
|---|---:|---|
| 30 giây | 50 VU | tăng từ 0 lên 50 |
| 1 phút | 200 VU | tăng từ 50 lên 200 |
| 1 phút | 500 VU | tăng từ 200 lên 500 |
| 30 giây | 0 VU | giảm từ 500 về 0 |

Tổng kịch bản khoảng 3 phút. Các stage ramp từ mức trước tới target; **500 là đỉnh ở cuối stage thứ ba, không phải 500 VU được giữ ổn định suốt một khoảng dài**. Vì vậy cách nói chính xác là “kịch bản tăng tải tới đỉnh 500 VU”.

Mỗi VU chạy một vòng lặp gồm bốn HTTP request **tuần tự**:

1. `GET /api/foods` — danh sách món.
2. `GET /api/foods/search?q=Phở` — tìm món.
3. `GET /api/cart` — đọc giỏ hàng, gửi Bearer token.
4. `POST /api/auth/token` — đăng nhập, thực hiện xác thực mật khẩu.
5. `sleep(0.1)` — nghỉ 0,1 giây rồi VU bắt đầu vòng tiếp.

Ba request đọc/giỏ không chạy song song trong cùng một vòng VU; VU chờ từng response rồi mới gửi request kế. Nhiều VU khác nhau thì hoạt động đồng thời. Hàm `setup()` kiểm tra health và đăng nhập một lần để lấy token dùng cho request cart; việc đăng nhập lặp lại trong kịch bản chính vẫn là một trong bốn request của mỗi vòng.

#### Vì sao 500 VU không bằng 500 request/s?

Một VU có thể phát nhiều request trong một giây nếu vòng lặp ngắn, hoặc rất ít nếu server chậm. Mỗi vòng còn có bốn request và thời gian nghỉ. Vì thế throughput (RPS) là **kết quả đo**, không phải con số được đặt bằng 500.

Trong báo cáo hỗn hợp, Base khoảng `101,6 RPS`, Final khoảng `740,23 RPS`. Final phục vụ nhanh hơn nên các VU hoàn thành nhiều vòng hơn. RPS cao hơn 500 không mâu thuẫn với đỉnh 500 VU: một vòng có bốn request, mỗi VU có thể hoàn thành nhiều vòng trong một giây nếu response nhanh.

Tải này chủ yếu trả lời: **khi có nhiều phiên người dùng chạy đồng thời, toàn hệ thống và các API liên quan phản ứng ra sao?** Nó không cô lập riêng tác động của cache. Base và Final khác nhau ở nhiều thay đổi tích hợp như DB/index, cache, giới hạn xác thực và retry; không thể quy toàn bộ chênh lệch chỉ cho một thay đổi.

### 13.3 RATE=30 chạy thế nào?

Script: `team/member-3-cache/benchmark/cache-toggle/menu-cache-k6.js`.

Script dùng executor `constant-arrival-rate` với `rate=30`, `timeUnit='1s'`. Nghĩa là k6 cố **bắt đầu 30 iteration mỗi giây** trong phase đo. Mỗi iteration ở script này chỉ gọi **một** HTTP GET, nên mục tiêu gần tương đương 30 request/giây.

Đo chính mặc định kéo dài 5 phút:

```text
30 iteration/giây × 300 giây ≈ 9.000 request đo
```

Có thể lệch một request do ranh giới thời gian và cách k6 lập lịch. Trước đo, script có warm-up 25 iteration/giây trong 1 phút; sau đó chờ 30 giây trước khi bắt đầu phase đo. Warm-up và phase đo có tag khác nhau, nên khi đọc báo cáo phải dùng dữ liệu `phase=measure` để trả lời kết quả chính.

`PRE_ALLOCATED_VUS=100` và `MAX_VUS=500` ở script này là số VU k6 cấp sẵn/tối đa để duy trì arrival rate. Chúng **không có nghĩa đang tạo 100 hoặc 500 request/giây**. Nếu VU hiện có không đủ vì response chậm, k6 có thể tăng số VU tới giới hạn. Nếu vẫn không theo kịp, `dropped_iterations` tăng — tức k6 bỏ lỡ một số lần bắt đầu request theo lịch. Các lượt được báo cáo có 0 dropped iteration.

Mỗi iteration chọn endpoint theo tỷ lệ cố định 40/30/30:

- 40% `GET /api/foods` — toàn menu, key cache `all`.
- 30% `GET /api/foods?categoryId=N` — một trong các category đã cấu hình.
- 30% `GET /api/foods/{id}` — một trong các food ID ACTIVE đã cấu hình.

Vì mỗi iteration chỉ gọi một endpoint, ở 30 request/s mục tiêu tương ứng trung bình xấp xỉ 12 request/s toàn menu, 9 request/s danh mục và 9 request/s chi tiết. Đây là tỷ lệ dài hạn; từng giây có thể dao động do iteration được phân phối theo VU/lịch của k6.

Bộ đo này trả lời câu hỏi hẹp hơn: **với cùng một tải đọc menu mục tiêu, bật cache làm thay đổi thời gian phản hồi của từng loại API đọc ra sao?** Nó không có API search, cart hay login trong workload đo chính.

### 13.4 `MODE=warm` có tự bật cache không?

Không. `MODE` trong script chủ yếu gắn nhãn cho kết quả và quyết định cách setup “làm nóng” key. Cấu hình thật của backend phải được đặt khi khởi động:

- Cache bật: backend chạy với `APP_CACHE_ENABLED=true`.
- Cache tắt: backend chạy với `APP_CACHE_ENABLED=false`.

Ở mode bật, setup gọi các endpoint/key để lấp cache trước. Ở mode tắt, các request tương tự làm nóng đường JVM/database nhưng manager no-op không giữ cache. Nếu chỉ đổi `MODE` mà không khởi động backend với property tương ứng, phép so bật/tắt sẽ không đúng.

Để so công bằng, cần giữ nguyên RATE, duration, endpoint IDs, dataset, backend commit, máy, JVM, MySQL và mọi cấu hình khác; chỉ thay `APP_CACHE_ENABLED`. Hồ sơ ZIP lịch sử của phép RATE=30 thiếu một số metadata như source SHA và môi trường, nên kết quả hữu ích để hiểu xu hướng nhưng khó tái lập độc lập đầy đủ.

### 13.5 Số đo ứng với API nào?

Mỗi metric phải đọc cùng tên/tags của nó. Không phải mọi con số trong báo cáo đều nói về cùng một API.

| Metric/bảng | Phạm vi đo | Cách hiểu |
|---|---|---|
| `foods_duration` trong benchmark 500 VU | `GET /api/foods` | thời gian response riêng API danh sách món |
| `search_duration` | `GET /api/foods/search` | riêng API tìm kiếm |
| `cart_duration` | `GET /api/cart` | riêng API giỏ hàng |
| `login_duration` | `POST /api/auth/token` | riêng API login; gồm cả response 503 nếu bulkhead từ chối |
| P95 “tổng” / `http_req_duration` | các request HTTP trong workload chính | gộp nhiều endpoint; không phải riêng menu hay riêng login |
| `menu_all_duration` | `GET /api/foods` không lọc | riêng nhóm toàn menu trong RATE=30 |
| `menu_category_duration` | `GET /api/foods?categoryId=N` | gộp các ID category trong nhóm danh mục |
| `food_detail_duration` | `GET /api/foods/{id}` | gộp các ID món trong nhóm detail |
| RPS/requests | toàn workload hoặc được tag/lọc theo endpoint | số request thực tế hoàn tất mỗi giây; cần xem bảng/tag để biết phạm vi |
| Java CPU, MySQL CPU, host CPU | tiến trình hoặc máy trong khoảng chạy | tài nguyên hệ thống, không phải độ trễ của một API cụ thể |

#### “Tổng” không phải là trung bình của các P95 endpoint

P95 tổng được tính từ tập thời gian của các request trong phạm vi tổng hợp. Nó **không** bằng phép cộng hay trung bình các P95 riêng lẻ. Ví dụ P95 của foods, search, cart, login có thể khác nhau; P95 tổng sắp xếp toàn bộ quan sát cùng nhau rồi lấy percentile 95.

Muốn trả lời “API foods nhanh tới đâu?” hãy xem hàng `GET /api/foods` hoặc trend `foods_duration`. Muốn trả lời “cả hệ thống trong workload này ra sao?” mới dùng metric tổng.

#### P95 nghĩa là gì?

P95 (percentile thứ 95) là ngưỡng mà 95% response đo được nhanh bằng hoặc nhanh hơn ngưỡng đó; 5% còn lại chậm hơn. Ví dụ P95 `293 ms` cho foods nghĩa khoảng 95 trong 100 request foods có thời gian không vượt khoảng 293 ms trong lượt đo đó. Nó không có nghĩa “mọi request mất 293 ms” hoặc “nhanh hơn 95%”.

Khi báo cáo ba lượt, “median P95” thường là lấy P95 riêng của từng lượt rồi chọn trung vị trong ba con số. Nó không nhất thiết là P95 tính trên một file đã gộp cả ba lượt.

### 13.6 Thời gian response được tính từ đâu?

Trong k6, script lưu `response.timings.duration` vào Trend. Đây là thời gian của một HTTP request từ lúc gửi request cho tới khi nhận xong response, theo định nghĩa timing của k6. Nó không bao gồm `sleep(thinkTime)` sau request; think time làm giảm tốc độ VU tạo request nhưng không cộng vào latency của request vừa đo.

- RATE=30 lưu riêng Trend cho toàn menu, category và detail.
- Benchmark 500 VU lưu Trend riêng foods/search/cart/login.
- k6 cũng xuất summary/CSV để tính phân vị, số request, check và lỗi.

Script shell đồng thời chạy `pidstat` để lấy CPU/RAM theo tiến trình Java, MySQL, k6; `mpstat`/`vmstat` theo dõi máy. Các công cụ lấy mẫu mỗi giây. Những số CPU là mức dùng tài nguyên trong khoảng benchmark, không gắn riêng cho một endpoint.

### 13.7 Đọc kết quả 500 VU mà không hiểu nhầm

Trong A2, Final có P95 riêng khoảng 293 ms cho foods, 254 ms search, 278 ms cart; P95 login khoảng 2.640 ms. P95 tổng khoảng 363 ms. Các số này lần lượt nói về từng endpoint hoặc tổng workload, không phải cùng một phép đo API.

Final cũng có khoảng 32 nghìn login response `503 AUTH_OVERLOADED` mỗi lượt median. Đây là hành vi từ chối có chủ đích khi bulkhead đầy. k6 tính 503 vào `http_req_failed` mặc định, vì vậy báo cáo tách thêm `unexpected_http_errors` và `auth_throttled_503`. Khi diễn giải, phải nói rõ vừa có response 503 chủ đích, vừa có lỗi ngoài dự kiến bằng 0 trong các lượt được báo cáo.

Cuối cùng, A2 là phép so **Base với Final tích hợp nhiều thay đổi**. Nó cho thấy bản Final tổng thể hoạt động khác Base trong workload đã chạy, nhưng không chứng minh chỉ riêng cache hoặc chỉ riêng AuthBulkhead tạo ra toàn bộ mức cải thiện.
