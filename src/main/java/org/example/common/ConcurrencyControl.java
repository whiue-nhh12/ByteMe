package org.example.common;

/**
 * Bật/tắt cơ chế kiểm soát đồng thời của checkout/hủy đơn (Pha 2) để chạy benchmark A/B trên cùng một JAR.
 * <ul>
 *   <li>{@code enabled = true} (mặc định): trừ/hoàn kho nguyên tử có điều kiện theo foodId tăng dần, khóa hàng
 *   {@code users} cho giỏ/checkout, khóa hàng đơn khi chuyển trạng thái, Idempotency-Key.</li>
 *   <li>{@code enabled = false}: hành vi Pha 1 (lượt A) — đọc-rồi-ghi tồn kho qua entity, không khóa giỏ/đơn,
 *   bỏ qua Idempotency-Key. Chỉ dùng cho benchmark, không dùng khi vận hành.</li>
 * </ul>
 * Cấu hình: {@code byteme.checkout.concurrency-control} hoặc biến môi trường
 * {@code BYTEME_CHECKOUT_CONCURRENCY_CONTROL}.
 */
public record ConcurrencyControl(boolean enabled) {
    public static final ConcurrencyControl ENABLED = new ConcurrencyControl(true);
    public static final ConcurrencyControl DISABLED = new ConcurrencyControl(false);
}
