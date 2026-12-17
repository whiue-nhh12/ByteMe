package org.example.platform.resilience;

import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.example.common.ConcurrencyControl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Aspect thực hiện thử lại có giới hạn (Bounded Retry) đối với lỗi tranh chấp khóa tạm thời
 * ({@link PessimisticLockingFailureException}: deadlock 1213 hoặc lock wait timeout 1205).
 * <p>
 * Đặt {@link Order} cao hơn {@code TransactionInterceptor} (mặc định {@code Ordered.LOWEST_PRECEDENCE})
 * để luôn bọc bên ngoài ranh giới {@link Transactional}: mỗi lần thử lại mở một transaction mới
 * sau khi transaction gặp deadlock đã rollback hoàn toàn.
 */
@Aspect
@Order(TransientLockRetryAspect.ASPECT_ORDER)
public class TransientLockRetryAspect {

    public static final int ASPECT_ORDER = Ordered.HIGHEST_PRECEDENCE + 20;
    private static final long MAX_JITTER_MS = 20L;
    private static final Logger log = LoggerFactory.getLogger(TransientLockRetryAspect.class);

    private final TransientLockRetryConfig config;
    private final ConcurrencyControl concurrencyControl;

    public TransientLockRetryAspect(TransientLockRetryConfig config, ConcurrencyControl concurrencyControl) {
        this.config = Objects.requireNonNull(config, "config không được null");
        this.concurrencyControl = Objects.requireNonNull(concurrencyControl, "concurrencyControl không được null");
    }

    @Around("@annotation(transactional) && within(org.example.service..*)")
    public Object retryOnTransientLockFailure(ProceedingJoinPoint pjp, Transactional transactional) throws Throwable {
        if (shouldBypass(transactional)) {
            return pjp.proceed();
        }

        int maxAttempts = config.maxAttempts();
        for (int attempt = 1; ; attempt++) {
            try {
                return pjp.proceed();
            } catch (PessimisticLockingFailureException lockFailure) {
                if (attempt >= maxAttempts) {
                    throw lockFailure;
                }
                long delayMs = computeDelayMs(attempt);
                log.warn("Tranh chấp khóa tạm thời tại {} (lần {}/{}), chờ {} ms trước khi thử lại: {}",
                        pjp.getSignature().toShortString(),
                        attempt,
                        maxAttempts,
                        delayMs,
                        lockFailure.getMostSpecificCause().getMessage());
                sleepBeforeRetry(delayMs, lockFailure);
            }
        }
    }

    private boolean shouldBypass(Transactional transactional) {
        if (transactional.readOnly()) {
            return true;
        }
        if (!config.enabled() || !concurrencyControl.enabled() || config.maxAttempts() <= 1) {
            return true;
        }
        Propagation propagation = transactional.propagation();
        if (propagation != Propagation.REQUIRED && propagation != Propagation.REQUIRES_NEW) {
            return true;
        }
        // Chống retry chồng nhiều tầng khi một service gọi sang service khác trong cùng transaction cha.
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    long computeDelayMs(int attempt) {
        if (config.maxBackoffMs() <= 0) {
            return 0L;
        }
        int shift = Math.min(attempt - 1, 20);
        long scaled = config.initialBackoffMs() <= (Long.MAX_VALUE >> shift)
                ? (config.initialBackoffMs() << shift)
                : config.maxBackoffMs();
        long base = Math.min(config.maxBackoffMs(), scaled);
        long jitterBound = Math.min(MAX_JITTER_MS, config.maxBackoffMs());
        long jitter = jitterBound > 0 ? ThreadLocalRandom.current().nextLong(jitterBound + 1) : 0L;
        return base + jitter;
    }

    private static void sleepBeforeRetry(long delayMs, PessimisticLockingFailureException lockFailure) {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw lockFailure;
        }
    }
}
