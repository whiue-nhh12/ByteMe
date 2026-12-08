# Hướng dẫn nạp dữ liệu Database (ByteMe)

Khởi tạo schema và nạp dữ liệu mẫu vào MySQL `8.4.13` (local); benchmark Kaggle dùng MySQL 8.4 LTS và lưu patch version thực tế.

## 1. Thành phần dữ liệu

| Tệp / Script | Vai trò | Khi nào cần dùng |
|---|---|---|
| [`src/main/resources/db/schema.sql`](src/main/resources/db/schema.sql) | Tạo 7 bảng (`users`, `categories`, `foods`, `carts`, `cart_items`, `orders`, `order_items`) cùng khóa ngoại, check constraint và index. | Bắt buộc (chạy đầu tiên). |
| [`src/main/resources/db/seed.sql`](src/main/resources/db/seed.sql) | Nạp dữ liệu mẫu chuẩn: 8 users, 6 categories, 18 món (`id 1..18`), 5 giỏ hàng, 8 đơn hàng. | Bắt buộc cho dev và test chức năng. |
| [`kaggle/benchmark/make-benchmark-foods.py`](kaggle/benchmark/make-benchmark-foods.py) | Sinh SQL bổ sung bảng `foods` từ `id = 19` đến `6000` (5.399 món `ACTIVE`, chia đều 6 category). | Tùy chọn — chỉ dùng khi cần test tải / dữ liệu lớn. |
| [`kaggle/benchmark/checkout-fixture.sql`](kaggle/benchmark/checkout-fixture.sql) | Tạo thêm 50 tài khoản customer (`bench_checkout_01..50`) và 50 giỏ hàng để test checkout đồng thời. | Tùy chọn — chỉ dùng khi test concurrency checkout. |

> [!IMPORTANT]
> **Thứ tự nạp bắt buộc:** `schema.sql` → `seed.sql` → `make-benchmark-foods.py`.
> Không chạy `make-benchmark-foods.py` khi chưa nạp `seed.sql`, vì script này giả định 6 `categories` (`id 1..6`) và 18 món đầu (`id 1..18`) đã tồn tại; nếu thiếu sẽ gặp lỗi khóa ngoại `fk_foods_category`.

---

## 2. Cách 1: Dùng Docker Compose (Khuyên dùng)

Trong [`compose.yaml`](compose.yaml), container `mysql` đã tự động chạy `schema.sql` khi khởi tạo volume lần đầu.

### Bước 1: Khởi động MySQL
```bash
docker compose up -d mysql
```
Đợi container báo `healthy` (kiểm tra bằng `docker compose ps`).

### Bước 2: Nạp `seed.sql` (chạy 1 lần)
```bash
docker compose exec mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" < /opt/byteme/seed.sql'
```

### Bước 3 (Tùy chọn): Nạp thêm 6.000 món để test hiệu năng
Sinh file SQL tạm từ thư mục gốc repo rồi nạp vào container:

* **Linux / macOS (bash):**
  ```bash
  python3 kaggle/benchmark/make-benchmark-foods.py --output benchmark-foods.sql
  docker compose exec -T mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' < benchmark-foods.sql
  ```

* **Windows (PowerShell):**
  ```powershell
  python kaggle/benchmark/make-benchmark-foods.py --output benchmark-foods.sql
  Get-Content benchmark-foods.sql -Raw | docker compose exec -T mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"'
  ```

---

## 3. Cách 2: Dùng MySQL cài trực tiếp (không qua Docker Compose)

Đảm bảo MySQL 8.4 đã được cấu hình theo chuẩn trong [docs/database-design.md](docs/database-design.md). Tạo database mặc định `starter` với charset/collation chung và cấp quyền cho user trước khi nạp dữ liệu:

```sql
CREATE DATABASE starter CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;
```

Chạy các lệnh sau từ thư mục gốc repo:

* **Linux / macOS (bash):**
  ```bash
  # 1. Tạo bảng
  mysql -h 127.0.0.1 -u starter -p starter < src/main/resources/db/schema.sql

  # 2. Nạp dữ liệu nền
  mysql -h 127.0.0.1 -u starter -p starter < src/main/resources/db/seed.sql

  # 3. (Tùy chọn) Sinh và nạp 6.000 món
  python3 kaggle/benchmark/make-benchmark-foods.py --output benchmark-foods.sql
  mysql -h 127.0.0.1 -u starter -p starter < benchmark-foods.sql
  ```

* **Windows (PowerShell):**
  ```powershell
  # 1. Tạo bảng
  Get-Content src/main/resources/db/schema.sql -Raw | mysql -h 127.0.0.1 -u starter -p starter

  # 2. Nạp dữ liệu nền
  Get-Content src/main/resources/db/seed.sql -Raw | mysql -h 127.0.0.1 -u starter -p starter

  # 3. (Tùy chọn) Sinh và nạp 6.000 món
  python kaggle/benchmark/make-benchmark-foods.py --output benchmark-foods.sql
  Get-Content benchmark-foods.sql -Raw | mysql -h 127.0.0.1 -u starter -p starter
  ```

*(Mật khẩu mặc định trong `compose.yaml` cho user `starter` là `local-development-only`.)*

---

## 4. Kiểm tra nhanh sau khi nạp

```sql
SELECT COUNT(*) AS users FROM users;
SELECT COUNT(*) AS categories FROM categories;
SELECT COUNT(*) AS foods, SUM(status = 'ACTIVE') AS active_foods FROM foods;
SELECT COUNT(*) AS orders FROM orders;
```

* Nếu chỉ nạp `seed.sql`: `users = 8`, `categories = 6`, `foods = 18` (`active_foods = 17`), `orders = 8`.
* Nếu nạp thêm `benchmark-foods.sql`: `foods = 6000` (`active_foods = 5399`).

### Tài khoản thử nghiệm (từ `seed.sql`)
Mật khẩu chung cho tất cả tài khoản seed là **`ByteMeDemo!2026`**:
* **ADMIN:** `admin@byteme.example`
* **EMPLOYEE:** `huong.employee@byteme.example`, `nam.employee@byteme.example`
* **CUSTOMER:** `an.customer@byteme.example`, `binh.customer@byteme.example`

---

## 5. Lưu ý quan trọng

* **Không chỉnh sửa `seed.sql`:** Các integration test (`DatabaseDesignTests`, `OrderIntegrationTest`) kiểm tra chính xác số dòng trong `seed.sql`. Nếu thêm dữ liệu vào `seed.sql`, bộ test sẽ thất bại.
* **Không nạp `seed.sql` hoặc `benchmark-foods.sql` 2 lần:** Cả hai file dùng ID cố định và ràng buộc `UNIQUE`, chạy lần thứ 2 sẽ báo lỗi `Duplicate entry`.
* **Reset lại database sạch từ đầu (Docker Compose):**
  ```bash
  docker compose down -v
  docker compose up -d mysql
  ```
  Sau đó chạy lại từ Bước 2.
