# Benchmark cache lạnh/ấm cho thực đơn ByteMe

Kịch bản k6 chạy ở [`menu-cache-k6.js`](menu-cache-k6.js). Nó chỉ gọi các API đọc công khai:

- `GET /api/foods` — cache key `all`.
- `GET /api/foods?categoryId=...` — một cache key cho mỗi danh mục.
- `GET /api/foods/{id}` — một cache key cho mỗi món ACTIVE.

Không gọi API ghi, không đổi giỏ/đơn/tồn kho, không cần JWT. Kịch bản đo thời gian HTTP tại client; nó không tự báo cache hit ratio nội bộ.

> **Cách dùng hiện tại:** để lấy code/seed trực tiếp từ GitHub và không upload code lên Kaggle Dataset, hãy làm theo mục **“Hướng dẫn chạy từ đầu trên Kaggle”** ở cuối file. Các bước upload Dataset và copy script bên dưới là quy trình cũ; bỏ qua hai bước đó khi dùng GitHub clone. Phần restart backend và các lệnh benchmark bên dưới vẫn dùng được sau khi đã cấu hình `DATASET_DIR` trỏ tới thư mục chứa JAR.

## Trước khi chạy trên Kaggle

1. Build JAR từ commit mới nhất đã có các thay đổi cache, rồi upload **New Version** của Kaggle Dataset. Dùng cùng `application.jar`, `schema.sql` và `seed.sql` trong toàn bộ lượt đo. Ghi lại commit SHA trong báo cáo.

   ```powershell
   .\mvnw.cmd -DskipTests package
   Copy-Item target/application.jar kaggle/dataset/application.jar -Force
   Copy-Item src/main/resources/db/schema.sql kaggle/dataset/schema.sql -Force
   Copy-Item src/main/resources/db/seed.sql kaggle/dataset/seed.sql -Force
   Copy-Item test-benchmark-lanh/menu-cache-k6.js kaggle/dataset/menu-cache-k6.js -Force
   ```

2. Chạy notebook Kaggle theo hướng dẫn hiện tại đến khi backend báo health `UP`. Notebook hiện gọi `GET /api/foods` khi kiểm tra server; request đó làm ấm cache key `all`. Vì vậy, **phải restart riêng backend sau cell kiểm tra health, trước lượt `MODE=cold`**. Không nạp lại schema/seed khi restart.
3. Dùng Kaggle CPU, cùng dataset/seed và một backend instance. Không chạy lượt benchmark khác đồng thời. Giữ nguyên `FOOD_IDS`, `CATEGORY_IDS`, stages và cấu hình JVM giữa các lượt so sánh.
4. Seed hiện tại có danh mục `1..6`; món ACTIVE có ID `1..11,13..18`. Food `12` INACTIVE nên bị loại khỏi danh sách mặc định. Nếu dataset khác seed này, truyền ID tương ứng qua biến môi trường.

## Copy script vào Kaggle

Thêm `menu-cache-k6.js` vào Kaggle Dataset ở bước upload phía trên. Trong notebook, sau khi đã có biến `DATASET_DIR`:

```python
from pathlib import Path
import shutil

K6_CACHE_SCRIPT = "/kaggle/working/menu-cache-k6.js"
shutil.copyfile(Path(DATASET_DIR) / "menu-cache-k6.js", K6_CACHE_SCRIPT)
```

## Restart backend để xóa cache local

Chạy cell này sau cell health của notebook. Nó chỉ dừng/khởi động lại JVM; MySQL và dữ liệu seed không bị đụng đến. Mỗi lần muốn lấy mẫu cold mới, chạy lại cell restart rồi chạy lệnh cold.

```python
import subprocess
import time
import requests

if server_proc.poll() is None:
    server_proc.terminate()
    try:
        server_proc.wait(timeout=30)
    except subprocess.TimeoutExpired:
        server_proc.kill()
        server_proc.wait(timeout=10)

log_file.close()
env["APP_CACHE_ENABLED"] = "true"
log_file = open("/kaggle/working/server-cache-benchmark.log", "a", buffering=1)
server_proc = subprocess.Popen(
    ["java", "-Xms2g", "-Xmx6g", "-jar", str(Path(DATASET_DIR) / "application.jar")],
    stdout=log_file,
    stderr=subprocess.STDOUT,
    env=env,
)

deadline = time.time() + 600
while time.time() < deadline:
    if server_proc.poll() is not None:
        raise RuntimeError("Backend đã thoát; xem /kaggle/working/server-cache-benchmark.log")
    try:
        response = requests.get("http://127.0.0.1:8080/actuator/health", timeout=2)
        if response.status_code == 200 and response.json().get("status") == "UP":
            print("Backend UP; Caffeine cache của process mới đang rỗng.")
            break
    except requests.RequestException:
        pass
    time.sleep(5)
else:
    raise TimeoutError("Backend chưa UP sau 600 giây; xem server-cache-benchmark.log")
```

## Lượt cold

`MODE=cold` dùng 24 VU, mỗi VU gọi đúng một cache key khác nhau: 1 key toàn bộ menu, 6 key danh mục và 17 key món. `setup()` chỉ gọi health, không chạm vào API thực đơn. Sau restart, các request này đều là lần đọc đầu tiên của key tương ứng. Chúng chạy đồng thời nhưng không tranh cùng một key.

```bash
MODE=cold BASE_URL=http://127.0.0.1:8080 \
  k6 run --summary-export /kaggle/working/cache-cold-1-summary.json \
  --out csv=/kaggle/working/cache-cold-1.csv \
  /kaggle/working/menu-cache-k6.js
```

Chạy trên Kaggle notebook bằng cách đặt lệnh shell trong cell `!`:

```python
!MODE=cold BASE_URL=http://127.0.0.1:8080 k6 run --summary-export /kaggle/working/cache-cold-1-summary.json --out csv=/kaggle/working/cache-cold-1.csv /kaggle/working/menu-cache-k6.js
```

Cold chỉ có 1 mẫu cho key `all`, 6 mẫu danh mục và 17 mẫu detail. Vì số mẫu cold nhỏ, hãy ghi rõ `N` và **không diễn giải p95/p99 cold như thống kê ổn định**. Nếu cần lặp cold, restart backend trước mỗi lượt và dùng hậu tố file khác.

## Lượt warm

Chạy ngay sau lượt cold trên **cùng process**, không restart. `setup()` đọc một lần từng key để chắc chắn tất cả key trong workload đã được nạp cache trước khi VU bắt đầu. Workload warm có cùng tập ID, phân phối 40% menu toàn bộ / 30% danh mục / 30% chi tiết, và ramp 50 → 200 → 500 VU trong tổng 3 phút. TTL cache là 5 phút nên giữ nguyên thời lượng này; nếu kéo dài quá TTL thì cache không còn hoàn toàn warm.

```python
!MODE=warm BASE_URL=http://127.0.0.1:8080 k6 run --summary-export /kaggle/working/cache-warm-1-summary.json --out csv=/kaggle/working/cache-warm-1.csv /kaggle/working/menu-cache-k6.js
```

Để lấy ba lượt độc lập, lặp theo thứ tự: restart backend → `MODE=cold` → `MODE=warm`. Đổi `-1` thành `-2`, `-3` cho tên file. Không restart giữa cold và warm trong cùng một cặp.

## Đối chứng không dùng cache (khuyến nghị)

Đối chứng giúp so sánh cùng workload khi Caffeine tắt. Restart backend với `APP_CACHE_ENABLED=false`; `setup()` của `MODE=uncached` vẫn đọc các key mục tiêu để làm nóng JVM/đường DB nhưng `NoOpCacheManager` không lưu cache. Chạy stages và ID giống lượt warm:

```python
env["APP_CACHE_ENABLED"] = "false"
# Dừng và khởi động lại server bằng cùng cell restart ở trên; bỏ dòng đặt APP_CACHE_ENABLED="true" trong cell đó.
```

Sau khi backend mới báo `UP`:

```python
!MODE=uncached BASE_URL=http://127.0.0.1:8080 k6 run --summary-export /kaggle/working/cache-disabled-1-summary.json --out csv=/kaggle/working/cache-disabled-1.csv /kaggle/working/menu-cache-k6.js
```

Đổi lại `APP_CACHE_ENABLED=true` và restart trước khi quay về đo cache. So sánh **warm với uncached** để đánh giá tác động cache dưới cùng tải; cold là phép đo riêng cho lần nạp key đầu tiên.

## Đọc kết quả và lưu báo cáo

- `cache_cold_*_ms`: thời gian từng request cold; số mẫu bằng số key của endpoint đó.
- `cache_warm_*_ms`: phân vị p50/p90/p95/p99 và max trong workload warm; ưu tiên đọc theo từng endpoint trong summary JSON/CSV.
- `cache_disabled_*_ms`: cùng phân phối endpoint khi cache tắt, nếu chạy đối chứng.
- `http_req_failed` phải dưới 1%; threshold `checks: rate==1` yêu cầu tất cả endpoint trả HTTP 200. Nếu threshold fail, lưu log và giải thích lỗi, không bỏ lượt đó.
- Ghi commit SHA, Kaggle CPU/runtime, Java/JAR, seed, stages/VU, cache flag, số request và các phân vị. Lưu cả summary JSON và CSV cùng báo cáo.

Script đo latency/throughput phía client, không đo trực tiếp hit/miss nội bộ. Actuator hiện chỉ expose health theo cấu hình mặc định và các endpoint còn lại cần JWT; không coi độ trễ là hit ratio. Nếu nhóm cần hit ratio, phải bật endpoint metrics có xác thực và ghi riêng kết quả đó.

## Script k6

Script chạy được nằm ở [`menu-cache-k6.js`](menu-cache-k6.js). Nội dung dùng đúng route và cache key của `FoodService`; không dùng search vì endpoint search không cache. `MODE=cold` kiểm tra các key độc lập một lần; `MODE=warm` và `MODE=uncached` dùng cùng workload để so sánh.
# Kaggle benchmark: clone GitHub and update seed

## Hướng dẫn chạy từ đầu trên Kaggle

Quy trình này lấy mã nguồn trực tiếp từ nhánh `tuan-duy` của GitHub, đồng bộ seed theo commit mới nhất, khởi tạo backend/database trên Kaggle rồi mới đo. Không cần tải source code lên Kaggle Dataset. Kaggle Notebook cần bật Internet để clone repo. Chọn CPU; benchmark API không cần GPU.

### 1. Tạo Kaggle Notebook và clone repo

Tạo Notebook mới tại Kaggle, bật **Settings → Internet**, rồi chạy cell:

```python
%cd /kaggle/working
!git clone --depth 1 --branch tuan-duy https://github.com/whiue-nhh12/ByteMe.git
%cd /kaggle/working/ByteMe
!git rev-parse --short HEAD
```

Ghi lại commit hash được in ra để gắn số liệu benchmark với đúng phiên bản code.

### 2. Đồng bộ seed mới nhất trên GitHub

Chạy cell Bash dưới đây trước khi khởi tạo database. Cell fetch nhánh mới nhất, ưu tiên file có tên `seed*.sql`; nếu không có thì tìm `data.sql`. Sau đó checkout đúng file seed từ commit mới nhất vào thư mục repo.

```bash
%%bash
set -euo pipefail

REPO="/kaggle/working/ByteMe"
BRANCH="tuan-duy"
cd "$REPO"
git fetch --quiet origin "$BRANCH"

mapfile -t seed_files < <(
  git ls-tree -r --name-only "origin/$BRANCH" |
  grep -Ei '(^|/)seed[^/]*\.sql$' || true
)

if [ "${#seed_files[@]}" -eq 0 ]; then
  mapfile -t seed_files < <(
    git ls-tree -r --name-only "origin/$BRANCH" |
    grep -Ei '(^|/)data\.sql$' || true
  )
fi

if [ "${#seed_files[@]}" -ne 1 ]; then
  echo "Không tìm thấy duy nhất một file seed. Các file SQL trong commit mới nhất:"
  git ls-tree -r --name-only "origin/$BRANCH" | grep -Ei '\.sql$' || true
  exit 1
fi

SEED_PATH="${seed_files[0]}"
git checkout "origin/$BRANCH" -- "$SEED_PATH"
echo "Seed đã đồng bộ: $SEED_PATH"
echo "Commit mới nhất: $(git rev-parse --short "origin/$BRANCH")"
```

Cell này chỉ cập nhật file SQL trong working tree; nó không sửa dữ liệu trong database đang chạy. Để benchmark bằng seed mới, hãy khởi tạo database sạch bằng seed vừa đồng bộ, theo đúng quy trình của dự án. Không nạp seed mới chồng lên database cũ nếu chưa biết script có idempotent hay không.

### 3. Khởi động database và backend

Đọc và làm theo các bước khởi tạo môi trường Kaggle trong [`kaggle/script/README.md`](../kaggle/script/README.md). Các bước đó dùng cho môi trường Notebook; Docker Desktop trên máy cá nhân không chạy bên trong Kaggle.

Nếu cần build artifact từ source đã clone, build sau khi đồng bộ nhánh mới nhất và làm theo hướng dẫn README. Chạy backend cùng database ngay trong phiên Kaggle, rồi đợi health endpoint trả trạng thái sẵn sàng trước khi đo. Đảm bảo URL backend trong script k6 trỏ đến backend của phiên Kaggle (mặc định script dùng `http://127.0.0.1:8080`).

Notebook mẫu có thể gọi `GET /api/foods` để kiểm tra API; request này cũng làm ấm key cache `all`. Vì vậy, trước lượt đo cache lạnh, hãy khởi động lại backend sau request kiểm tra đó. Không reset database giữa các lượt nếu việc reset làm thay đổi seed hoặc tồn kho.

### 4. Chạy các lượt benchmark

Vào thư mục repo và chạy lượt cache lạnh:

```python
%cd /kaggle/working/ByteMe
!k6 run --env MODE=cold --summary-export /kaggle/working/cold-summary.json --out csv=/kaggle/working/cold.csv test-benchmark-lanh/menu-cache-k6.js
```

Chạy lượt cache ấm:

```python
!k6 run --env MODE=warm --summary-export /kaggle/working/warm-summary.json --out csv=/kaggle/working/warm.csv test-benchmark-lanh/menu-cache-k6.js
```

`warm` tự gọi các key cần thiết trong giai đoạn setup để làm ấm cache, sau đó chạy tải mặc định khoảng 3 phút. Cache có TTL 5 phút; không để quá lâu giữa lúc làm ấm và bắt đầu đo. `cold` chủ yếu ghi nhận latency lần đầu cho từng key, số mẫu ít nên không dùng p95/p99 của lượt này như kết luận thống kê tải.

Để chạy đối chứng không cache, hãy dừng backend và khởi động lại với `APP_CACHE_ENABLED=false` theo cách cấu hình backend trong README. Sau khi health endpoint sẵn sàng, chạy:

```python
!k6 run --env MODE=uncached --summary-export /kaggle/working/uncached-summary.json --out csv=/kaggle/working/uncached.csv test-benchmark-lanh/menu-cache-k6.js
```

`APP_CACHE_ENABLED=false` là cấu hình của **backend**, không phải biến môi trường của tiến trình k6. Sau lượt đối chứng, bật lại cache và khởi động lại backend nếu tiếp tục dùng ứng dụng.

### 5. Lưu và báo cáo kết quả

Mỗi lượt tạo một JSON summary và một CSV trong `/kaggle/working`. Tải các file này từ mục Output của Notebook hoặc lưu chúng làm output của phiên. Ghi kèm commit hash, seed path/commit, chế độ (`cold`, `warm`, `uncached`), thời điểm chạy, cấu hình tải và trạng thái các threshold. So sánh latency của cùng endpoint giữa `warm` và `uncached`; không suy ra cache hit ratio nội bộ từ latency vì script chỉ đo thời gian phía client.

Khi tạo phiên Kaggle mới vào ngày khác, clone lại repo rồi chạy cell đồng bộ seed ở bước 2. Nếu muốn cập nhật code trong cùng phiên, chạy lại `git fetch` và đồng bộ file seed; nếu cập nhật các file ứng dụng, build lại và khởi động lại backend trước khi benchmark.
