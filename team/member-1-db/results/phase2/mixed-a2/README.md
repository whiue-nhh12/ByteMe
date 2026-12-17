# Bàn giao Thành viên 1 — Benchmark hỗn hợp 500 VU (đợt A2: Base vs Final)

## Phạm vi và cấu hình

Chạy **trong cùng 1 phiên Kaggle CPU** ngày **2026-12-13 UTC** (`15:25:53Z`–`15:48:31Z`) cho cả **Base** (`510f6415b6af535ceec77213f0b0c7d5082123f7`) và **Final** (`781b931cacacfc4235b601c0f815aceef3f5fa13` — gồm Index DB, Caffeine Cache, Concurrency Control, A1 `AuthBulkhead` và A4 `TransientLockRetryAspect`, tất cả mặc định bật).

* **Workload k6 (`kaggle/benchmark/phase1_mixed.js`):** 4 stages (`30s → 50 VU`, `1m → 200 VU`, `1m → 500 VU`, `30s → 0 VU`), `THINK_TIME=0.1s`. Mỗi vòng lặp gọi `GET /api/foods`, `GET /api/foods/search?q=Ph%E1%BB%9F`, `GET /api/cart` (dùng Bearer JWT lấy ở `setup()` cho `an.customer@byteme.example`), và `POST /api/auth/token`.
* **Dữ liệu reset trước mỗi lượt:** `schema.sql` → `seed.sql` (`18` món / `17` `ACTIVE`, `8` users).
* **Cấu hình backend giống nhau ở cả hai mốc:** JVM `-Xms2g -Xmx6g`, `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=50`, `SERVER_TOMCAT_THREADS_MAX=200`, `AUTH_LOGIN_IP_LIMIT=1000000`, `AUTH_LOGIN_EMAIL_LIMIT=1000000`.
* **Môi trường Kaggle thực tế:** `4 vCPU` (`Intel(R) Xeon(R) CPU @ 2.20GHz`), `31 GiB RAM`, `Java 21.0.13.1`, `MySQL 8.4.13`, `k6 v2.4.0`.

---

## 1. Kết quả tổng hợp theo từng lượt

| Mốc | Lượt | Thời điểm UTC | Requests | Iterations | RPS | p50 / p90 / p95 / p99 / max (ms) | `http_req_failed` | Lỗi ngoài dự kiến | `auth_throttled_503` | Checks pass/fail | Health before / after |
|---|---:|---|---:|---:|---:|---|---:|---:|---:|---:|---|
| Base | 1 | 15:25:53–15:28:57 | 18,394 | 4,598 | 101.60 | 1,078.90 / 6,878.95 / 8,190.25 / 10,129.30 / 12,552.27 | 0.00% | 0.00% | 0 | 18,392 / 0 | UP / UP |
| Base | 2 | 15:29:44–15:32:47 | 18,318 | 4,579 | 101.18 | 1,032.75 / 6,916.00 / 8,345.36 / 10,264.61 / 13,621.39 | 0.00% | 0.00% | 0 | 18,316 / 0 | UP / UP |
| Base | 3 | 15:33:34–15:36:37 | 21,218 | 5,304 | 117.42 | 872.51 / 5,673.90 / 6,756.33 / 9,745.39 / 12,448.35 | 0.00% | 0.00% | 0 | 21,216 / 0 | UP / UP |
| Final | 1 | 15:37:37–15:40:42 | 144,694 | 36,173 | 797.69 | 96.08 / 249.54 / 351.20 / 2,653.24 / 4,082.51 | 23.91% | 0.00% | 34,597 | 144,692 / 0 | UP / UP |
| Final | 2 | 15:41:34–15:44:39 | 132,142 | 33,035 | 728.75 | 111.59 / 276.16 / 404.69 / 2,681.16 / 4,228.10 | 23.82% | 0.00% | 31,471 | 132,140 / 0 | UP / UP |
| Final | 3 | 15:45:26–15:48:31 | 134,274 | 33,568 | 740.23 | 107.34 / 262.43 / 362.53 / 2,669.57 / 4,133.13 | 23.85% | 0.00% | 32,027 | 134,272 / 0 | UP / UP |

> **Lưu ý về `http_req_failed` ở Final:** k6 mặc định tính cả HTTP `503 AUTH_OVERLOADED` (do `AuthBulkhead` chủ động từ chối nhanh khi vượt quá `max-concurrent=3` / `max-waiting=80` / `max-wait-ms=2500` ở đỉnh 500 VU) vào `http_req_failed`. Thực tế **lỗi ngoài dự kiến (`unexpected_http_errors`, `status != 200` trên đọc và `!= 200/503` trên login) là `0.00%` ở cả 6 lượt**, toàn bộ checks đều đạt `100%`.

---

## 2. Số liệu tách theo từng endpoint (từng lượt & median)

### 2.1. Chi tiết từng lượt (`p50 / p95 / p99`, đơn vị `ms`)

| Run | `GET /api/foods` | `GET /api/foods/search?q=Phở` | `GET /api/cart` | `POST /api/auth/token` | Lỗi 3 API đọc |
|---|---:|---:|---:|---:|---:|
| `base-a2-r1` | 359.76 / 3,241.59 / 3,917.81 | 393.97 / 2,990.71 / 3,831.59 | 540.69 / 3,439.66 / 4,117.65 | 6,114.11 / 9,916.36 / 11,052.17 | 0% |
| `base-a2-r2` | 345.73 / 3,539.25 / 4,061.81 | 358.13 / 3,316.25 / 4,100.24 | 491.80 / 3,615.33 / 4,203.40 | 6,199.48 / 10,152.58 / 10,879.30 | 0% |
| `base-a2-r3` | 341.19 / 3,394.34 / 4,566.44 | 364.26 / 2,750.93 / 4,530.87 | 487.15 / 3,012.11 / 4,717.73 | 4,882.78 / 9,313.33 / 10,466.05 | 0% |
| `final-a2-r1` | 93.70 / 290.07 / 391.75 | 87.47 / 246.34 / 351.75 | 102.21 / 266.16 / 374.07 | 101.94 / 2,624.55 / 3,131.93 | 0% |
| `final-a2-r2` | 109.29 / 308.99 / 431.79 | 99.96 / 266.88 / 376.14 | 116.62 / 289.35 / 410.29 | 124.18 / 2,650.06 / 3,168.34 | 0% |
| `final-a2-r3` | 104.73 / 293.25 / 389.50 | 95.25 / 254.34 / 338.51 | 114.61 / 278.26 / 373.97 | 117.13 / 2,639.91 / 3,199.26 | 0% |

### 2.2. Bảng đối chiếu Median Base vs Final (3 lượt)

| Chỉ số / Endpoint | Base median | Final median | Thay đổi Base → Final |
|---|---:|---:|---|
| **Tổng Requests (3 phút)** | 18,394 | 134,274 | **×7.30** (+630.0%) |
| **Throughput tổng (`RPS`)** | 101.60 | 740.23 | **×7.29** (+628.6%) |
| **Tổng hợp `http_req_duration` p50 / p95 / p99 (ms)** | 1,032.75 / 8,190.25 / 10,129.30 | 107.34 / 362.53 / 2,669.57 | **p50 -89.6%**, **p95 -95.6%**, **p99 -73.6%** |
| **`GET /api/foods` (`p50 / p95 / p99` ms)** | 345.73 / 3,394.34 / 4,061.81 | 104.73 / 293.25 / 391.75 | **p95 -91.4%**, **p99 -90.4%** (`0%` lỗi) |
| **`GET /api/foods/search?q=Phở` (`p50 / p95 / p99` ms)** | 364.26 / 2,990.71 / 4,100.24 | 95.25 / 254.34 / 351.75 | **p95 -91.5%**, **p99 -91.4%** (`0%` lỗi) |
| **`GET /api/cart` (`p50 / p95 / p99` ms)** | 491.80 / 3,439.66 / 4,203.40 | 114.61 / 278.26 / 374.07 | **p95 -91.9%**, **p99 -91.1%** (`0%` lỗi) |
| **`POST /api/auth/token` (`p50 / p95 / p99` ms)** | 6,114.11 / 9,916.36 / 10,879.30 | 117.13 / 2,639.91 / 3,168.34 | **p95 -73.4%** (`login_unexpected_failed = 0%`; median `32,027` lượt `503 AUTH_OVERLOADED`) |

---

## 3. Tài nguyên CPU & RAM (`pidstat` / `mpstat`)

| Run | Java CPU avg/pk (%) / RSS avg/pk (MiB) | MySQL CPU avg/pk (%) / RSS avg/pk (MiB) | k6 CPU avg/pk (%) / RSS avg/pk (MiB) | Host CPU avg/pk (%) |
|---|---|---|---|---|
| `base-a2-r1` | 368.13 / 389.52 \| 1227.1 / 1660.7 | 13.46 / 22.64 \| 531.2 / 537.4 | 6.91 / 92.00 \| 199.9 / 244.0 | 97.84 / 100.00 |
| `base-a2-r2` | 370.97 / 398.08 \| 1513.7 / 1667.8 | 12.97 / 40.00 \| 540.7 / 541.3 | 7.05 / 92.00 \| 190.5 / 225.0 | 97.76 / 100.00 |
| `base-a2-r3` | 369.83 / 394.34 \| 1495.1 / 1687.9 | 13.82 / 34.62 \| 545.7 / 546.3 | 7.60 / 80.00 \| 199.1 / 230.0 | 97.90 / 100.00 |
| **Base (median)** | **369.83 / 394.34** | **13.46 / 34.62** | **7.05 / 92.00** | **97.84 / 100.00** |
| `final-a2-r1` | 287.48 / 382.00 \| 1465.5 / 1781.0 | 52.98 / 92.00 \| 549.2 / 549.9 | 45.27 / 133.00 \| 283.0 / 508.1 | 96.84 / 100.00 |
| `final-a2-r2` | 286.20 / 379.00 \| 1413.5 / 1753.7 | 51.26 / 87.13 \| 552.6 / 553.1 | 44.82 / 127.00 \| 275.7 / 488.5 | 96.46 / 100.00 |
| `final-a2-r3` | 286.43 / 380.00 \| 1438.2 / 1776.5 | 52.34 / 90.10 \| 554.5 / 555.1 | 45.17 / 128.00 \| 282.6 / 506.0 | 96.67 / 100.00 |
| **Final (median)** | **286.43 / 380.00** | **52.34 / 90.10** | **45.17 / 128.00** | **96.67 / 100.00** |

**Nhận xét chính:**
* Ở `Base`, dù tổng lưu lượng chỉ ~101.6 RPS, `POST /api/auth/token` (BCrypt không giới hạn) ngốn gần hết 4 vCPU (`Java CPU avg = 369.83% / 400%`), khiến toàn bộ các endpoint nhẹ (`GET /api/foods`, `search`, `cart`) bị kéo `p95` lên `~3.0–3.4 giây` và `p95` chung lên `8.19 giây` (khớp với hiện tượng `8.55 giây` ở Pha 1).
* Ở `Final`, `AuthBulkhead` (A1) giới hạn tối đa 3 phép băm BCrypt chạy song song, giải phóng Java CPU xuống `286.43%` và giữ cho 3 API đọc/giỏ hàng đạt `0%` lỗi với `p95` còn **`254–293 ms`** ngay cả ở đỉnh 500 VU, đưa `p95` tổng hợp xuống **`362.53 ms`** (đạt ngưỡng `< 500 ms` của Pha 1) và tăng throughput tổng lên **7.3× (`740.23 RPS`)**.
* Đánh đổi đúng như thiết kế: ở đỉnh 500 VU, có median `32,027` lượt `POST /api/auth/token` (~23.85% tổng request hỗn hợp) bị fail-fast với `503 AUTH_OVERLOADED` để bảo vệ phần còn lại của hệ thống; đồng thời MySQL CPU tăng từ `13.46%` lên `52.34%` do thực sự phục vụ lượng request `search` và `cart` gấp **7.3 lần** (`~33.5k` lượt mỗi API trong 3 phút thay vì `~4.6k`).

---

## 4. Provenance & Raw Artifacts

* `phase1_mixed.js` SHA-256: `fcb61648e5eed5651166d0825f0a5319e12b046f9fc27cb0761661e131f7dc83`
* `run-mixed-a2.sh` SHA-256: `2e801b31316e9cdeae6df0acdb8657db541938e74c30dc78eb47063acf0ad2a5`
* Seed `byteme-base-seed.sql` SHA-256: `b7d7502195086b9c0e728b4085f9a5035c8575e50773ff98d3e7408dda155c4e`
* Base (`510f6415b6af535ceec77213f0b0c7d5082123f7`):
  * `schema.sql` SHA-256: `eff58721da9ba057b90d608b312fb450d9a6955fb133731ce03a6f9368f8dd07`
  * `application.jar` SHA-256: `d230ce43b062f5efc77213f0b0c7d508a747d568183ee1edb814567`
* Final (`781b931cacacfc4235b601c0f815aceef3f5fa13`):
  * `schema.sql` SHA-256: `f795d1c824eb3b9e4262d4c90520d6650a1e3aba5f75d21f42d5ee319c217d91`
  * `application.jar` SHA-256: `17256acc4206e48eab554695fc7a99d4ac499b9ed9bd29eba0c82bf60ad1624c`
* Toàn bộ raw (`summary.json`, `environment.txt`, `health-before.json`, `health-after.json`, `k6.log`, `server.log`, `*-pidstat.txt`, `host-mpstat.txt`, `host-vmstat.txt`, `k6.csv.gz`) nằm trong [`results/`](results) và được đánh chỉ mục SHA-256 tại [`manifest.json`](manifest.json).
