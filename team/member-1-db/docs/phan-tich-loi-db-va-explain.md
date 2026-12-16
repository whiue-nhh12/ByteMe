# Phân tích và kết quả tối ưu truy vấn cơ sở dữ liệu

## Mục tiêu và phạm vi

Báo cáo phân tích các chi phí truy vấn được ghi nhận ở mốc nền và đánh giá những thay đổi đã triển khai tại mốc db. Phạm vi tập trung vào truy vấn foods và orders, cùng các chỉ mục và cách lấy dữ liệu liên quan. Các kết quả dưới đây phản ánh mốc db thuần, không bao gồm cache ứng dụng hay thay đổi xử lý đồng thời khi checkout.

Hai mốc so sánh là commit 510f641 (base) và f45d5b7 (db). Nhật ký thay đổi chi tiết nằm tại [nhat-ky-toi-uu-db-truy-vet.md](nhat-ky-toi-uu-db-truy-vet.md).

## Dữ liệu và phương pháp

- Cơ sở dữ liệu: MySQL 8.4.13.
- Dữ liệu menu: 6.000 món, trong đó 5.399 món ở trạng thái ACTIVE. Category 1 có 1.001 món: 901 ACTIVE và 100 INACTIVE.
- Benchmark đọc: 50 VU trên máy 4 vCPU, khoảng 31,35 GiB RAM. Mỗi endpoint được đo ba lượt; bảng dưới dùng median của ba lượt.
- Dữ liệu orders trong các file EXPLAIN có 8 dòng. Các plan này cho biết cách MySQL xử lý bộ dữ liệu mẫu, nhưng chưa đủ để đánh giá hiệu năng orders ở quy mô lớn.

Nguồn số liệu: [báo cáo benchmark](../results/phase2/bao-cao-ket-qua.md), [EXPLAIN base](../results/phase2/explain/base/), [EXPLAIN db](../results/phase2/explain/db/).

## Kết quả benchmark đọc

| Endpoint và chỉ số | Base | DB | Thay đổi |
|---|---:|---:|---:|
| GET /api/foods?categoryId=1 — p50 | 103,09 ms | 82,01 ms | giảm 20,4% |
| p95 | 150,68 ms | 125,10 ms | giảm 17,0% |
| RPS | 241,58 | 268,83 | tăng 11,3% |
| Java CPU trung bình | 188,4% | 165,1% | giảm 12,4% |
| MySQL CPU trung bình | 184,5% | 202,2% | tăng |
| Host CPU trung bình | 99,2% | 99,2% | không đổi |

Kết quả cho thấy endpoint danh sách món phản hồi nhanh hơn và xử lý được nhiều request hơn trong lượt đo. Tuy nhiên, Host CPU vẫn ở mức 99,2%, còn MySQL CPU tăng. Mỗi phản hồi vẫn chứa khoảng 901 món. Vì vậy, số liệu này thể hiện cải thiện của mốc db trong cấu hình benchmark, không chứng minh toàn hệ thống đã hết nghẽn.

## Tối ưu truy vấn foods

### Hoãn kiểm tra danh mục đến khi kết quả món rỗng

Ở base, khi có categoryId, FoodService kiểm tra danh mục bằng existsById trước khi truy vấn foods. Với category hợp lệ có món ACTIVE, hai lượt đọc cơ sở dữ liệu được thực hiện cho một request.

Ở mốc db, FoodService truy vấn foods trước. Nếu có kết quả thì trả danh sách ngay; nếu kết quả rỗng mới kiểm tra danh mục. Cách xử lý này dựa trên khóa ngoại từ foods.category_id đến categories.id: tìm được món thì danh mục tương ứng chắc chắn tồn tại. Khi không tìm được món, bước kiểm tra vẫn cần thiết để phân biệt danh mục không tồn tại với danh mục tồn tại nhưng không có món ACTIVE phù hợp.

Do đó, request có món phù hợp giảm từ hai lượt đọc xuống một, trong khi các trường hợp trả danh sách rỗng vẫn giữ được cách phân biệt lỗi và kết quả rỗng như trước.

Nguồn: [FoodService.java](../../../src/main/java/org/example/service/FoodService.java), [FoodRepository.java](../../../src/main/java/org/example/repository/FoodRepository.java).

### Thêm chỉ mục kết hợp cho category và trạng thái món

Truy vấn danh sách món của category 1 lọc đồng thời theo category_id và status. Ở base, chỉ mục fk_foods_category có category_id, nên MySQL xét 1.001 dòng của category rồi loại 100 dòng INACTIVE.

Mốc db bổ sung idx_foods_category_status(category_id, status). Với truy vấn này, MySQL đọc 901 dòng ACTIVE và trả về 901 dòng; plan không cần lọc thêm các món INACTIVE sau khi tìm theo category. Trong EXPLAIN ANALYZE, thời gian truy vấn ghi nhận giảm từ khoảng 3,3 ms xuống 3,17 ms.

Chỉ mục giảm số dòng ứng viên khoảng 100 dòng. Nó không làm giảm số món API phải trả, nên mức cải thiện của riêng truy vấn trong EXPLAIN tương đối nhỏ.

Nguồn: [EXPLAIN foods base](../results/phase2/explain/base/explain-foods.txt), [EXPLAIN foods db](../results/phase2/explain/db/explain-foods.txt), [schema.sql](../../../src/main/resources/db/schema.sql).

### Tách truy vấn theo điều kiện lọc và dùng DTO projection

Ở base, các truy vấn danh sách dùng điều kiện tùy chọn dạng categoryId null hoặc bằng category_id. Repository trả về Food entity; service sau đó chuyển từng entity thành FoodDto. Với danh sách 901 món, cách này tạo và theo dõi các entity mà endpoint chỉ dùng để đọc dữ liệu.

Ở mốc db, các nhánh có và không có category dùng truy vấn riêng. Repository tạo FoodDto trực tiếp bằng DTO projection, bao gồm cả truy vấn chi tiết và tìm kiếm. Nhờ đó, các truy vấn đọc không cần nạp Food entity trung gian vào PersistenceContext. Khi danh sách ID truyền vào findByIds rỗng, service trả map rỗng ngay mà không gửi truy vấn xuống cơ sở dữ liệu. Hợp đồng GET /api/foods được giữ nguyên: endpoint vẫn trả toàn bộ món ACTIVE theo id tăng dần.

Benchmark không đo riêng tác động của DTO projection hay việc tách truy vấn. Các thay đổi này được triển khai cùng những tối ưu foods khác; vì vậy, mức cải thiện HTTP trong bảng trên là kết quả tổng hợp, không thể quy hoàn toàn cho một thay đổi riêng lẻ.

Nguồn: [FoodRepository.java](../../../src/main/java/org/example/repository/FoodRepository.java), [FoodService.java](../../../src/main/java/org/example/service/FoodService.java), [báo cáo benchmark](../results/phase2/bao-cao-ket-qua.md).

## Tối ưu truy vấn orders

### Lấy trang đơn hàng theo hai bước để tránh N+1

Ở base, truy vấn phân trang lấy Order trước. Khi tạo OrderDto, việc đọc danh sách items kích hoạt truy vấn bổ sung cho từng đơn. Với trang 20 đơn, luồng này có thể phát sinh 22 câu SQL gồm truy vấn trang, truy vấn items cho từng đơn và truy vấn đếm; với trang 100 đơn, số lượng có thể lên đến 102.

Mốc db thay bằng hai bước: lấy ID của đúng trang trước, sau đó lấy các Order cùng items bằng một truy vấn fetch theo danh sách ID. Cách này giữ LIMIT/OFFSET ở bước lấy trang và không để số truy vấn lấy items tăng theo số đơn trong trang. Các thao tác đọc, hủy và cập nhật trạng thái một đơn cũng dùng truy vấn lấy Order cùng items.

Theo cấu trúc mã nguồn, một trang cần hai truy vấn lấy dữ liệu và tối đa thêm một truy vấn COUNT. Đây là suy luận từ luồng gọi repository; bộ dữ liệu EXPLAIN có 8 đơn và không phải benchmark tải orders.

Nguồn: [OrderRepository.java](../../../src/main/java/org/example/repository/OrderRepository.java), [OrderService.java](../../../src/main/java/org/example/service/OrderService.java).

### Bổ sung chỉ mục cho hàng đợi nhân viên và lịch sử khách hàng

Schema mốc db bổ sung hai chỉ mục:

| Chỉ mục | Truy vấn được hỗ trợ |
|---|---|
| idx_orders_status_created_id(status, created_at DESC, id DESC) | Lọc các đơn theo trạng thái cho hàng đợi nhân viên |
| idx_orders_user_created_id(user_id, created_at DESC, id DESC) | Lấy lịch sử của một khách theo thứ tự thời gian |

Với hàng đợi nhân viên, plan base quét toàn bảng orders. Plan db chuyển sang range scan bằng idx_orders_status_created_id. Plan vẫn cần filesort vì truy vấn lấy nhiều trạng thái; thứ tự created_at trong từng nhóm status không tạo thành một thứ tự thời gian chung giữa các nhóm.

Với lịch sử khách hàng, chỉ mục theo user_id và thời gian hỗ trợ trả đơn theo thứ tự yêu cầu mà không filesort trong plan được lưu. Mã nguồn mốc db cũng truyền statuses = null khi khách không lọc trạng thái, để repository dùng nhánh truy vấn không có điều kiện status.

Trong file EXPLAIN orders db, kế hoạch truy vấn lịch sử khách hàng vẫn chứa điều kiện IN với cả sáu trạng thái. Mã nguồn mốc db truyền statuses = null và chọn nhánh không có điều kiện này. Do đó, EXPLAIN đang lưu xác nhận chỉ mục idx_orders_user_created_id được chọn và truy vấn không cần filesort, nhưng chưa xác nhận predicate đã được bỏ trong câu SQL phát ra từ mã nguồn. Bộ dữ liệu orders trong EXPLAIN có 8 đơn, vì vậy kết quả này chưa cho phép kết luận về hiệu năng ở quy mô lớn.

Nguồn: [schema.sql](../../../src/main/resources/db/schema.sql), [EXPLAIN orders base](../results/phase2/explain/base/explain-orders.txt), [EXPLAIN orders db](../results/phase2/explain/db/explain-orders.txt), [OrderRepository.java](../../../src/main/java/org/example/repository/OrderRepository.java), [OrderService.java](../../../src/main/java/org/example/service/OrderService.java).

### Chỉ đếm tổng khi chưa thể suy ra từ nội dung trang

Ở base, service luôn gọi countMatching sau khi lấy trang. Mốc db bỏ truy vấn COUNT khi tổng số đơn có thể tính từ trang hiện tại: trang đầu chưa đầy hoặc trang sau có dữ liệu nhưng chưa đầy. Khi trang đầy hoặc trang sau rỗng, service vẫn gọi COUNT vì nội dung trang chưa đủ để xác định tổng.

Thay đổi này chỉ bỏ tối đa một truy vấn COUNT ở các trường hợp suy ra được tổng. Đây là tối ưu phụ, không phải nguyên nhân chính tạo ra kết quả benchmark foods.

Nguồn: [OrderService.java](../../../src/main/java/org/example/service/OrderService.java), [OrderServiceTest.java](../../../src/test/java/org/example/OrderServiceTest.java), [nhật ký thay đổi](nhat-ky-toi-uu-db-truy-vet.md).

## Kiểm thử và đánh giá

Nhật ký mốc db ghi nhận 91/91 bài kiểm thử đạt: 59 bài unit/web/architecture, 8 bài AuthIntegrationTest, 10 bài DatabaseDesignTests và 14 bài OrderIntegrationTest. Kết quả này xác nhận các kiểm thử trong phạm vi đã chạy; nó không thay thế benchmark hiệu năng trên dữ liệu orders lớn.

Tổng hợp kết quả tại mốc db:

- EXPLAIN foods ghi nhận số dòng cần xét cho category 1 giảm từ 1.001 xuống 901.
- Benchmark GET /api/foods?categoryId=1 ghi nhận p50 giảm 20,4%, p95 giảm 17,0% và RPS tăng 11,3%.
- Host CPU vẫn bão hòa trong benchmark, còn MySQL CPU trung bình tăng.
- Các thay đổi orders loại N+1 theo cấu trúc truy vấn và cải thiện cách MySQL truy cập dữ liệu trong plan mẫu; chưa có số đo tải orders đủ lớn để kết luận về hiệu năng ở quy mô lớn.

Kết quả trên thể hiện những thay đổi đã được ghi nhận tại mốc db và giới hạn của các phép đo hiện có. Chi tiết trước/sau theo từng tệp được trình bày trong [nhật ký triển khai tối ưu DB](nhat-ky-toi-uu-db-truy-vet.md).
