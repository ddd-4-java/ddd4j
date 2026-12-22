package io.ddd4j.core.invocation;

import java.io.Serializable;
import java.util.Objects;

/**
 * 可安全返回给调用方的失败信息。原始异常只在调用边界保留。
 * @since 3.0.x
 */
public final class InvocationFailure {
    private final Serializable code;
    private final String message;

    /**
     * @param code 业务码或统一错误码
     * @param message 已完成脱敏的客户端消息
     */
    public InvocationFailure(Serializable code, String message) {
        this.code = Objects.requireNonNull(code, "code");
        this.message = Objects.requireNonNull(message, "message");
    }

    /** @return 保持原始类型的错误码 */
    public Serializable getCode() {
        return code;
    }

    /** @return 对调用者可见的消息 */
    public String getMessage() {
        return message;
    }
}
