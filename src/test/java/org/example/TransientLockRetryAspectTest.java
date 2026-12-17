package org.example;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.example.common.BusinessException;
import org.example.common.ConcurrencyControl;
import org.example.platform.resilience.TransientLockRetryAspect;
import org.example.platform.resilience.TransientLockRetryConfig;
import org.example.service.TransientRetryProbeInnerService;
import org.example.service.TransientRetryProbeOuterService;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

class TransientLockRetryAspectTest {

    @Test
    void retriesTransientDeadlockInFreshTransactionsAndSucceedsOnThirdAttempt() {
        try (var ctx = context(new TransientLockRetryConfig(true, 3, 0, 0), ConcurrencyControl.ENABLED)) {
            var tx = ctx.getBean(CountingTransactionManager.class);
            var outer = ctx.getBean(TransientRetryProbeOuterService.class);
            var calls = new AtomicInteger();

            String result = outer.writeOperation(() -> {
                assertTrue(TransactionSynchronizationManager.isActualTransactionActive(),
                        "Phải chạy bên trong một transaction đang mở");
                int attempt = calls.incrementAndGet();
                if (attempt < 3) {
                    throw new CannotAcquireLockException("Deadlock found when trying to get lock (1213)");
                }
                return "COMMITTED_ON_3";
            });

            assertEquals("COMMITTED_ON_3", result);
            assertEquals(3, calls.get());
            assertEquals(3, tx.begins.get(), "Mỗi lần retry phải mở một transaction mới");
            assertEquals(2, tx.rollbacks.get(), "Hai lần deadlock đầu phải rollback xong trước khi retry");
            assertEquals(1, tx.commits.get(), "Lần thứ 3 thành công phải commit");
        }
    }

    @Test
    void rethrowsLockFailureAfterExhaustingMaxAttempts() {
        try (var ctx = context(new TransientLockRetryConfig(true, 3, 0, 0), ConcurrencyControl.ENABLED)) {
            var tx = ctx.getBean(CountingTransactionManager.class);
            var outer = ctx.getBean(TransientRetryProbeOuterService.class);
            var calls = new AtomicInteger();

            assertThrows(PessimisticLockingFailureException.class, () -> outer.writeOperation(() -> {
                calls.incrementAndGet();
                throw new PessimisticLockingFailureException("Lock wait timeout exceeded (1205)");
            }));

            assertEquals(3, calls.get());
            assertEquals(3, tx.begins.get());
            assertEquals(3, tx.rollbacks.get());
            assertEquals(0, tx.commits.get());
        }
    }

    @Test
    void businessExceptionsFailImmediatelyWithoutRetrying() {
        try (var ctx = context(new TransientLockRetryConfig(true, 3, 0, 0), ConcurrencyControl.ENABLED)) {
            var tx = ctx.getBean(CountingTransactionManager.class);
            var outer = ctx.getBean(TransientRetryProbeOuterService.class);
            var calls = new AtomicInteger();

            var error = assertThrows(BusinessException.class, () -> outer.writeOperation(() -> {
                calls.incrementAndGet();
                throw BusinessException.conflict("INSUFFICIENT_STOCK", "Không đủ tồn kho.");
            }));

            assertEquals("INSUFFICIENT_STOCK", error.code());
            assertEquals(1, calls.get(), "Lỗi nghiệp vụ tuyệt đối không được retry");
            assertEquals(1, tx.begins.get());
            assertEquals(1, tx.rollbacks.get());
            assertEquals(0, tx.commits.get());
        }
    }

    @Test
    void nestedServiceCallDoesNotMultiplyRetriesAndReadOnlyIsNotRetried() {
        try (var ctx = context(new TransientLockRetryConfig(true, 3, 0, 0), ConcurrencyControl.ENABLED)) {
            var tx = ctx.getBean(CountingTransactionManager.class);
            var outer = ctx.getBean(TransientRetryProbeOuterService.class);
            var innerCalls = new AtomicInteger();

            // Nếu bị retry chồng tầng sẽ gọi 3 x 3 = 9 lần; chống chồng tầng chỉ gọi đúng 3 lần.
            assertThrows(CannotAcquireLockException.class, () -> outer.delegateToInner(() -> {
                innerCalls.incrementAndGet();
                throw new CannotAcquireLockException("Inner deadlock");
            }));
            assertEquals(3, innerCalls.get(), "Chỉ transaction ngoài cùng được retry (không được 3x3=9)");
            assertEquals(3, tx.begins.get());
            assertEquals(3, tx.rollbacks.get());

            tx.reset();
            var readCalls = new AtomicInteger();
            assertThrows(CannotAcquireLockException.class, () -> outer.readOnlyOperation(() -> {
                readCalls.incrementAndGet();
                throw new CannotAcquireLockException("Read lock conflict");
            }));
            assertEquals(1, readCalls.get(), "Hàm @Transactional(readOnly = true) không bọc retry");
        }
    }

    @Test
    void disabledRetryFlagOrDisabledConcurrencyControlBypassesRetry() {
        IntFunction<Integer> runOnce = mode -> {
            var retryCfg = mode == 0
                    ? TransientLockRetryConfig.DISABLED
                    : new TransientLockRetryConfig(true, 3, 0, 0);
            var concurrency = mode == 0 ? ConcurrencyControl.ENABLED : ConcurrencyControl.DISABLED;
            try (var ctx = context(retryCfg, concurrency)) {
                var outer = ctx.getBean(TransientRetryProbeOuterService.class);
                var calls = new AtomicInteger();
                assertThrows(CannotAcquireLockException.class, () -> outer.writeOperation(() -> {
                    calls.incrementAndGet();
                    throw new CannotAcquireLockException("Deadlock");
                }));
                return calls.get();
            }
        };

        assertEquals(1, runOnce.apply(0), "Tắt cờ transient-retry.enabled phải chạy đúng 1 lần");
        assertEquals(1, runOnce.apply(1), "Tắt ConcurrencyControl (lượt A Pha 1) phải chạy đúng 1 lần");
    }

    @Test
    void configValidatesBoundsAndBackoffDoublesUpToCapWithBoundedJitter() {
        assertThrows(IllegalArgumentException.class, () -> new TransientLockRetryConfig(true, 0, 25, 100));
        assertThrows(IllegalArgumentException.class, () -> new TransientLockRetryConfig(true, 3, -1, 100));
        assertThrows(IllegalArgumentException.class, () -> new TransientLockRetryConfig(true, 3, 100, 50));

        var aspect = new TransientLockRetryAspect(TransientLockRetryConfig.DEFAULT, ConcurrencyControl.ENABLED);
        for (int i = 0; i < 30; i++) {
            long firstDelay = RetryDelayProbe.compute(aspect, 1);
            long secondDelay = RetryDelayProbe.compute(aspect, 2);
            long fourthDelay = RetryDelayProbe.compute(aspect, 4);
            assertTrue(firstDelay >= 25 && firstDelay <= 45, "Attempt 1: 25ms + jitter [0..20], thực tế=" + firstDelay);
            assertTrue(secondDelay >= 50 && secondDelay <= 70, "Attempt 2: 50ms + jitter [0..20], thực tế=" + secondDelay);
            assertTrue(fourthDelay >= 100 && fourthDelay <= 120, "Attempt 4 chạm trần 100ms + jitter [0..20], thực tế=" + fourthDelay);
        }
    }

    private static AnnotationConfigApplicationContext context(
            TransientLockRetryConfig retryConfig, ConcurrencyControl concurrencyControl) {
        var ctx = new AnnotationConfigApplicationContext();
        ctx.registerBean(TransientLockRetryConfig.class, () -> retryConfig);
        ctx.registerBean(ConcurrencyControl.class, () -> concurrencyControl);
        ctx.register(TestWiring.class);
        ctx.refresh();
        return ctx;
    }

    @Configuration
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    @EnableTransactionManagement
    static class TestWiring {
        @Bean
        CountingTransactionManager transactionManager() {
            return new CountingTransactionManager();
        }

        @Bean
        TransientLockRetryAspect transientLockRetryAspect(
                TransientLockRetryConfig config, ConcurrencyControl concurrencyControl) {
            return new TransientLockRetryAspect(config, concurrencyControl);
        }

        @Bean
        TransientRetryProbeInnerService innerService() {
            return new TransientRetryProbeInnerService();
        }

        @Bean
        TransientRetryProbeOuterService outerService(TransientRetryProbeInnerService inner) {
            return new TransientRetryProbeOuterService(inner);
        }
    }

    static class CountingTransactionManager extends AbstractPlatformTransactionManager {
        static final class TxObject {
            boolean active;
            boolean rollbackOnly;
        }

        private final ThreadLocal<TxObject> current = ThreadLocal.withInitial(TxObject::new);
        final AtomicInteger begins = new AtomicInteger();
        final AtomicInteger commits = new AtomicInteger();
        final AtomicInteger rollbacks = new AtomicInteger();

        @Override
        protected Object doGetTransaction() {
            return current.get();
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return ((TxObject) transaction).active;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            TxObject tx = (TxObject) transaction;
            tx.active = true;
            tx.rollbackOnly = false;
            begins.incrementAndGet();
        }

        @Override
        protected void doSetRollbackOnly(DefaultTransactionStatus status) {
            ((TxObject) status.getTransaction()).rollbackOnly = true;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits.incrementAndGet();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            rollbacks.incrementAndGet();
        }

        @Override
        protected void doCleanupAfterCompletion(Object transaction) {
            TxObject tx = (TxObject) transaction;
            tx.active = false;
            tx.rollbackOnly = false;
        }

        void reset() {
            begins.set(0);
            commits.set(0);
            rollbacks.set(0);
        }
    }

    // Helper gọi package-private computeDelayMs qua cùng package hoặc kiểm tra trực tiếp
    static final class RetryDelayProbe {
        static long compute(TransientLockRetryAspect aspect, int attempt) {
            try {
                var method = TransientLockRetryAspect.class.getDeclaredMethod("computeDelayMs", int.class);
                method.setAccessible(true);
                return (long) method.invoke(aspect, attempt);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }
}
