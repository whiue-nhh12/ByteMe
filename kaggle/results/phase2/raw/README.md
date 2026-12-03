# Raw benchmark artifacts

Chưa có raw data mới: lượt Kaggle theo kế hoạch chưa được chạy. Không tạo số liệu giả để lấp thư mục này.

Sau mỗi lần chạy, lưu artifacts theo cấu trúc:

```text
raw/<milestone>/<run-id>/
  k6.csv
  summary.json
  k6.log
  server.log
  java-pidstat.txt
  mysql-pidstat.txt
  k6-pidstat.txt
  host-mpstat.txt
  host-vmstat.txt
  fixture-preflight.txt     # checkout only
  checkout-audit.txt        # checkout only
  environment.txt
```

Ví dụ `raw/base/base-foods-r1/` và `raw/base/base-food-detail-r1/`. Giữ một thư mục riêng cho mỗi lượt; không ghi đè raw data.
