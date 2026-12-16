package io.ddd4j.sample.adapter.http.spring;

import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.exception.AuthenticationException;
import io.ddd4j.core.exception.AuthorizationException;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.sample.app.rbac.TradeMember;
import io.ddd4j.sample.app.rbac.TradeMembership;
import io.ddd4j.sample.app.rbac.TradePermission;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.Enumeration;
import java.util.Objects;

/**
 * 在 MVC 请求作用域中校验原生主体、租户和业务动作。请求收尾由外层 DDD4J 拦截器统一恢复。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class TradeAccessInterceptor implements HandlerInterceptor {
    private final SubjectProvider subjects;
    private final TradeMembership membership;

    /**
     * @param subjects   当前 WAR 提供的原生主体
     * @param membership 服务端维护的交易成员
     */
    protected TradeAccessInterceptor(SubjectProvider subjects, TradeMembership membership) {
        this.subjects = subjects;
        this.membership = membership;
    }

    /**
     * @param permission 由交易接口明确声明的业务权限
     */
    protected abstract void checkPermission(String permission);

    /**
     * 在进入业务控制器前检查登录态、授权租户和操作权限。
     *
     * @param request  当前请求，携带客户端选择的租户
     * @param response 当前请求的响应
     * @param handler  已匹配的处理器，用于提取操作权限声明
     * @return 校验通过时允许继续执行处理器
     * @throws AuthenticationException 请求未建立有效身份
     * @throws AuthorizationException  缺少权限声明或未获得租户访问权
     */
    @Override
    public final boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Subject subject = subjects.getSubject();
        if (Objects.isNull(subject) || !subject.isAuthenticated()) {
            throw new AuthenticationException("请先登录");
        }
        String path = ServletRequestPathUtils.getCachedPathValue(request);
        if ("/auth/logout".equals(path) || "/auth/me".equals(path)) {
            return true;
        }
        TradePermission permission = handler instanceof HandlerMethod
                ? ((HandlerMethod) handler).getMethodAnnotation(TradePermission.class) : null;
        if (Objects.isNull(permission)) {
            throw new AuthorizationException("该交易接口未声明访问权限");
        }
        TradeMember member = membership.require(subject.getLoginIdAsString());
        Enumeration<String> headers = request.getHeaders("X-Tenant-Id");
        if (!headers.hasMoreElements() || !member.getTenantId().equals(headers.nextElement())
                || headers.hasMoreElements()) {
            throw new AuthorizationException("当前账号未获授权访问该租户");
        }
        checkPermission(permission.value().getCode());
        ThreadContext.bind(subject);
        ThreadContext.set("sample.operatorId", member.getOperatorId());
        return true;
    }
}
