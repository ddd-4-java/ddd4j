package io.ddd4j.sample.app.rbac;

import java.lang.annotation.*;

/**
 * 标识接口实际执行的业务动作，鉴权宿主据此委派给原生权限引擎。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface TradePermission {
    /**
     * @return 需要校验的业务操作
     */
    TradeAction value();
}
