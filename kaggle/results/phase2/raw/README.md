# Raw benchmark artifacts

Raw Kaggle files chưa có trong repository. Báo cáo benchmark ghi các archive ở
các đường dẫn cục bộ sau:

- `base`: `byteme-base-r1-benchmark-results (1).tar.gz` —
  `D:\Download1\byteme-base-r1-benchmark-results (1)\results\`.
- `db`: `byteme-base-r1-benchmark-results (2).tar.gz` —
  `D:\Download1\byteme-base-r1-benchmark-results (2)\results\`.
- `db-cache`: `byteme-db-cache-r1-benchmark-results` —
  `D:\Download1\byteme-db-cache-r1-benchmark-results\results\`.

Chưa có đường dẫn chia sẻ chung được ghi trong repository. Ba lượt checkout của
`db` được báo cáo dưới `results/base/base-checkout-r1-r1..r3/`; dùng commit trong
`environment.txt` để nhận diện mốc, không dựa riêng vào tên thư mục.

Cặp Base–source cuối ở `RATE=30` chưa có raw artifacts. Với mỗi lượt, lưu riêng:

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
  environment.txt
```

Checkout cần thêm `fixture-preflight.txt` và `checkout-audit.txt`. Manifest ghi
SHA ứng dụng, cấu hình tải, Java/MySQL/k6, Kaggle CPU/RAM, dataset/schema/seed
hash, thời lượng và thời điểm chạy. Nếu lưu ngoài Git, ghi đường dẫn chia sẻ và
quyền truy cập.
