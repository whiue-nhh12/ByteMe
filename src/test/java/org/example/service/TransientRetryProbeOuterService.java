package org.example.service;

import java.util.function.Supplier;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test fixture trong package {@code org.example.service} để kiểm chứng thứ tự AOP giữa
 * {@code TransientLockRetryAspect} và {@code TransactionInterceptor}.
 */
public class TransientRetryProbeOuterService {

    private final TransientRetryProbeInnerService inner;

    public TransientRetryProbeOuterService(TransientRetryProbeInnerService inner) {
        this.inner = inner;
    }

    @Transactional
    public <T> T writeOperation(Supplier<T> action) {
        return action.get();
    }

    @Transactional
    public <T> T delegateToInner(Supplier<T> action) {
        return inner.innerWrite(action);
    }

    @Transactional(readOnly = true)
    public <T> T readOnlyOperation(Supplier<T> action) {
        return action.get();
    }
}
