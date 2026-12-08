# Chạy benchmark Kaggle sau khi các mốc được merge

Quy trình dưới đây dùng để chạy lại các mốc benchmark sau khi nhóm chốt SHA nguồn. Kết quả các mốc `base`, `db` và `db-cache` đã có trong [`báo cáo phase 2`](../../kaggle/results/phase2/bao-cao-ket-qua.md); cặp Base–source cuối ở `RATE=30` vẫn chưa chạy.

## Trước khi chạy

1. Chốt SHA cho bốn phiên bản: `base`, `db`, `db-cache`, `db-cache-concurrency`. Không dùng nhánh di động; ghi SHA đầy đủ vào báo cáo.
2. Tạo một Kaggle Dataset mới từ toàn bộ thư mục `kaggle/benchmark/` hiện tại và gắn Dataset đó vào notebook. Bật Internet, chọn Accelerator `None`.
3. Mở notebook `kaggle/script/byteme_kaggle_benchmark.ipynb`. Chạy lần đầu với `APP_COMMIT = BASE_COMMIT`, `MILESTONE = 'base'`, `RUN_LABEL = 'r1'`.
4. Giữ nguyên kernel Kaggle đang hoạt động trong suốt bốn mốc. Với mỗi mốc tiếp theo, sửa `APP_COMMIT` thành SHA tương ứng, sửa `MILESTONE`, rồi chạy lại các cell 1–5 trong cùng kernel. Cell 1 dừng backend cũ, tạo lại DB tạm và sinh lại đúng cùng dataset.
5. Không sửa workload giữa các mốc. Nếu cần chạy lại sau một lượt lỗi, tăng `RUN_LABEL` (`r2`, `r3`, ...) để giữ nguyên artifact của lượt cũ.

## Cấu hình cố định

- Java 21, MySQL 8.4 LTS, k6 do notebook cài trên Kaggle. Notebook đặt InnoDB, `utf8mb4`/`utf8mb4_0900_as_ci`, `REPEATABLE-READ` và UTC; kiểm tra rồi lưu `SELECT VERSION()` cùng cấu hình thực tế trong manifest.
- Mục tiêu máy: Kaggle CPU, 4 vCPU / khoảng 30 GB RAM. Lưu cấu hình thực tế trong `environment.txt` mỗi lượt.
- JVM `-Xms2g -Xmx6g`, HikariCP 50, Tomcat 200. Database dùng `utf8mb4`/`utf8mb4_0900_as_ci`, múi giờ UTC.
- Dữ liệu: schema của commit đang đo, seed nghiệp vụ từ `BASE_COMMIT`, cộng dữ liệu món tổng cộng 6.000 dòng do `make-benchmark-foods.py` sinh.
- Đọc: 50 VU, `GET /api/foods?categoryId=1` hoặc `GET /api/foods/1`, warm-up 2 phút, đo 5 phút, nghỉ 2 phút, ba lượt mỗi endpoint.
- Checkout: chỉ bắt đầu sau khi các lượt đọc xong; notebook khôi phục cùng snapshot trước mỗi lượt.

## Lưu ý cho các mốc DB

Notebook lưu EXPLAIN cho `FoodRepository` và `OrderRepository` vào `results/explain/<milestone>/`. Trước khi đo, `validate-foods.py` so kết quả API với MySQL để kiểm tra lọc category, chỉ món `ACTIVE`, thứ tự tăng dần theo ID và endpoint chi tiết cho món inactive trả 404. Nếu schema mới làm seed nền hoặc fixture không tương thích, cần cập nhật fixture theo thay đổi đã merge trước khi đo; không được đổi dữ liệu âm thầm giữa các mốc.

## Artifact cần giữ

Tải file `byteme-<milestone>-<run-label>-benchmark-results.tar.gz` từ Output của Kaggle cho từng mốc. Giữ nguyên thư mục raw, cả những lượt lỗi. Sau đó mới tổng hợp p50/p95/p99, RPS, lỗi, CPU/RAM và correctness vào báo cáo phase 2.

## Việc còn phụ thuộc vào nhóm phát triển

- Cung cấp SHA cuối cùng cho ba mốc sau `base`.
- Xác nhận DDL/query của mốc `db` đã merge trước khi chọn commit đo.
- Nếu tên cột/schema checkout thay đổi, cập nhật benchmark fixture/audit để khớp schema đã merge, đồng thời giữ cùng số lượng và nội dung dữ liệu giữa các mốc.
