package io.ddd4j.sample.spring.shiro.adapter.web.auth;

import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.sample.adapter.http.spring.TradeAccessInterceptor;
import io.ddd4j.sample.app.rbac.TradeMembership;
import org.apache.shiro.SecurityUtils;

/**
 * 原生登录引擎负责权限校验，交易成员关系和动作声明由共享 MVC 拦截器处理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OrderAccessInterceptor extends TradeAccessInterceptor {

    /**
     * @param subjects   当前 WAR 的主体适配器
     * @param membership 当前应用的租户和操作人关系
     */
    public OrderAccessInterceptor(SubjectProvider subjects, TradeMembership membership) {
        super(subjects, membership);
    }

    /**
     * 由当前认证后端检查交易权限，拒绝时中止业务调用。
     *
     * @param permission 控制器声明的交易权限码
     */
    @Override
    protected void checkPermission(String permission) {
        SecurityUtils.getSubject().checkPermission(permission);
    }
}
