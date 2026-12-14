package io.ddd4j.core.cqrs.eventstore;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.kit.lang.StrKit;

import java.util.Objects;

/** 关系型事件流的租户边界。无租户的旧调用仅能访问保留分区，不能读取其他租户。 */
public final class EventStoreTenant {

    /** 迁移无租户历史时使用，不能作为显式业务租户。 */
    public static final String DEFAULT = "__ddd4j_default__";

    private EventStoreTenant() {
    }

    /** @return 当前同步请求的事件分区 */
    public static String current() {
        return resolve(ThreadContext.get(ContextConstants.TENANT_ID));
    }

    /**
     * 统一处理上下文中的字符串或数字标识，非法租户不得回落到默认分区。
     * @param value 业务上下文中的租户
     * @return 事件表中的租户标识
     */
    public static String resolve(Object value) {
        if (Objects.isNull(value)) {
            return DEFAULT;
        }
        String tenant = value.toString();
        if (StrKit.isBlank(tenant) || tenant.length() > 32 || !tenant.equals(tenant.trim())
                || DEFAULT.equalsIgnoreCase(tenant)) {
            throw new IllegalArgumentException("Invalid event store tenant");
        }
        return tenant;
    }
}
