package io.ddd4j.sample.micronaut.shiro;

import io.ddd4j.sample.bootstrap.auth.TradeRealm;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PreDestroy;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.UsernamePasswordToken;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.mgt.SecurityManager;
import org.apache.shiro.subject.Subject;


/**
 * 单应用原生 Shiro Realm 和会话管理；固定凭证仅用于样例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Context
public final class NativeAuth {
    /**
     * 当前示例安装并负责关闭的 Shiro 安全管理器。
     */
    private final DefaultSecurityManager owned;

    /**
     * 创建由 Micronaut 管理、绑定到请求作用域的原生引擎。
     */
    public NativeAuth() {
        owned = new DefaultSecurityManager(new TradeRealm());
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
        Subject subject = SecurityUtils.getSubject();
        UsernamePasswordToken token = new UsernamePasswordToken(username, password);
        try {
            subject.login(token);
        } catch (org.apache.shiro.authc.AuthenticationException failure) {
            throw new io.micronaut.http.exceptions.HttpStatusException(io.micronaut.http.HttpStatus.UNAUTHORIZED, "invalid credentials");
        } finally {
            token.clear();
        }
        return subject.getSession().getId().toString();
    }

    /**
     * 销毁本实例拥有的引擎和会话资源。
     */
    @PreDestroy
    public void close() {
        owned.destroy();
    }
}
