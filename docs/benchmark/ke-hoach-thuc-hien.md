# Kế hoạch và cách chạy benchmark ByteMe

## 1. Mốc nền và cấu hình được đóng băng

| Thành phần | Giá trị chuẩn |
|---|---|
| Repo | `ByteMe` |
| Commit nền | `510f6415b6af535ceec77213f0b0c7d5082123f7` (HEAD lúc lập kế hoạch; working tree sạch) |
| Java | Java 21; ghi lại đầy đủ `java -version` trong mỗi phiên Kaggle |
| Backend | Spring Boot 3.5.16; Jar phải build từ commit tương ứng với mốc đang đo |
| MySQL | 8.4 LTS; local/Testcontainers pin `mysql:8.4.13`; InnoDB, `utf8mb4`/`utf8mb4_0900_as_ci`, `REPEATABLE-READ`, session UTC; lưu `SELECT VERSION()` và các giá trị thực tế mỗi lượt |
| Kaggle | Accelerator `None` (CPU), Internet `ON`; phiên trước ghi 4 vCPU / 30 GB RAM. Đo lại bằng `lscpu`, `/proc/meminfo` ở đầu mỗi phiên vì tài nguyên Kaggle có thể đổi |
| K6 | Lưu phiên bản lệnh `k6 version` trước lượt đầu; dùng đúng phiên bản đó cho các mốc sau |
| JVM | `-Xms2g -Xmx6g` |
| HikariCP | `maximumPoolSize=50` (ứng dụng dùng `DB_POOL_SIZE`, mặc định `50`) |
| Tomcat | `threads.max=200` |
| MySQL placement | Cùng Kaggle VM với backend và k6, như notebook cũ; ghi CPU tiến trình k6 để thấy overhead của load generator |
| Dữ liệu đọc | Schema của commit đang chạy, seed cố định từ `BASE_COMMIT`, cộng 6.000 món từ `make-benchmark-foods.py`; ghi hash và số dòng trước mỗi mốc |
| Workload đọc | 50 VU cố định, 100 ms nghỉ giữa các lần gọi, 2 phút warm-up riêng, 5 phút đo, 2 phút nghỉ; mỗi request chỉ gọi một endpoint đang được đo |
| Số lượt | 3 lượt cho mỗi endpoint ở mỗi trạng thái/mốc; chạy tuần tự, không chạy checkout chồng lên lượt đọc |
| Endpoint chi tiết | `GET /api/foods/1`; ID 1 là món ACTIVE trong seed hiện tại |

Giá trị Kaggle 4 vCPU/30 GB và cấu hình JVM/pool/thread ở trên lấy từ báo cáo cũ trong repo. Chúng là cấu hình mục tiêu, không phải cam kết rằng Kaggle sẽ cấp đúng tài nguyên. Nếu phiên Kaggle thực tế khác, ghi rõ vào `environment.txt`; không gộp kết quả như thể cùng máy.

## 2. Các mốc chạy theo thứ tự

| Mốc | Thành phần đang bật | Cần lưu |
|---|---|---|
| `base` | Commit nền, schema/query gốc | 3 lượt list + 3 lượt detail; EXPLAIN trước tối ưu |
| `db` | Chỉ thay đổi DB/query đã được EXPLAIN và đo chứng minh | Cùng workloads; plan trước/sau; migration/DDL và hash |
| `db-cache` | DB + cache | Mỗi endpoint đo riêng cache lạnh và cache ấm, cùng 50 VU / 5 phút |
| `db-cache-concurrency` | DB + cache + concurrency control | Đo đọc như các mốc trước và checkout riêng; xác minh correctness giao dịch |

Ở mỗi mốc, lưu commit ứng dụng, hash schema/seed, hash các script benchmark, cấu hình, phiên bản công cụ và thay đổi so với mốc trước. Base nghĩa là phần mã ứng dụng/schema ở commit đã chốt; các script benchmark trong thư mục `kaggle/benchmark` có thể là artifact bổ sung và cần giữ nguyên hash khi chạy qua các mốc. Nếu Kaggle session đổi, tạo bản ghi môi trường mới; nếu CPU/RAM, MySQL hay k6 khác, đánh dấu so sánh bị ảnh hưởng.

### Định nghĩa cache lạnh/ấm

- **Lạnh:** khởi động lại backend để làm rỗng cache ứng dụng, chờ health check rồi để app idle 2 phút; không gọi API thực đơn trước khi đo. MySQL không khởi động lại, do đó báo cáo đây là **cache ứng dụng lạnh, buffer pool MySQL giữ nguyên**.
- **Ấm:** khởi động lại backend như trên, dùng đúng route/key benchmark để làm nóng cache trong 2 phút, sau đó bắt đầu lượt đo.
- Cả hai lượt đều dùng cùng dataset, 50 VU, 100 ms pacing và 5 phút đo. Với lượt lạnh, lưu cả latency theo thời gian và cửa sổ 60 giây đầu để nhìn thấy chi phí cache miss; số tổng 5 phút vẫn được giữ để đối chiếu workload giống nhau.
- Mốc `base` và `db` chưa có cache ứng dụng thì ghi `N/A`; không gọi warm-up DB là cache ứng dụng.

## 3. Các tệp benchmark

- Kịch bản checkout k6: [kaggle/benchmark/checkout.js](../../kaggle/benchmark/checkout.js)

- Cấu hình cố định: [`kaggle/benchmark/benchmark.yaml`](../../kaggle/benchmark/benchmark.yaml)
- Kịch bản đọc k6: [`kaggle/benchmark/foods_read.js`](../../kaggle/benchmark/foods_read.js)
- Sinh dữ liệu và kiểm tra API: [`make-benchmark-foods.py`](../../kaggle/benchmark/make-benchmark-foods.py), [`validate-foods.py`](../../kaggle/benchmark/validate-foods.py)
- Runner đọc/checkout: [`run-read.sh`](../../kaggle/benchmark/run-read.sh), [`run-checkout.sh`](../../kaggle/benchmark/run-checkout.sh)
- Câu lệnh EXPLAIN: [`explain-foods.sql`](../../kaggle/benchmark/explain-foods.sql), [`explain-orders.sql`](../../kaggle/benchmark/explain-orders.sql)
- Fixture và audit checkout: [`checkout-fixture.sql`](../../kaggle/benchmark/checkout-fixture.sql), [`checkout-audit.sql`](../../kaggle/benchmark/checkout-audit.sql)
- Kết quả và bảng ghi: [`kaggle/results/phase2/bao-cao-ket-qua.md`](../../kaggle/results/phase2/bao-cao-ket-qua.md)
- Vị trí dành cho raw data: [`kaggle/results/phase2/raw/README.md`](../../kaggle/results/phase2/raw/README.md)

Các lệnh dưới đây chạy trong Kaggle notebook hoặc terminal Linux của Kaggle, tại thư mục repo đã checkout đúng mốc. Mỗi lệnh dùng một `RUN_ID` riêng. Nếu dùng notebook hiện có chỉ nạp dataset (không checkout repo), hãy tạo phiên bản mới của Kaggle Dataset có thêm thư mục `benchmark/` từ `kaggle/benchmark`, rồi đặt biến đường dẫn như sau:

```bash
export BENCHMARK_DIR="$(dirname "$(find /kaggle/input -path '*/benchmark/run-read.sh' -print -quit)")"
export SCHEMA_FILE="$(find /kaggle/input -name schema.sql -print -quit)"
export SEED_FILE="$(find /kaggle/input -name seed.sql -print -quit)"
```

Trong chế độ dataset-only, gọi runner bằng `bash "$BENCHMARK_DIR/run-read.sh"` hoặc `bash "$BENCHMARK_DIR/run-checkout.sh"`; script và SQL đều đọc từ input, kết quả ghi vào `/kaggle/working`.

## 4. Build và chuẩn bị một mốc

```bash
git rev-parse HEAD
git status --short
java -version 2>&1
mysql --version
k6 version
lscpu
free -h
sha256sum src/main/resources/db/schema.sql src/main/resources/db/seed.sql

```

Notebook Kaggle clone repo từ GitHub theo `APP_COMMIT` và build bằng Maven Wrapper. Dùng schema của mốc đang đo, nhưng giữ seed nền và dữ liệu tổng hợp 6.000 món giống nhau giữa các mốc. Dataset input chứa thư mục benchmark từ `kaggle/benchmark/`. Bật Internet để Kaggle tải Maven dependencies. Trước mỗi lượt lưu `SELECT VERSION()`, `SHOW INDEX` và số dòng thực tế. MySQL được cài ở series 8.4 LTS.

## 5. Chạy một lượt đọc có thể lặp lại

Dùng runner để tự tạo thư mục artifact, ghi manifest môi trường, chạy warm-up, monitor CPU/RAM trong measurement, lưu raw k6/server log và nghỉ giữa lượt. Trên Kaggle Linux, từ thư mục repo:

```bash
chmod +x kaggle/benchmark/run-read.sh
export RUN_ID=base-foods-r1 ENDPOINT=foods OUT_ROOT=/kaggle/working/results/base
bash kaggle/benchmark/run-read.sh

export RUN_ID=base-food-detail-r1 ENDPOINT=food_detail
bash kaggle/benchmark/run-read.sh
```

Mặc định runner dùng 50 VU, warm-up 2 phút, đo 5 phút, nghỉ 2 phút và ghi vào `/kaggle/working/results/<RUN_ID>/`. Đổi RUN_ID mỗi lượt; chạy ba lượt mỗi endpoint, tuần tự. Có thể ghi đè VUS, WARMUP, DURATION, THINK_TIME, BASE_URL và OUT_ROOT qua environment variables.

Trên Kaggle, khai báo biến cho từng lượt:

```bash
export BASE_URL=http://127.0.0.1:8080
export VUS=50
export DURATION=5m
export THINK_TIME=0.1
export FOOD_ID=1
export RUN_ID=base-foods-r1
export OUT="/kaggle/working/results/$RUN_ID"
mkdir -p "$OUT"
```

Warm-up hai phút chạy riêng và không đưa vào số đo:

```bash
ENDPOINT=foods k6 run --quiet --vus "$VUS" --duration 2m \
  kaggle/benchmark/foods_read.js
```

Đo năm phút, giữ CSV từng sample, summary JSON và log:

```bash
ENDPOINT=foods k6 run --quiet --no-color --vus "$VUS" --duration "$DURATION" \
  --out csv="$OUT/k6.csv" --summary-export "$OUT/summary.json" \
  kaggle/benchmark/foods_read.js 2>&1 | tee "$OUT/k6.log"
```

Cho endpoint chi tiết, đổi `RUN_ID=base-food-detail-r1` và `ENDPOINT=food_detail`. Lặp đủ `r1`, `r2`, `r3` cho từng endpoint. Giữ đúng thứ tự command/setting; nghỉ 2 phút giữa các lượt. Không chạy notebook cell nào khác gây tải trong lúc đo.

Đo cache lạnh: restart backend, chờ health sẵn sàng, đặt `WARMUP_MODE=idle WARMUP=2m` rồi chạy runner; 2 phút này không gọi API menu. Đo cache ấm: restart backend và dùng mặc định `WARMUP_MODE=requests` để chạy cùng workload làm nóng cache 2 phút. Giữ MySQL chạy giữa hai trạng thái. Ở base/db chưa có app cache, ghi cache là `N/A`.

### CPU/RAM và log backend

Trước khi đo, ghi PID backend/MySQL và chạy monitor trong suốt warm-up + measurement:

```bash
apt-get update -qq && apt-get install -y -qq sysstat
dpkg-query -W sysstat
mkdir -p "$OUT"
pidstat -h -u -r -C java 1 > "$OUT/java-pidstat.txt" & echo $! > "$OUT/java-monitor.pid"
pidstat -h -u -r -C mysqld 1 > "$OUT/mysql-pidstat.txt" & echo $! > "$OUT/mysql-monitor.pid"
pidstat -h -u -r -C k6 1 > "$OUT/k6-pidstat.txt" & echo $! > "$OUT/k6-monitor.pid"
mpstat 1 > "$OUT/host-mpstat.txt" & echo $! > "$OUT/host-monitor.pid"
vmstat -w 1 > "$OUT/host-vmstat.txt" & echo $! > "$OUT/vmstat-monitor.pid"
```

Sau lượt đo, dừng các monitor bằng PID đã ghi, copy log Spring Boot thành `$OUT/server.log`, rồi lưu `environment.txt` gồm CPU/RAM Kaggle, JVM flags, MySQL variables liên quan, k6 version, commit và hash dữ liệu. Báo cáo CPU trung bình/đỉnh và RSS trung bình/đỉnh cho Java, MySQL, k6 và máy chủ trong cửa sổ 5 phút. Không tính warm-up vào thống kê đo.

## 6. EXPLAIN truy vấn thực đơn

Sau khi kết thúc các lượt trong notebook, đóng gói dữ liệu thô để tải/lưu cùng kết quả:

```bash
tar -czf /kaggle/working/phase2-results.tar.gz -C /kaggle/working results
```

Tại mỗi mốc DB, lưu output trước/sau của ba truy vấn trong file SQL. Thay giá trị minh họa bằng bind values đại diện:

1. Danh sách không lọc (`categoryId = NULL`).
2. Danh sách có lọc `categoryId = 1`.
3. Chi tiết món `id = 1`.
4. (Tham khảo) Search `q = 'pho'`, có và không category; tìm kiếm `%keyword%` có thể quét nhiều dòng.

Chạy trên MySQL:

```bash
mysql --host=127.0.0.1 --user="$DB_USERNAME" --password="$DB_PASSWORD" "$DB_NAME" \
  < kaggle/benchmark/explain-foods.sql \
  > "$OUT/explain-foods.txt" 2>&1
```

Ghi query thực tế từ JPA/Hibernate hoặc query tương đương, predicate/order, `type`/access, `rows`, `possible_keys`, `key`, `Extra`, số dòng thực tế của `EXPLAIN ANALYZE` (nếu dùng), và khác biệt với plan trước. Chỉ thêm/sửa index/query sau khi có plan + số liệu hỗ trợ; lưu DDL và kết quả sau thay đổi.

## 7. Checkout riêng và tính đúng giao dịch

Checkout không chạy đồng thời với bất kỳ workload đọc nào. Dùng database benchmark riêng, snapshot ban đầu bất biến, 50 tài khoản fixture (mỗi tài khoản có giỏ riêng) cùng đặt 1 đơn vị của một món có stock ban đầu 10. Trước **mỗi lượt** restore snapshot, xác minh stock=10, 50 giỏ còn 1 item, và không có order fixture từ lượt trước. Ghi hash SQL/fixture.

Tạo snapshot một lần sau khi chuẩn bị fixture; trước mỗi lượt nạp lại snapshot vào DB benchmark. Quy trình ở phần tiếp theo cũng kiểm tra fixture trước khi chạy.

Để tạo fixture nhất quán trên database benchmark riêng đã nạp schema và seed, chạy SQL tạo 50 customer/cart rồi tạo file đăng nhập JSON. Chỉ dùng lệnh SQL này trên DB thử nghiệm, không dùng DB có dữ liệu cần giữ:

```bash
mysql --host=127.0.0.1 --user="$DB_USERNAME" --password="$DB_PASSWORD" "$DB_NAME" < "$BENCHMARK_DIR/checkout-fixture.sql"
python3 "$BENCHMARK_DIR/make-checkout-users.py" /kaggle/working/checkout-customers.json
mkdir -p /kaggle/working/checkout-snapshot
mysqldump --single-transaction --user="$DB_USERNAME" --password="$DB_PASSWORD" "$DB_NAME" > /kaggle/working/checkout-snapshot/fixture.sql
```

Fixture JSON có đúng 50 customer, mỗi phần tử gồm email/password riêng cho một giỏ. Kịch bản đăng nhập trước scenario, rồi gửi một checkout mỗi VU. Không dùng chung customer/cart giữa VU.

```bash
export RUN_ID=base-checkout-r1
export OUT_ROOT=/kaggle/working/results/base
export OUT="$OUT_ROOT/$RUN_ID"
export CHECKOUT_USERS_FILE=/kaggle/working/checkout-customers.json
mkdir -p "$OUT"
bash "$BENCHMARK_DIR/run-checkout.sh"
mysql --host=127.0.0.1 --user="$DB_USERNAME" --password="$DB_PASSWORD" "$DB_NAME" < "$BENCHMARK_DIR/checkout-audit.sql" > "$OUT/checkout-audit.txt"
```

Lặp ba lần cho mỗi mốc, dùng snapshot restore trước mỗi lượt và nghỉ 2 phút. Giữ metric checkout_transaction_duration cùng http_req_duration{operation:checkout}; request đăng nhập được tag setup_login và không gộp với latency checkout. Tách 201 Created và 409 INSUFFICIENT_STOCK dự kiến khỏi lỗi hệ thống/transport. Tối thiểu kiểm tra sau lượt:

- Có đúng 10 đơn thành công và tổng quantity đặt thành công bằng 10; 40 request còn lại bị từ chối do thiếu hàng.
- Trước mỗi lượt tiếp theo, khôi phục snapshot bằng `mysql ... < /kaggle/working/checkout-snapshot/fixture.sql`; runner xác minh 50 customer/cart, một item mỗi cart và stock=10 trước khi gửi request. Chạy ba lượt/mốc, nghỉ 2 phút; ghi metric `checkout_transaction_duration` và `http_req_duration{operation:checkout}`. Audit SQL ghi số đơn, tồn kho, giỏ, snapshot, đơn trùng và order thiếu detail.
- Tồn kho cuối bằng 0 và không âm; không có hai order cho cùng một fixture customer.
- Mỗi order có `order_items` khớp giỏ lúc đặt và snapshot giá/tên đúng.
- Giỏ của order thành công đã rỗng; giỏ của request bị từ chối còn nguyên.
- Không có order/header/detail một phần do checkout lỗi.

Nếu fixture hoặc logic nghiệp vụ thay đổi, cập nhật kỳ vọng trước khi so sánh. Lưu p50/p95/p99, throughput, lỗi hạ tầng, số `201`/`409`, thời gian restore, và kết quả từng invariant. Restore lại database sau mỗi lượt để lượt tiếp theo bắt đầu cùng trạng thái.

### Lệnh cache lạnh/ấm

- **Lượt lạnh:** restart backend, chờ /actuator/health sẵn sàng, không gọi API foods, chờ 2 phút rồi chạy lệnh đo 5 phút ở mục 5.
- **Lượt ấm:** restart backend, chờ health, chạy cùng kịch bản đọc trong 2 phút để prime đúng route/key, rồi chạy lệnh đo 5 phút.
- Dùng RUN_ID riêng, ví dụ db-cache-foods-cold-r1 và db-cache-foods-warm-r1. Làm riêng cho từng endpoint. Giữ MySQL chạy trong cả hai trạng thái.
- Mốc base và db chưa có cache ứng dụng thì ghi N/A; không gọi warm-up DB là cache ứng dụng.
- Cả hai trạng thái dùng cùng dataset, 50 VU, pacing 100 ms và 5 phút đo. Lượt lạnh lưu riêng latency 60 giây đầu cùng số tổng 5 phút để thể hiện chi phí cache miss ban đầu.

### Kỳ vọng correctness cho checkout

Fixture mỗi lượt có 50 customer riêng, mỗi giỏ một đơn vị cùng món, stock đầu=10. Mục tiêu correctness là 10 checkout thành công và 40 request bị từ chối thiếu hàng, cùng các invariant ở mục 7. Nếu mốc base vi phạm (ví dụ oversell), ghi là kết quả baseline cần được xử lý ở mốc concurrency control; không loại lượt đó khỏi báo cáo.

## 8. Lưu thay đổi môi trường

Mỗi lượt tạo `environment.txt`/`manifest.json` ghi: timestamp UTC, Kaggle notebook/session, kernel image nếu có, commit, working tree, Java đầy đủ, MySQL đầy đủ, k6 đầy đủ, OS/kernel, vCPU, RAM, JVM flags, pool/thread limits, biến MySQL quan trọng, schema/data SHA-256, và thay đổi từ lượt trước. Nếu phiên Kaggle khác hoặc version/config drift, ghi nguyên nhân và đánh dấu so sánh là có sai khác.
