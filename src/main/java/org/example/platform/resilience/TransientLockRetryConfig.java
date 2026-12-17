package org.example.platform.resilience;

/**
 * Cấu hình và Feature Flag cho cơ chế thử lại phía server đối với lỗi tranh chấp khóa tạm thời
 * (deadlock / lock wait timeout của MySQL InnoDB).
 *
 * @param enabled          bật/tắt retry phía server (mặc định {@code true})
 * @param maxAttempts      tổng số lần thực thi tối đa, gồm 1 lần gốc và {@code maxAttempts - 1} lần thử lại (mặc định {@code 3})
 * @param initialBackoffMs thời gian chờ cơ sở trước lần thử lại đầu tiên tính bằng mili-giây (mặc định {@code 25})
 * @param maxBackoffMs     trần thời gian chờ cơ sở tối đa giữa các lần thử lại tính bằng mili-giây (mặc định {@code 100})
 */
public record TransientLockRetryConfig(
        boolean enabled,
        int maxAttempts,
        long initialBackoffMs,
        long maxBackoffMs) {

    public static final boolean DEFAULT_ENABLED = true;
    public static final int DEFAULT_MAX_ATTEMPTS = 3;
    public static final long DEFAULT_INITIAL_BACKOFF_MS = 25L;
    public static final long DEFAULT_MAX_BACKOFF_MS = 100L;

    public static final TransientLockRetryConfig DEFAULT = new TransientLockRetryConfig(
            DEFAULT_ENABLED, DEFAULT_MAX_ATTEMPTS, DEFAULT_INITIAL_BACKOFF_MS, DEFAULT_MAX_BACKOFF_MS);
    public static final TransientLockRetryConfig DISABLED = new TransientLockRetryConfig(false, 1, 0L, 0L);

    public TransientLockRetryConfig {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts phải >= 1");
        }
        if (initialBackoffMs < 0) {
            throw new IllegalArgumentException("initialBackoffMs phải >= 0");
        }
        if (maxBackoffMs < initialBackoffMs) {
            throw new IllegalArgumentException("maxBackoffMs phải >= initialBackoffMs");
        }
    }
}
