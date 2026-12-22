package io.ddd4j.core.invocation;

import java.util.Optional;

/**
 * 在事务完成后决定哪些调用异常可以转换为失败响应。
 * @since 3.0.x
 */
@FunctionalInterface
public interface InvocationExceptionTranslator {
    /**
     * @param cause 原始调用异常
     * @return 客户端可见的失败信息，空值要求继续抛出原异常
     */
    Optional<InvocationFailure> translate(RuntimeException cause);
}
