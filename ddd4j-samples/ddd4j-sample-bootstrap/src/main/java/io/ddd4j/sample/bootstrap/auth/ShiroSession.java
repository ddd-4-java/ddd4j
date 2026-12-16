package io.ddd4j.sample.bootstrap.auth;


import io.ddd4j.web.core.error.WebStatusException;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.mgt.SecurityManager;

import java.util.Objects;

/**
 * 单应用原生 Shiro Realm 和会话管理；固定凭证仅用于样例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */

public class ShiroSession implements AutoCloseable {
    /**
     * 当前示例安装并负责关闭的 Shiro 安全管理器。
     */
    private final DefaultSecurityManager owned = new DefaultSecurityManager(new TradeRealm());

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
        if (Objects.isNull(username)) {
            throw new WebStatusException(401, "invalid credentials");
        }
        try {
            return new io.ddd4j.auth.shiro.subject.ShiroSubjectProvider().getSubject().login(
                    io.ddd4j.core.auth.AuthRequest.of(username)
                            .setPrincipal(new io.ddd4j.core.auth.AuthPrincipal().setLoginId(username).setUserId(username))
                            .extra("credential", password));
        } catch (io.ddd4j.core.exception.AuthenticationException failure) {
            throw new WebStatusException(401, "invalid credentials");
        }
    }

    /**
     * 销毁本实例创建的引擎和会话资源。
     */
    @Override
    public void close() {
        owned.destroy();
    }
}
