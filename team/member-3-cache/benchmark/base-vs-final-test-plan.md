# Kế hoạch kiểm thử tổng thể: Base và bản cuối Pha 2

**Đầu việc:** Thành viên 3
**Trạng thái:** Kế hoạch chạy; chưa có kết quả của phép so sánh tổng thể
**Mục tiêu:** Đo trực tiếp phiên bản nền với phiên bản đã tích hợp các cải tiến Pha 2, trên cùng máy, cùng bộ dữ liệu, cùng workload và cùng cấu hình.

## 1. Câu hỏi cần trả lời

1. Bản cuối có giảm latency ở các API đọc thực đơn so với Base hay không khi cùng chịu workload 30 request/giây?
2. Bản cuối có giảm tài nguyên backend/database hoặc duy trì tải ổn định tốt hơn hay không?
3. Cải tiến index cho truy vấn đơn hàng có được đo bằng workload đủ lớn không?
4. Kiểm soát checkout có giữ đúng tồn kho, giỏ hàng, đơn hàng và xử lý retry/hủy lặp đúng không? Chi phí latency của kiểm soát đồng thời là bao nhiêu?

Phép đo tổng thể trả lời câu 1–2. Các phép đo riêng bên dưới dùng để chỉ ra phần nào đóng góp vào kết quả và kiểm tra các cải tiến giao dịch. Không quy toàn bộ mức thay đổi cho cache hoặc index nếu chỉ có phép so sánh tổng thể.

## 2. Phiên bản cần đo

| Mốc | Commit ứng dụng | Cách chọn mã nguồn |
|---|---|---|
| Base | `510f6415b6af535ceec77213f0b0c7d5082123f7` | Mã ứng dụng gốc, cùng commit được dùng làm `BASE_COMMIT` trong notebook. Nhánh `test-base` có thêm benchmark/setup nhưng phần `src/` giữ nguyên. |
| Final | `66489c851c6c790af18ba0f7c21e673815e345a1` | Commit `db-cache` hiện chứa các cải tiến Pha 2 đã tích hợp. Xác nhận SHA lại ngay trước khi chạy; không dùng tên nhánh thay cho SHA. |

Nếu SHA Final thay đổi trước khi benchmark, Thành viên 1 chốt SHA mới và cập nhật bảng này cùng manifest. Không build hai mốc từ working tree đang sửa dở.

## 3. Ma trận các phép đo

| Mã phép đo | So sánh | Tải chính | Điều có thể kết luận |
|---|---|---|---|
| T1 — Tổng thể đọc chính | Base so với Final, cache Final bật mặc định | Workload menu hỗn hợp, `RATE=30`, 3 lượt/mốc | Hiệu quả tổng hợp trên API thực đơn ở tải đã chọn. Cùng một RATE cho cả Base và Final. |
| T1c — Cache lạnh (tùy chọn) | Base so với Final; JVM mới và không gọi route thực đơn trước measure | Cùng workload và `RATE=30`, báo riêng 60 giây đầu và cửa sổ 5 phút | Chi phí first-hit/cold-cache; cần script bỏ bước prime trong `setup()`. Đây là phép đo tùy chọn, không thuộc kết quả T1 chính. |
| T2 — Tách tác động cache | Cùng một SHA Final, `APP_CACHE_ENABLED=true` so với `false` | Cùng workload T1 và `RATE=30`, 3 lượt mỗi chế độ | Tác động của cache trên chính bản Final. Không dùng Base làm đại diện cho Final tắt cache. |
| T3 — Tác động DB | Base `510f6415…` so với mốc DB `f45d5b7a793d84574d3594c72057bfc75cc57f37` | Cùng workload T1; cùng dữ liệu và môi trường | Tác động gần riêng của thay đổi DB/query lên API thực đơn. SHA lấy từ summary benchmark hiện có; xác nhận commit trước khi build. |
| T4 — Danh sách đơn hàng | Base so với Final trên dữ liệu đơn hàng tổng hợp giống nhau | `GET /api/orders`, cùng tài khoản/role, bộ lọc và phân trang | Tác động của các thay đổi truy vấn/index orders. Dataset 8 đơn mẫu không đủ để kết luận hiệu năng trên bảng orders lớn. |
| T5 — Checkout tranh chấp | Base so với Final; chạy tách khỏi tải đọc | Cùng fixture 50 khách, mỗi giỏ một món, tồn kho ban đầu 10 | Kết quả tổng thể và correctness. Không quy riêng chênh lệch cho concurrency control. |
| T5b — Chi phí concurrency control | Cùng SHA Final, `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false` so với `true` | Cùng fixture/workload T5, 3 lượt mỗi chế độ | Đo tác động của nhánh kiểm soát checkout trên cùng mã nguồn; báo correctness riêng. |
| T6 — Hợp đồng giao dịch | Final, ca chức năng có đầu vào và audit DB cố định | Replay, key/payload xung đột, hủy lặp, rollback, cache invalidation, thêm giỏ và checkout đồng thời | Xác nhận hành vi nghiệp vụ. Đây là kiểm tra correctness; không dùng thay cho benchmark hiệu năng. |

## 4. Môi trường chung

Chạy T1–T5b trong cùng một Kaggle CPU session, cùng kernel/VM; không thay máy giữa Base và Final. Kaggle công bố CPU Notebook có 4 CPU cores, 30 GB RAM và tối đa 12 giờ cho một session; đây là tài nguyên cấp phát, không phải cam kết hệ thống phục vụ được một mức RPS cụ thể ([tài liệu Kaggle Notebooks](https://www.kaggle.com/docs/notebooks)). Ghi cấu hình thực tế trong từng lượt.

- Accelerator: `None`; ghi số vCPU và RAM thực tế, mục tiêu lịch sử là 4 vCPU và khoảng 30 GiB RAM.
- Java 21; Spring Boot/JAR được build từ đúng commit của lượt.
- MySQL: mục tiêu `8.4.13` theo cấu hình repo. Notebook hiện cài repository `mysql-8.4-lts` và chỉ kiểm tra tiền tố `8.4.`, nên chưa ghim patch. Trước đợt đo, sửa cách cài/ghim đúng `8.4.13` nếu gói đó còn cài được; nếu không, cài một patch `8.4.x` khả dụng một lần, giữ nguyên mysqld trong cả đợt, ghi `SELECT VERSION()` trước/sau từng mốc và chỉ ghép kết quả có cùng patch. Không chạy lại bước `apt-get update/install` khi đổi commit.
- Cả hai dùng `InnoDB`, `utf8mb4`, `utf8mb4_0900_as_ci`, `REPEATABLE-READ` và UTC. Kiểm tra giá trị global, database và session; dừng lượt nếu không khớp.
- JVM: `-Xms2g -Xmx6g`; Hikari pool 50; Tomcat threads 200. Dùng các giá trị này cho mọi lượt.
- Caffeine: Base không có cache ứng dụng; Final dùng mặc định `APP_CACHE_ENABLED=true` ở T1. T2 là phép tách cache riêng, đổi duy nhất biến này.
- Không chạy benchmark khác, Maven suite, build hoặc tác vụ nặng đồng thời với k6. Khởi động lại JVM giữa các lượt; MySQL giữ nguyên trong cặp/phiên để giảm biến động.
- Ghi `k6 version`, phiên bản kernel/OS, commit ứng dụng, commit/hash script, cấu hình JVM, MySQL, schema và dữ liệu vào manifest từng lượt.

Không dùng các số liệu MySQL `8.0.46` hoặc các lượt MySQL `8.4.13` cũ như kết quả của đợt mới nếu không cùng workload/SHA. Nếu không thể giữ cùng patch cho Base và Final thì dừng cặp đó, không diễn giải như A/B cùng môi trường.

## 5. Khởi tạo database và dữ liệu

Mỗi lần chuyển Base ↔ Final phải tạo lại database benchmark rỗng. Không dùng lại dữ liệu đã bị thay đổi bởi lượt checkout.

1. Checkout/build đúng SHA ứng dụng; xác nhận `git rev-parse HEAD` bằng SHA trong manifest.
2. Dùng `schema.sql` từ chính commit ứng dụng đang đo. Schema khác nhau là một phần của cải tiến DB; không chép schema Final sang Base.
3. Dùng cùng seed gốc `src/main/resources/db/seed.sql`, SHA-256 kỳ vọng `b7d7502195086b9c0e728b4085f9a5035c8575e50773ff98d3e7408dda155c4e`.
4. Chạy cùng `make-benchmark-foods.py` với `--total-foods 6000`. Dự kiến 18 món seed + 5.982 món sinh = 6.000 món; 5.399 món `ACTIVE`. Ghi hash file SQL sinh ra và kết quả đếm từ MySQL.
5. Trước lượt đo, kiểm tra dữ liệu chuẩn: category 1 có cả `ACTIVE` và `INACTIVE`; món ID 1 còn `ACTIVE`; tổng số món và số active đúng kỳ vọng.
6. Lưu riêng hash seed, generator, SQL sinh, schema, các truy vấn dùng trong lượt và kết quả kiểm tra dữ liệu.

Benchmark notebook/setup đã được đưa vào `test-base` để dùng chung cách tạo dữ liệu. Notebook lấy schema theo `APP_COMMIT`, seed cố định từ `BASE_COMMIT`, rồi sinh 6.000 món. Trước khi chạy, tách phần cài runtime/MySQL khỏi cell build/reset: cài MySQL đúng một lần; mỗi lần đổi commit chỉ dừng backend, checkout/build SHA kế tiếp, drop/recreate DB và nạp lại schema/seed/generator. Giữ mysqld cùng session. Không chạy lại cell có `apt-get update/install` giữa Base và Final.

## 6. T1 — So sánh tổng thể API thực đơn

### Workload cố định

Dùng một bản benchmark độc lập của [`menu-cache-k6.js`](cache-toggle/menu-cache-k6.js) cho cả Base và Final. Trước khi upload, đặt bản dùng cho đợt này tại `kaggle/dataset/benchmark/base-final-menu-k6.js`; giữ nguyên một file/hash trong toàn bộ đợt. Không trông chờ script có sẵn trong checkout Base: thư mục `team/member-3-cache/` không có ở commit Base và notebook chỉ tìm các runner trong Kaggle Dataset. Script hiện giữ response body trong k6; vì workload có route trả toàn bộ 5.399 món, tạo bản benchmark mới có `discardResponseBodies: true` (checks chỉ kiểm status) để giảm tải bộ nhớ/client. Không sửa script cache lịch sử; ghi hash bản mới.

- Mức đo duy nhất: `RATE=30` iteration/giây, `DURATION=5m`, `WARMUP_RATE=25`, `WARMUP_DURATION=1m`, settle `30s`. Dùng `PRE_ALLOCATED_VUS=100`, `MAX_VUS=500`.
- Workload mỗi iteration một request: 40% `GET /api/foods`, 30% `GET /api/foods?categoryId=...`, 30% `GET /api/foods/{id}`.
- Cùng `FOOD_IDS`, `CATEGORY_IDS`, request timeout, số VU cấp phát và mức tối đa. Chốt ID trong manifest; không sửa khác nhau theo mốc.
- Chỉ dùng mẫu gắn `phase=measure` trong so sánh chính. Báo riêng warmup và setup.

Workload này đo steady-state sau khi k6 `setup()` gọi trước các cache key; T1 không đại diện cho cold cache. Mỗi request là một GET nên offered RATE cũng là request/giây nếu k6 không drop iteration. `MODE` chỉ là tag của script; cache thật được điều khiển bởi biến backend `APP_CACHE_ENABLED` (Base không có cache, Final bật ở T1).

T1c cold-cache chỉ chạy nếu nhóm cần kết luận riêng về first-hit: script phải có tùy chọn không gọi preflight menu trong `setup()`, khởi động JVM mới, chờ idle 2 phút, rồi đo cùng route ở `RATE=30`. Báo riêng 60 giây đầu và toàn bộ 5 phút. Không lấy T1 warm-cache làm bằng chứng cho cold start.

### Chuẩn bị và chạy k6

1. Tạo Kaggle Dataset version mới, chứa toàn bộ `kaggle/benchmark/*` và bản `base-final-menu-k6.js`; gắn cùng một version Dataset vào notebook cho mọi mốc.
2. Cài Java/MySQL/k6 một lần. Trước khi đo, kiểm tra `SELECT VERSION()` và SQL defaults; tạo lại database theo mục 5 cho từng app SHA. Build JAR cho đúng SHA, khởi động backend với cùng JVM/pool/thread flags và `APP_CACHE_ENABLED=true` ở Final.
3. Trước lượt, tạo `$OUT`, lưu `environment.txt`, kiểm tra health và count/hash dữ liệu. Chạy monitor từ trước warm-up đến sau đo:

   Chạy monitor và k6 trong cùng một `%%bash` cell để PID monitor còn trong cùng shell; dưới đây là lệnh cho lượt T1 đầy đủ:

   ```bash
   set -euo pipefail
   OUT=/kaggle/working/results/base-vs-final/T1-base-r1
   K6_SCRIPT="$(find /kaggle/input -path '*/benchmark/base-final-menu-k6.js' -print -quit)"
   test -n "$K6_SCRIPT"
   mkdir -p "$OUT"
   pids=()
   stop_monitors() { for p in "${pids[@]}"; do kill "$p" 2>/dev/null || true; done; wait || true; }
   trap stop_monitors EXIT
   pidstat -h -u -r -C java 1 > "$OUT/java-pidstat.txt" & pids+=("$!")
   pidstat -h -u -r -C mysqld 1 > "$OUT/mysql-pidstat.txt" & pids+=("$!")
   pidstat -h -u -r -C k6 1 > "$OUT/k6-pidstat.txt" & pids+=("$!")
   mpstat 1 > "$OUT/host-mpstat.txt" & pids+=("$!")
   vmstat -w 1 > "$OUT/host-vmstat.txt" & pids+=("$!")
   MODE=warm BASE_URL=http://127.0.0.1:8080 RATE=30 DURATION=5m \
     WARMUP_RATE=25 WARMUP_DURATION=1m WARMUP_SETTLE_DURATION=30s \
     PRE_ALLOCATED_VUS=100 MAX_VUS=500 \
     k6 run --quiet --out csv="$OUT/k6.csv" \
       --summary-export "$OUT/summary.json" "$K6_SCRIPT" 2>&1 | tee "$OUT/k6.log"
   cp /kaggle/working/server.log "$OUT/server.log"
   ```

   Đổi output path theo mốc và lượt (`T1-base-r1`, `T1-final-r1`, v.v.); giữ nguyên mọi tham số tải. Ghi `APP_COMMIT`, `APP_CACHE_ENABLED`, MySQL version, script hash và biến workload vào `environment.txt` trước khi chạy. Chỉ thống kê samples `phase=measure`, theo endpoint. Bảo đảm `/kaggle/working/server.log` đúng log của JVM hiện tại.

### Số lượt và thứ tự

Chạy 3 lượt hợp lệ mỗi mốc. Ghép Base và Final theo cặp; đảo thứ tự lượt để giảm ảnh hưởng drift:

1. Cặp 1: Base r1 → Final r1.
2. Cặp 2: Final r2 → Base r2.
3. Cặp 3: Base r3 → Final r3.

Chọn cố định `RATE=30` cho toàn bộ phép so sánh chính. Mức này đã có dữ liệu chạy ổn định với cấu hình Kaggle và tạo khoảng 9.000 request mỗi lượt đo 5 phút; theo tỷ lệ workload, mỗi lượt có xấp xỉ 3.600 request toàn menu, 2.700 request lọc category và 2.700 request chi tiết. Ba lượt mỗi mốc cho phép báo từng lượt, median p95 và độ biến động mà không phải dò nhiều mức tải. Không thêm lượt `RATE=120` hay capacity sweep vào kế hoạch chính; chúng sẽ làm tăng thời gian và tạo thêm điều kiện tải cần diễn giải.

Kaggle công bố tài nguyên CPU Notebook (4 CPU cores, 30 GB RAM, thời lượng session tối đa 12 giờ), nhưng thông số đó không bảo đảm ứng dụng, MySQL và k6 cùng duy trì được một RPS cụ thể ([tài liệu Kaggle](https://www.kaggle.com/docs/notebooks)). Dùng health check, kiểm tra dữ liệu và theo dõi `dropped_iterations`/lỗi trong chính lượt đo để xác nhận tính hợp lệ; không cần lượt smoke tải riêng ở RATE khác. Nếu `RATE=30` không đạt tiêu chí hợp lệ, giữ artifact, tìm nguyên nhân rồi chạy lại cặp Base–Final ở cùng RATE.

Mỗi lần đổi ứng dụng: dừng JVM cũ, khởi động commit cần đo với cùng flags, chờ health `UP`, xác nhận SHA thực tế, kiểm tra fixture và mới chạy k6. Tải không đạt threshold hoặc có dropped iteration thì giữ artifact; chỉ chạy lại sau khi xác định nguyên nhân, không xóa lượt lỗi. Nghỉ cố định 2 phút giữa các lượt và đảo thứ tự Base/Final theo các cặp ở trên.

### Chỉ số và cách so sánh

Tách theo endpoint; không gộp latency của toàn menu, category và chi tiết vào một con số:

- p50, p95, p99 và max latency.
- Số request thực tế/giây; lỗi HTTP và tỷ lệ lỗi; `dropped_iterations`.
- CPU/RSS của Java, MySQL, k6 và host trong thời gian đo.
- Kích thước response hoặc bytes/request nếu artifact có sẵn.

Báo từng lượt và trung vị p95 của ba lượt cho mỗi mốc. Mức giảm p95 = `(median_p95_Base - median_p95_Final) / median_p95_Base × 100%`. Báo chênh lệch p95 theo từng cặp cùng với median, không chỉ tỷ lệ phần trăm tổng hợp.

Ở T1, RATE là offered load. Báo delivered requests, dropped iterations và HTTP errors; chỉ xem đạt target khi delivered rate xấp xỉ offered rate và không có drops. Kết luận hiệu năng trong phạm vi `RATE=30`; không gọi đây là năng lực tối đa hay suy ra throughput tối đa.

## 7. T2/T3 — Tách đóng góp cache và DB

Các lượt này không thay thế T1; dùng để giải thích nguồn tác động.

- **T2 cache:** cùng SHA Final, cùng schema/dataset/VM/workload, so sánh `APP_CACHE_ENABLED=true` và `false`. Ba lượt mỗi chế độ, đảo thứ tự. Cùng Java, JVM, pool, route, `RATE=30` và thời lượng như T1. Không gọi Base là “Final cache-off”.
- **T3 DB:** dùng SHA Base và `f45d5b7a793d84574d3594c72057bfc75cc57f37` (mốc `db` trong `run-summary-template.csv`). Giữ cache tắt/không có ở cả hai, cùng workload, cùng dữ liệu/runtime; xác nhận commit tồn tại và app tree khớp với milestone DB trước khi build. Nếu không khớp thì bỏ T3, không gán nhãn tác động riêng cho DB.
- Lưu EXPLAIN/EXPLAIN ANALYZE cho các query có liên quan. Kết hợp plan, latency và tài nguyên; chỉ EXPLAIN thay đổi không đủ để tuyên bố API nhanh hơn.

## 8. T4 — Kiểm tra truy vấn và index orders

Chạy sau khi fixture 100.000 đơn đã được chuẩn bị. Dùng token được tạo trước khi đo; login/setup không tính vào latency API orders.

- Đo hai truy vấn cố định: customer `GET /api/orders?page=0&size=20` (owner filter và index `(user_id, created_at, id)`); admin `GET /api/orders?status=PENDING&page=0&size=20` (status filter và index `(status, created_at, id)`). Cùng role/account, status, page/size và token setup ở cả hai mốc. Không đổi sang endpoint/role khác giữa cặp.
- Fixture: 100.000 orders, 200.000 order_items, 1.000 khách (100 orders/khách), generator deterministic mới. Dùng dải user ID `10001–11000`, order ID `10000–109999`; tạo thêm một login customer cố định trong 1.000 user và dùng admin seed ID 1. Dùng password hash tương thích với mật khẩu benchmark; phone/email/user/order/item IDs phải duy nhất. Mỗi order có 2 item food 1/2, FK hợp lệ, timestamp UTC; để đơn giản và hợp lệ theo nghiệp vụ, dùng `DINE_IN`/`CASH` cho toàn fixture, phân bố status chính xác `PENDING=25%`, `CONFIRMED=25%`, `PROCESSING=25%`, `COMPLETED=15%`, `CANCELLED=10%` (tổng 100%; không sinh `SHIPPING`). Chốt giá trị timestamp/confirmed/cancelled actor fields cho từng status trong generator, không đổi giữa Base/Final. Lưu file SQL và SHA.
- Dùng cùng k6 arrival-rate runner cho hai query, từng query một lượt: 30 request/giây, warmup 25 request/giây trong 1 phút, settle 30 giây, 5 phút đo, 3 lượt/mốc, 100/500 preallocated/max VU. Không thêm capacity sweep vào kế hoạch này.
- Ghi số lần query list/count, kết quả `totalElements`, thứ tự IDs và tổng rows trả về; `GET /api/orders` có thể gọi truy vấn đếm khi trang đầy 20 dòng. Lưu EXPLAIN/EXPLAIN ANALYZE cho đúng SQL sinh ra ở cả hai query.
- Reset DB, nạp lại cùng seed + 6.000 món + fixture orders trước mỗi lượt. Không chạy checkout song song.

Generator orders hiện chưa có trong repo; đây là deliverable cần tạo và review trước T4. Không tuyên bố đã benchmark index orders nếu chưa tạo fixture, chưa lưu hash và chưa chạy hai truy vấn trên cùng dataset.

## 9. T5/T5b — Checkout và tranh chấp tồn kho

Chạy tách khỏi các workload đọc. Dùng cùng checkout script/fixture đã chốt cho cả commit; schema lấy từ từng commit, seed/generator dữ liệu món vẫn giữ như T1.

- Fixture: 50 khách độc lập, 50 giỏ, một món trong mỗi giỏ, `food_id=1`, stock ban đầu 10. Với Final concurrency bật, kỳ vọng 10 checkout thành công, 40 `409 INSUFFICIENT_STOCK`, stock cuối 0; snapshot trạng thái fixture trước mỗi lượt và restore trước lượt tiếp theo.
- Chuẩn bị theo đúng [`checkout-fixture.sql`](../../../kaggle/benchmark/checkout-fixture.sql), tạo file login bằng `make-checkout-users.py`, dump snapshot sau preflight; restore snapshot trước mỗi lượt. SQL fixture chỉ apply một lần lên DB mới.
- Mỗi lượt T5: 50 VU, một checkout/customer, cửa sổ tối đa 2 phút; 3 lượt mỗi mốc. Login/setup không tính vào latency checkout.
- Thu HTTP response latency p50/p95/p99 (metric hiện tên `checkout_transaction_duration` nhưng là `response.timings.duration`), số `201`, `409 INSUFFICIENT_STOCK`, lỗi hệ thống, timeout, deadlock, log backend và kết quả audit DB. Báo latency riêng theo outcome; không gộp p95 của `201` và lỗi.
- Correctness: không bán vượt tồn kho; stock không âm; không có order/header/detail một phần; số lượng order item khớp các đơn thành công; giỏ thành công được xóa theo hợp đồng; giỏ bị từ chối giữ nguyên.
- Nếu Base vi phạm invariant, ghi nhận đó là hành vi baseline và không đưa các lỗi nghiệp vụ vào latency thành công như thể là request tương đương. Báo riêng latency theo outcome và thông lượng yêu cầu.

T5b dùng cùng Final JAR, schema, DB snapshot, request script và fixture; chỉ đổi `BYTEME_CHECKOUT_CONCURRENCY_CONTROL`. Chạy ba lượt/mode, đảo thứ tự, restore snapshot trước mỗi lượt. Báo latency theo HTTP outcome và correctness riêng; A có thể sai tồn kho nên không xem A/B là hai kết quả nghiệp vụ tương đương.

Chạy thêm các ca hợp đồng Final riêng: (1) cùng user/key/payload replay cùng order ID/response, không đổi thêm stock/order; (2) cùng user/key payload khác trả `409 IDEMPOTENCY_KEY_REUSED`, snapshot DB không đổi; (3) cancel hai lần, lần hai `200`, stock chỉ hoàn một lần; (4) rollback hai món, món thứ hai thiếu stock thì món thứ nhất không bị trừ và không có order, cart giữ nguyên; (5) warm cache rồi update/deactivate food, sau commit list/detail phản ánh trạng thái mới; (6) 20 request add cùng customer/food song song, cuối cùng đúng một `cart_items` row quantity 20; (7) mixed add-to-cart và checkout trên cùng một customer, giỏ ban đầu có 1 unit food 1 và stock dư. Kết quả hợp lệ phải tương đương một trong hai thứ tự tuần tự: add trước thì order có quantity 2, cart rỗng, stock giảm 2; checkout trước thì order có quantity 1, cart còn quantity 1, stock giảm 1. Cả hai phải có đúng một order, không có deadlock/partial write và stock phải khớp audit. Lưu endpoint/status/SQLState, rollback và audit stock/cart. Đối chiếu response và DB audit cho từng case. Đây là correctness gate, không gộp với số liệu T1.

## 10. Quy tắc hợp lệ và cách báo cáo

Trước benchmark, chạy `./mvnw test` trên SHA Final trong môi trường có Docker/Testcontainers (máy local hoặc CI), lưu báo cáo và kết thúc test/build trước khi Kaggle bắt đầu tải. Một lượt T1/T2/T3/T4 chỉ được dùng khi:

- Đúng SHA app và hash benchmark; đúng MySQL patch, Java, k6 và runtime đã chốt.
- Đúng số lượng dữ liệu và seed/generator hash; health `UP` trước/sau.
- Checks đều pass, HTTP error rate < 1%, dropped iterations = 0; nếu ngưỡng nào không đạt, giữ artifact và chạy lại cặp tương ứng.
- Không có tiến trình cạnh tranh, OOM, restart hoặc ERROR/Exception backend chưa được giải thích.
- Mức biến động giữa ba lượt được báo. Nếu `(max p95 - min p95) / median p95 > 15%` ở một mốc hoặc dấu của chênh lệch p95 Base–Final đổi giữa các cặp, chưa kết luận; chạy thêm hai cặp cùng cấu hình và giữ cả kết quả cũ/mới.

Với T5/T5b, status `409 INSUFFICIENT_STOCK` là kết quả nghiệp vụ dự kiến; tách nó khỏi HTTP/system errors. Deadlock/5xx của Base hoặc T5b A là kết quả cần báo, không tự động xóa lượt. Nếu load generator/transport gặp lỗi độc lập làm lượng request gửi giữa hai ca khác nhau, giữ artifact và không dùng latency đó làm so sánh tương đương. Với T6, tiêu chí là response cùng invariant DB đã nêu, không dùng ngưỡng HTTP error chung.

Tổng hợp bằng bảng gồm: SHA, MySQL thực tế, dữ liệu/hash, workload, số lượt hợp lệ, từng p95 và median p95, p99, throughput đạt, error/drop, CPU/RSS, và kết luận theo phạm vi. Ghi rõ nếu khác biệt không ổn định giữa các cặp hoặc Final không cải thiện. Không hứa trước kết quả.

## 11. Lưu artifact

Lưu một thư mục riêng cho từng lượt, ví dụ:

```text
kaggle/results/phase2/raw/base-vs-final/
  T1-base-r1/  T1-final-r1/
  T1-final-r2/ T1-base-r2/
  T1-base-r3/  T1-final-r3/
  T4-orders/...
  T5-checkout/...
```

Mỗi thư mục giữ CSV k6, summary JSON, log k6/backend, CPU/RAM monitors, manifest môi trường, SHA app/script/schema/seed/generator/data, kết quả correctness và query plan. Tóm tắt đường dẫn artifact và kết quả vào [báo cáo cuối Pha 2](../../../report-final-phase2.md); không thay số liệu lịch sử bằng số liệu mới nếu chưa ghi rõ SHA và môi trường.

## 12. Lịch chạy dự kiến

1. **Chốt đầu vào:** Thành viên 1 xác nhận Final SHA; Thành viên 3 xác nhận SHA mốc DB, tạo script chung T1, fixture orders, MySQL setup, monitor/summary và version Kaggle Dataset.
2. **Smoke/preflight:** nạp Base một lần, xác nhận 6.000 món/5.399 active, health/API và fixture; không lấy smoke làm kết quả.
3. **T1:** chạy 6 lượt Base/Final ở RATE 30 theo thứ tự ghép cặp đã định; không chạy smoke tải ở RATE khác.
4. **T2/T3 tách tác động:** 6 lượt mỗi so sánh khi đúng SHA; không gộp với T1.
5. **T4 orders:** tạo generator/fixture, kiểm tra count/hash, chạy hai query cố định, 6 lượt mỗi query.
6. **T5/T5b/T6 giao dịch:** restore snapshot mỗi lượt, chạy load/audit; chạy Maven suite riêng trước toàn bộ benchmark.
7. **Đóng gói:** kiểm tra artifact, tính thống kê, ghi giới hạn và cập nhật báo cáo cuối. Chỉ thêm T1c nếu cần trả lời riêng câu hỏi cold-cache; vẫn giữ RATE 30.

## Tham chiếu đầu vào

- [Benchmark Kaggle tổng thể và cấu hình workload](../../../kaggle/benchmark/benchmark.yaml)
- [Notebook khởi tạo cùng dataset cho Base/Final](../../../kaggle/script/byteme_kaggle_benchmark.ipynb)
- [Generator 6.000 món](../../../kaggle/benchmark/make-benchmark-foods.py)
- [Kịch bản menu RATE](cache-toggle/menu-cache-k6.js)
- [Fixture checkout](../../../kaggle/benchmark/checkout-fixture.sql), [audit checkout](../../../kaggle/benchmark/checkout-audit.sql)
- [Kế hoạch benchmark sau merge](../../../docs/benchmark/kaggle-sau-khi-merge.md)
- [Ma trận và raw artifact](../../../kaggle/results/phase2/run-summary-template.csv)
