# Chạy benchmark phase 2 trên Kaggle

Notebook [`byteme_kaggle_benchmark.ipynb`](byteme_kaggle_benchmark.ipynb) chạy toàn bộ tải bằng **k6 bên trong Kaggle CPU**. Máy local chỉ dùng để chuẩn bị và tải artifact về; không chạy benchmark local.

## Chuẩn bị trong giai đoạn phát triển

Notebook clone repo và build ứng dụng trên Kaggle theo `APP_COMMIT`. Các file `kaggle/benchmark/` được đưa vào Kaggle Dataset:

```bash
mkdir -p kaggle/dataset/benchmark
cp kaggle/benchmark/* kaggle/dataset/benchmark/
```

Sau khi đổi script, tạo version Kaggle Dataset mới. Dùng cùng một version Dataset cho mọi mốc. Sau khi nhóm merge xong, ghi lại SHA đầy đủ của `base`, `db`, `db-cache`, `db-cache-concurrency`; commit cho ba mốc sau có thể chưa tồn tại trong lúc phát triển.

## Chạy sau khi các mốc được merge

1. Mở notebook trên Kaggle, chọn Accelerator **None (CPU)** và bật Internet.
2. Gắn Kaggle Dataset chứa thư mục `benchmark/`.
3. Đặt `APP_COMMIT` và `MILESTONE` khớp nhau. Mốc `base` dùng SHA trong `BASE_COMMIT`; các mốc sau dùng SHA đã chốt sau merge.
4. Chạy Cells 1–5 tuần tự. Để so sánh trên cùng máy, giữ kernel Kaggle đang mở và không khởi động lại giữa các mốc. Lặp bước 3–4 theo thứ tự `base` → `db` → `db-cache` → `db-cache-concurrency`.
5. `RUN_LABEL` phải khác khi chạy lại một mốc, ví dụ `r1`, `r2`. Nhờ vậy lượt lỗi cũ được giữ lại và không bị ghi đè.
6. Tải `byteme-<milestone>-<run-label>-benchmark-results.tar.gz` từ Output của Kaggle. Giữ đủ raw data rồi mới tổng hợp báo cáo.

Cell 1 dừng backend cũ, tạo lại database tạm `starter`, nạp schema của commit đang đo, seed cố định từ commit nền và dữ liệu 6.000 món do `make-benchmark-foods.py` sinh. Không dùng notebook này với database có dữ liệu cần giữ. Nếu schema mới làm seed/fixture không tương thích, phải sửa fixture benchmark theo thay đổi đã merge và ghi lại sai khác trước khi đo.

## Cấu hình tải cố định

- Java 21, MySQL 8.4 LTS, k6 cài trong Kaggle. Notebook đặt server và database về `utf8mb4`/`utf8mb4_0900_as_ci`, transaction isolation `REPEATABLE-READ`, rồi kiểm tra các giá trị thực tế cùng `SELECT VERSION()` trước khi chạy.
- Mục tiêu Kaggle CPU là 4 vCPU / khoảng 30 GB RAM. Notebook lưu cấu hình thực tế từng lượt; không gộp số liệu nếu phần cứng thực tế khác.
- JVM `-Xms2g -Xmx6g`, HikariCP 50, Tomcat 200.
- Đọc: 50 VU, pacing 100 ms, warm-up 2 phút, đo 5 phút, cooldown 2 phút; mỗi endpoint ba lượt tuần tự.
- Endpoint: `GET /api/foods?categoryId=1` và `GET /api/foods/1`. Workload đọc không đăng nhập và không gọi BCrypt.
- Với mốc cache: cache lạnh và cache ấm được đo riêng; DB không restart giữa hai trạng thái.
- Checkout chạy riêng sau khi tất cả lượt đọc kết thúc; fixture được khôi phục trước từng lượt checkout.

Trước k6, notebook chạy EXPLAIN cho `FoodRepository` và `OrderRepository`, rồi đối chiếu API với MySQL: lọc đúng category, chỉ trả món `ACTIVE`, đúng thứ tự ID, món inactive trả 404 ở endpoint chi tiết. Raw correctness output được lưu cùng artifact.

## Artifact

Mỗi lượt lưu CSV k6, JSON summary, log, CPU/RAM tiến trình Java/MySQL/k6 và host, manifest môi trường, commit/hash schema/data và log backend. Mỗi mốc cũng lưu EXPLAIN và bằng chứng correctness; checkout lưu fixture preflight và audit giao dịch. Báo cáo trong repo vẫn ghi “chưa đo” cho đến khi bạn tải kết quả thật từ Kaggle.

---

## 🔀 Benchmark A/B checkout đồng thời (Pha 2)

Mục tiêu: chứng minh cơ chế kiểm soát đồng thời của Pha 2 loại bỏ oversell, đơn trùng và hoàn kho trùng. Lượt A và lượt B chạy trên **cùng một `application.jar`**, chỉ khác cờ:

| Lượt | `BYTEME_CHECKOUT_CONCURRENCY_CONTROL` | Hành vi |
| --- | --- | --- |
| A | `false` | Pha 1: đọc-rồi-ghi tồn kho, không khóa giỏ/đơn, bỏ qua Idempotency-Key |
| B | `true` (mặc định) | Trừ/hoàn kho nguyên tử theo foodId tăng dần, khóa giỏ theo khách, Idempotency-Key, hủy có điều kiện |

**Chuẩn bị thêm cho dataset khi chạy Cell 6 (A/B checkout):**

```sh
./mvnw -DskipTests package
mkdir -p kaggle/dataset
cp target/application.jar src/main/resources/db/schema.sql src/main/resources/db/seed.sql kaggle/dataset/
cp kaggle/script/run_checkout_ab.py kaggle/script/checkout_ab_k6.js \
   src/main/resources/db/migration/phase2-checkout-idempotency.sql kaggle/dataset/
```

**Kịch bản (`checkout_ab_k6.js`):** 100 khách tương ứng 100 VU, tổng 2000 vòng. Mỗi vòng:

1. Thêm 2 món nóng vào giỏ (VU chẵn A→B, VU lẻ B→A, để lộ deadlock do thứ tự khóa).
2. Gửi **đồng thời 3 checkout** cho cùng giỏ: 2 request cùng Idempotency-Key (mô phỏng retry sau timeout) và 1 request key khác (mô phỏng bấm 2 lần).
3. Cứ 2 vòng thì gửi **2 DELETE đồng thời** cho đơn vừa tạo.

Mỗi món nóng có tồn kho 300, nhỏ hơn nhu cầu, để buộc tranh chấp tới khi hết hàng.

**Cách chạy:**

* **Kaggle:** chạy Cell 6 cuối notebook. Kết quả nằm ở `/kaggle/working/checkout-ab/`.
* **Local (server do bạn tự chạy với cờ tương ứng):**

  ```sh
  BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false docker compose up -d --build   # rồi chạy --runs A
  python3 kaggle/script/run_checkout_ab.py --runs A --no-server --base-url http://127.0.0.1:8080 \
      --mysql "docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_PASSWORD\" mysql -u\"\$MYSQL_USER\" \"\$MYSQL_DATABASE\"'"
  ```

  Sau đó chạy lại với `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=true docker compose up -d` và `--runs B`. `compose.yaml` đã truyền cờ này vào backend, mặc định là `true`.

**Đầu ra:** `ab-report.md` (bảng so sánh A/B kèm kết luận ĐẠT/KHÔNG ĐẠT), `ab-report.json`, `k6-A.json`, `k6-B.json`, `server-*.log`. Bảng gồm: số request, số đơn, tồn kho đầu/cuối, oversell, đơn trùng, hoàn kho trùng, lệch tồn kho, số 409 CONCURRENT_UPDATE (deadlock/hết thời gian chờ khóa), số 5xx, checkout P50/P95/P99 và RPS. Sao chép `ab-report.md` vào `team/member-2-checkout/results/phase2-checkout-ab/` để đưa vào báo cáo.
