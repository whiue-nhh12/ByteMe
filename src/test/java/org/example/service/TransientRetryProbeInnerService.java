package org.example.service;

import java.util.function.Supplier;
import org.springframework.transaction.annotation.Transactional;

/**
 * Test fixture trong package {@code org.example.service} để kiểm chứng pointcut của {@code TransientLockRetryAspect}
 * và hành vi chống retry chồng tầng khi service ngoài gọi service trong.
 */
public class TransientRetryProbeInnerService {

    @Transactional
    public <T> T innerWrite(Supplier<T> action) {
        return action.get();
    }
}
