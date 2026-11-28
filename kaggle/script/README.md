# 📦 Cấu Trúc Kiểm Thử Tải ByteMe Trên Kaggle

Dự án đã được phân chia rõ ràng thành 2 thư mục:

```
kaggle/
├── dataset/             <--- Thư mục dùng để upload tạo Kaggle Dataset (không commit, tạo ở bước 0)
│   ├── application.jar  (Spring Boot Java 21 build artifact)
│   ├── schema.sql       (bản sao src/main/resources/db/schema.sql)
│   └── seed.sql         (bản sao src/main/resources/db/seed.sql)
│
└── script/              <--- Các kịch bản test & notebook
    ├── byteme_kaggle_benchmark.ipynb  (Notebook: cài MySQL/Java/k6, chạy server, chạy k6, vẽ biểu đồ)
    └── README.md                      (File hướng dẫn này)
```

---

## 🚀 Hướng Dẫn Sử Dụng Nhanh

### 0. Chuẩn bị thư mục dataset
Các file trong `kaggle/dataset/` không được commit. Build jar từ code hiện tại rồi copy cùng schema/seed:

```sh
./mvnw -DskipTests package
mkdir -p kaggle/dataset
cp target/application.jar src/main/resources/db/schema.sql src/main/resources/db/seed.sql kaggle/dataset/
# Benchmark A/B checkout (Pha 2): thêm runner, kịch bản k6 và migration
cp kaggle/script/run_checkout_ab.py kaggle/script/checkout_ab_k6.js \
   src/main/resources/db/migration/phase2-checkout-idempotency.sql kaggle/dataset/
```

> **Lưu ý:** schema đã được rút gọn cho phase 1 (bỏ cột `version`, CHECK, cột generated,
> view `order_totals` và các index tối ưu). Nếu đã có dataset `byteme-dataset` từ trước,
> phải build lại jar và **upload lại cả ba file** `application.jar`, `schema.sql`, `seed.sql`
> (Kaggle: mở dataset ➔ **New Version**) để jar và schema cùng phiên bản; jar cũ vẫn ánh xạ cột `version` nên lỗi với schema mới.

### 1. Upload Dataset lên Kaggle
1. Vào [Kaggle Datasets](https://www.kaggle.com/datasets) ➔ Nhấn **New Dataset**.
2. Đặt tên Dataset: `byteme-dataset`.
3. Kéo thả toàn bộ các file trong thư mục `kaggle/dataset` (hoặc nén thư mục `kaggle/dataset` lại rồi kéo thả lên).
4. Nhấn **Create**.

### 2. Tạo Notebook và Chạy
1. Vào Kaggle Notebooks ➔ Nhấn **New Notebook** (hoặc chọn **File ➔ Upload Notebook** và chọn file `kaggle/script/byteme_kaggle_benchmark.ipynb`).
2. Ở cột **Notebook Settings** (bên phải):
   * **Accelerator**: Chọn **None** (CPU để có 4 vCPUs và 30 GB RAM).
   * **Internet**: Bật **ON** (bắt buộc).
3. Nhấn **+ Add Input** ở góc trên bên phải ➔ Chọn tab **Your Datasets** ➔ Add dataset `byteme-dataset` vừa tạo.
4. Bấm **Run All** để chạy toàn bộ quá trình kiểm thử tải và xem biểu đồ kết quả.


---

## 🔀 Benchmark A/B checkout đồng thời (Pha 2)

Mục tiêu: chứng minh cơ chế kiểm soát đồng thời của Pha 2 loại bỏ oversell, đơn trùng và hoàn kho trùng. Lượt A và lượt B chạy trên **cùng một `application.jar`**, chỉ khác cờ:

| Lượt | `BYTEME_CHECKOUT_CONCURRENCY_CONTROL` | Hành vi |
| --- | --- | --- |
| A | `false` | Pha 1: đọc-rồi-ghi tồn kho, không khóa giỏ/đơn, bỏ qua Idempotency-Key |
| B | `true` (mặc định) | Trừ/hoàn kho nguyên tử theo foodId tăng dần, khóa giỏ theo khách, Idempotency-Key, hủy có điều kiện |

**Kịch bản (`checkout_ab_k6.js`):** 100 khách tương ứng 100 VU, tổng 2000 vòng. Mỗi vòng:

1. Thêm 2 món nóng vào giỏ (VU chẵn A→B, VU lẻ B→A, để lộ deadlock do thứ tự khóa).
2. Gửi **đồng thời 3 checkout** cho cùng giỏ: 2 request cùng Idempotency-Key (mô phỏng retry sau timeout) và 1 request key khác (mô phỏng bấm 2 lần).
3. Cứ 2 vòng thì gửi **2 DELETE đồng thời** cho đơn vừa tạo.

Mỗi món nóng có tồn kho 300, nhỏ hơn nhu cầu, để buộc tranh chấp tới khi hết hàng.

**Cách chạy:**

* **Kaggle:** chạy cell 6 cuối notebook. Kết quả nằm ở `/kaggle/working/checkout-ab/`.
* **Local (server do bạn tự chạy với cờ tương ứng):**

  ```sh
  BYTEME_CHECKOUT_CONCURRENCY_CONTROL=false docker compose up -d --build   # rồi chạy --runs A
  python3 kaggle/script/run_checkout_ab.py --runs A --no-server --base-url http://127.0.0.1:8080 \
      --mysql "docker compose exec -T mysql sh -c 'MYSQL_PWD=\"\$MYSQL_PASSWORD\" mysql -u\"\$MYSQL_USER\" \"\$MYSQL_DATABASE\"'"
  ```

  Sau đó chạy lại với `BYTEME_CHECKOUT_CONCURRENCY_CONTROL=true docker compose up -d` và `--runs B`. `compose.yaml` đã truyền cờ này vào backend, mặc định là `true`.

**Đầu ra:** `ab-report.md` (bảng so sánh A/B kèm kết luận ĐẠT/KHÔNG ĐẠT), `ab-report.json`, `k6-A.json`, `k6-B.json`, `server-*.log`. Bảng gồm: số request, số đơn, tồn kho đầu/cuối, oversell, đơn trùng, hoàn kho trùng, lệch tồn kho, số 409 CONCURRENT_UPDATE (deadlock/hết thời gian chờ khóa), số 5xx, checkout P50/P95/P99 và RPS. Sao chép `ab-report.md` vào `kaggle/results/phase2-checkout-ab/` để đưa vào báo cáo.
