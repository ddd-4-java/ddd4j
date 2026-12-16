package io.ddd4j.sample.app.rbac;

import lombok.Value;

/**
 * 由服务端维护的登录名、业务操作人和授权租户的对应关系。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
public class TradeMember {
    /**
     * 经原生认证确认的登录名。
     */
    String loginId;
    /**
     * 记录在业务表中的操作人编号。
     */
    long operatorId;
    /**
     * 当前账号获准访问的租户标识。
     */
    String tenantId;
}
