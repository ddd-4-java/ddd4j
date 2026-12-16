package io.ddd4j.sample.helidon.shiro;

import cn.hutool.core.util.ReflectUtil;
import io.ddd4j.sample.bootstrap.auth.TradeRealm;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.mgt.SecurityManager;

import java.util.Objects;

/**
 * 单应用原生 Shiro Realm 和会话管理；固定凭证仅用于样例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApplicationScoped
public class NativeAuth {
    /**
     * 启动示例前注册的 Shiro 安全管理器。
     */
    private final SecurityManager previous = current();
    /**
     * 当前示例安装并负责关闭的 Shiro 安全管理器。
     */
    private final DefaultSecurityManager owned = new DefaultSecurityManager(new TradeRealm());

    /**
     * 安装当前样例的原生引擎。
     */
    public NativeAuth() {
        if (Objects.isNull(previous)) {
            SecurityUtils.setSecurityManager(owned);
        }
    }

    /**
     * 直接读取当前 Shiro 全局安全管理器的注册槽位。
     *
     * @return 已注册的安全管理器，未注册时为空
     */
    private static SecurityManager current() {
        return (SecurityManager) ReflectUtil.getStaticFieldValue(Objects.requireNonNull(ReflectUtil.getField(SecurityUtils.class, "securityManager")));
    }

    /**
     * 获取本样例拥有的引擎。
     *
     * @return 本样例拥有的引擎
     */
    public SecurityManager manager() {
        return owned;
    }

    /**
     * 校验演示凭证并建立原生会话。
     *
     * @param username 账号
     * @param password 凭证
     * @return 原生会话标识
     */
    public String login(String username, String password) {
        try {
            return new io.ddd4j.auth.shiro.subject.ShiroSubjectProvider().getSubject().login(
                    io.ddd4j.core.auth.AuthRequest.of(username)
                            .setPrincipal(new io.ddd4j.core.auth.AuthPrincipal().setLoginId(username).setUserId(username))
                            .extra("credential", password));
        } catch (io.ddd4j.core.exception.AuthenticationException failure) {
            throw new jakarta.ws.rs.NotAuthorizedException("invalid credentials");
        }
    }

    /**
     * 恢复前任全局引擎并销毁本实例资源。
     */
    @PreDestroy
    public void close() {
        if (current() == owned) {
            SecurityUtils.setSecurityManager(previous);
        }
        owned.destroy();
    }
}
