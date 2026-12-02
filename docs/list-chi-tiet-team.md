# Kế hoạch công việc Pha 2

ByteMe | Phân công nhiệm vụ, đầu ra và tiêu chí nghiệm thu cho nhóm ba thành viên

Tài liệu này thống nhất nhóm sẽ làm gì, ai chịu trách nhiệm, cần bàn giao những gì và dùng bằng chứng nào để xác nhận hoàn thành. Mục tiêu pha 2 là cải thiện hiệu năng đọc thực đơn và tăng độ tin cậy của checkout khi có tải đồng thời, đồng thời giữ kết quả đo có thể kiểm tra và tái lập.

# 1. Phạm vi và kết quả cần đạt

Nhóm thực hiện bốn nội dung: (1) đo baseline và tối ưu truy vấn/chỉ mục MySQL dựa trên EXPLAIN hoặc số đo; (2) cache Caffeine cho danh sách và chi tiết món; (3) bảo vệ checkout khỏi bán vượt tồn kho bằng cập nhật tồn kho an toàn trong transaction; (4) xử lý retry checkout và hủy đơn sao cho không tạo đơn trùng hoặc hoàn tồn kho nhiều lần.

Phạm vi benchmark được giới hạn ở một backend instance trên cấu hình Kaggle CPU thống nhất. Cache chỉ phục vụ API đọc thực đơn. Checkout luôn quyết định tồn kho từ dữ liệu giao dịch trong DB, không dùng dữ liệu tồn kho cache.

Không thêm Redis, message queue, hệ thống reservation có thời hạn hoặc thay đổi kiến trúc ngoài phạm vi nếu chưa được cả nhóm thống nhất. Không khẳng định hiệu năng tốt hơn nếu số đo không hỗ trợ.

# 2. Quy ước nghiệp vụ phải thống nhất trước khi code

- Tồn kho: chỉ chấp nhận checkout khi món đang bán và số lượng còn đủ. Việc trừ kho, tạo Order, OrderItem và lưu kết quả checkout phải nhất quán trong transaction. Checkout thất bại không để lại đơn dang dở hoặc trừ kho một phần.

- Idempotency checkout: mỗi ý định đặt hàng có một idempotency key ổn định qua các lần retry. Cùng key và cùng nội dung yêu cầu chỉ xử lý một lần; lần gửi lại nhận cùng kết quả nghiệp vụ đã ghi nhận. Cùng key nhưng nội dung khác phải bị từ chối rõ ràng. Ràng buộc duy nhất ở nơi lưu key phải xử lý được hai request cùng key đến đồng thời.

- Hủy đơn: chỉ chuyển trạng thái đơn còn hiệu lực sang đã hủy bằng thao tác có điều kiện. Chỉ hoàn tồn kho nếu chính request đó chuyển trạng thái thành công. Hủy lặp không cộng tồn kho lần nữa; retry sau timeout trả kết quả nhất quán với trạng thái đã lưu.

- Cache: khi admin tạo, sửa hoặc ẩn món, cache liên quan phải được xóa/làm mới. TTL là giới hạn dự phòng, không thay cho invalidation. Cache không được làm nguồn quyết định chấp nhận checkout.

Trong tuần 1, cả nhóm chốt hợp đồng API cho key, mã trạng thái/lỗi, cách biểu diễn payload khác nhau và phản hồi khi retry hủy đơn. Ghi các quyết định này vào README hoặc tài liệu thiết kế ngắn trước khi triển khai.

# 3. Phân công và đầu ra theo thành viên

## Thành viên 1 | Baseline, tối ưu DB và điều phối benchmark

### Nhiệm vụ

- Cố định commit base, phiên bản Java/MySQL, cấu hình Kaggle CPU, cấu hình backend/DB, dữ liệu, kịch bản k6, số virtual users, thời lượng và warm-up. Ghi rõ mọi thay đổi môi trường giữa các lượt.

- Chạy tối thiểu ba lượt baseline cho GET /api/foods và GET /api/foods/{id}. Lưu dữ liệu thô và ghi p50, p95, p99, throughput, tỷ lệ lỗi, CPU và RAM cho từng lượt.

- Dùng EXPLAIN để rà soát truy vấn thực đơn. Ghi SQL/JPA liên quan, điều kiện lọc/sắp xếp, số dòng ước tính, kiểu truy cập, chỉ mục được dùng và điểm nghẽn quan sát được. Chỉ sửa truy vấn/thêm chỉ mục khi có bằng chứng.

- Điều phối benchmark tuần tự theo các mốc: base; DB; DB + cache; DB + cache + concurrency control. Giữ workload đọc, dữ liệu, thời lượng và máy giống nhau; đo riêng cache lạnh và cache ấm.

- Chạy benchmark checkout riêng, không chạy đồng thời với benchmark đọc. Trước mỗi lượt phải khôi phục dữ liệu ban đầu. Báo cáo riêng độ trễ/throughput và correctness giao dịch.

### Đầu ra cần bàn giao

- Tệp cấu hình và lệnh chạy benchmark có thể tái sử dụng; dữ liệu/log thô của từng lượt; bảng tổng hợp số liệu; bằng chứng EXPLAIN trước/sau; danh sách thay đổi DB; ghi chú sai khác môi trường và giải thích kết quả.

### Hoàn thành khi

- Một thành viên khác có thể làm theo hướng dẫn để chạy lại workload; các mốc có cấu hình so sánh công bằng; kết quả có đủ số liệu và không che giấu lượt lỗi hoặc kết quả bất lợi.

## Thành viên 2 | Checkout đồng thời, idempotency và hủy đơn

### Nhiệm vụ

- Đọc luồng hiện tại trong OrderService, FoodService, FoodRepository và entity liên quan. Vẽ hoặc mô tả ngắn các bước đọc giỏ, kiểm tra/trừ kho, tạo Order/OrderItem, xóa giỏ và hủy đơn; chỉ rõ transaction đang bao phủ phần nào.

- Triển khai cập nhật tồn kho nguyên tử có điều kiện hoặc cơ chế tương đương đã được nhóm duyệt. Điều kiện phải xác nhận món đang bán và tồn kho đủ; kiểm tra số dòng cập nhật. Đảm bảo thiếu hàng/lỗi lưu đơn thì rollback toàn bộ.

- Triển khai idempotency key checkout. Lưu key và kết quả xử lý theo cách có ràng buộc duy nhất; xử lý an toàn khi hai request cùng key đến đồng thời. Cùng key/cùng payload trả kết quả đã ghi nhận; cùng key/khác payload trả lỗi nghiệp vụ rõ ràng.

- Triển khai hủy đơn bằng chuyển trạng thái có điều kiện. Hoàn tồn kho chỉ khi đơn thực sự chuyển từ trạng thái còn hiệu lực sang đã hủy. Nếu request bị retry hoặc hủy đồng thời, không được hoàn kho lần thứ hai.

- Phối hợp với thành viên 3 tạo ca tranh món cuối, retry cùng key, cùng key khác payload, hủy lặp, timeout sau khi server đã xử lý, checkout/hủy đồng thời và lỗi giữa transaction. Ghi nhận conflict, deadlock hoặc timeout.

- Kiểm tra ảnh hưởng của câu lệnh update trực tiếp tới ORM/persistence context. Sau cập nhật, đọc lại dữ liệu phải phản ánh tồn kho/trạng thái mới; không để entity cũ ghi đè dữ liệu đúng.

### Đầu ra cần bàn giao

- Mô tả luồng và cơ chế đã chọn; thay đổi mã và schema/migration nếu có; quy tắc key và chuyển trạng thái; danh sách ca kiểm tra cùng kết quả; số request, số đơn, tồn kho đầu/cuối, oversell, đơn trùng, lần hoàn kho trùng, conflict/deadlock và độ trễ/throughput checkout.

### Hoàn thành khi

- Không bán vượt kho; tồn kho không âm; một key không tạo hai đơn; key dùng lại với payload khác bị từ chối; hủy lặp không hoàn kho lần nữa; lỗi trong checkout rollback đầy đủ; kết quả retry nhất quán.

## Thành viên 3 | Cache Caffeine, kiểm thử tích hợp và kiểm thử lỗi

### Nhiệm vụ

- Thiết kế cache cho GET /api/foods và GET /api/foods/{id}; xác định key, dữ liệu cache, TTL, giới hạn số entry và cấu hình bật/tắt để benchmark. Giữ phạm vi phù hợp với một backend instance.

- Triển khai cache Caffeine và invalidation khi admin tạo, sửa hoặc ẩn món. Kiểm tra phản hồi ngay sau thao tác admin và các tổ hợp category/food ID liên quan.

- Xây dựng bộ kiểm tra tích hợp cho checkout/hủy đơn: tranh chấp tồn kho, cùng idempotency key, cùng key khác payload, retry sau timeout, hủy lặp, checkout đua với hủy, rollback và lỗi giao dịch.

- Xác nhận checkout không đọc tồn kho từ cache. Phối hợp thành viên 2 kiểm tra transaction và kết quả sau khi đọc lại DB; phối hợp thành viên 1 chạy benchmark cache lạnh/ấm.

### Đầu ra cần bàn giao

- Cấu hình và mã cache; danh sách key/TTL/invalidation; hướng dẫn bật/tắt; bộ ca kiểm thử và kết quả; log lỗi; xác nhận cache không trả dữ liệu cũ sau thay đổi admin và không tác động quyết định tồn kho.

### Hoàn thành khi

- Các ca cache và giao dịch chạy được theo hướng dẫn; cache invalidation đúng; ca cạnh tranh đáp ứng tiêu chí nghiệp vụ; lỗi được ghi rõ để nhóm xử lý thay vì bị bỏ qua.

# 4. Lịch làm việc ba tuần

## Tuần 1 | Khảo sát, baseline và chốt thiết kế

- Thành viên 1: khóa cấu hình, dữ liệu và workload; chạy baseline ít nhất ba lượt; phân tích EXPLAIN.

- Thành viên 2: lần theo luồng checkout/hủy hiện tại; đề xuất cơ chế tồn kho, key và chuyển trạng thái; chốt transaction và API lỗi với nhóm.

- Thành viên 3: chốt cache/invalidation; chuẩn bị ma trận ca kiểm thử đồng thời và retry.

- Cuối tuần: nhóm duyệt thiết kế, file sẽ sửa, hợp đồng key, trạng thái đơn, tiêu chí đo và cách khôi phục dữ liệu. Không bắt đầu tích hợp các giải pháp chưa thống nhất.

## Tuần 2 | Triển khai và tích hợp từng phần

- Tích hợp theo thứ tự: tối ưu DB và đo riêng; checkout an toàn cùng idempotency/hủy đơn; cache Caffeine và invalidation. Báo trước khi sửa file dùng chung như FoodRepository hoặc FoodService.

- Mỗi thay đổi đi qua review diff, kiểm tra liên quan và kiểm tra tích hợp trước khi merge. Giải quyết xung đột nhánh sau khi thay đổi trước đã merge; không benchmark trên nhiều workload cùng lúc.

- Cuối tuần: phải có các mốc base, DB, DB + cache, DB + cache + concurrency control; hoàn tất các ca giao dịch cốt lõi. Nếu ca giao dịch chưa ổn định, ưu tiên correctness và giới hạn tối ưu phụ.

## Tuần 3 | Kiểm chứng, benchmark và báo cáo

- Chạy tuần tự benchmark đọc trên bốn mốc đã thống nhất; đo cache lạnh/ấm. Chạy riêng benchmark checkout đồng thời và ma trận retry/hủy. Khôi phục cùng dữ liệu trước mỗi lượt.

- Thành viên 1 tổng hợp hiệu năng đọc và tài nguyên; thành viên 2 tổng hợp kết quả giao dịch; thành viên 3 tổng hợp cache và kiểm thử tích hợp. Cả nhóm rà soát tính tái lập, giới hạn kết quả và tài liệu hướng dẫn.

# 5. Ma trận ca kiểm tra bắt buộc

- Cạnh tranh tồn kho: tồn kho ban đầu là 1, nhiều request cùng đặt một món. Kết quả: tối đa một đơn thành công, tồn kho cuối bằng 0, không có oversell.

- Checkout retry: gửi lặp cùng key/cùng payload, kể cả khi hai request đến đồng thời. Kết quả: tối đa một đơn; các lần retry nhận kết quả nhất quán.

- Key bị dùng lại sai: gửi cùng key với payload khác. Kết quả: request sau bị từ chối rõ ràng; đơn và tồn kho không bị thay đổi thêm.

- Timeout không rõ kết quả: server đã commit nhưng client timeout rồi gửi lại cùng key. Kết quả: không tạo đơn thứ hai; client nhận lại kết quả đã xử lý.

- Hủy lặp: hủy cùng một đơn nhiều lần hoặc retry sau timeout. Kết quả: đơn chỉ chuyển trạng thái một lần và tồn kho chỉ được hoàn một lần.

- Checkout/hủy đồng thời: chạy hai luồng tranh cùng đơn/tồn kho. Kết quả cuối phù hợp một thứ tự giao dịch hợp lệ; không âm kho, không hoàn kho hai lần, không có dữ liệu dở dang.

- Rollback: gây lỗi sau bước cập nhật tồn kho hoặc khi lưu đơn. Kết quả: transaction rollback đầy đủ, không còn đơn một phần và tồn kho không bị lệch.

- Cache invalidation: admin tạo/sửa/ẩn món rồi đọc lại danh sách và chi tiết. Kết quả: API phản ánh dữ liệu mới ngay theo quy tắc đã chọn; cache không quyết định tồn kho checkout.

# 6. Tiêu chí nghiệm thu và báo cáo

- Hiệu năng đọc: báo cáo từng lượt và giá trị tổng hợp p50/p95/p99, throughput, tỷ lệ lỗi, CPU/RAM; tách cache lạnh và cache ấm; nêu cấu hình, dữ liệu và workload.

- Checkout: báo cáo tải đầu vào, số request thành công/thất bại, số đơn, tồn kho đầu/cuối, oversell, đơn trùng, hoàn kho trùng, conflict/deadlock, p95 và throughput. Các giá trị oversell, đơn trùng do cùng key và hoàn kho trùng phải bằng 0.

- Tính toàn vẹn: mọi checkout thất bại phải rollback đúng; mọi retry phải có kết quả nhất quán; hủy lặp không làm thay đổi tồn kho ngoài lần hoàn hợp lệ.

- Tái lập: lưu commit, cấu hình máy, dữ liệu, lệnh chạy, tham số tải, log gốc và hướng dẫn khôi phục dữ liệu. Chạy benchmark tuần tự trên cùng cấu hình; giải thích lượt bất thường.

# 7. Quy tắc phối hợp và dùng AI có kiểm soát

- Mỗi thay đổi có một người chịu trách nhiệm, nêu file dự kiến sửa, mục tiêu và tiêu chí chấp nhận. Tránh hai người sửa cùng lúc một file dùng chung; báo nhóm trước khi bắt đầu và rebase sau khi thay đổi trước được tích hợp.

- Khi dùng AI, giao từng thay đổi nhỏ với phạm vi file rõ ràng. Người phụ trách đọc toàn bộ diff, đặc biệt kiểm tra transaction, ràng buộc duy nhất, rollback, trạng thái đơn và cache invalidation. Không merge chỉ vì build thành công.

- Lưu bằng chứng kiểm tra cùng thay đổi: lệnh chạy, log hoặc kết quả. Nếu phát hiện sai khác giữa yêu cầu và hành vi hiện tại, ghi lại và thống nhất cách xử lý; không tự mở rộng phạm vi.

# 8. Gói bàn giao cuối pha

- Mã nguồn và migration đã review; tài liệu thiết kế ngắn cho checkout/idempotency/hủy đơn; cấu hình cache; kịch bản và log benchmark; bảng số liệu trước/sau; kết quả ma trận kiểm thử; hướng dẫn tái lập; danh sách giới hạn còn lại.

Quy tắc cuối: chỉ kết luận cải thiện khi số liệu và kiểm tra nghiệp vụ cùng ủng hộ. Nếu có đánh đổi giữa throughput và correctness, correctness giao dịch là điều kiện bắt buộc; nhóm báo cáo trung thực phần hiệu năng đạt được.
