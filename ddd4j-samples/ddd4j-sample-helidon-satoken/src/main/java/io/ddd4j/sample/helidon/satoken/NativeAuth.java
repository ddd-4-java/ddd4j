package io.ddd4j.sample.helidon.satoken;

import io.ddd4j.sample.bootstrap.auth.SaTokenSession;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;


/**
 * 由宿主持有 Sa-Token 会话，保留原生请求上下文和未授权响应。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApplicationScoped
public class NativeAuth {

    private final SaTokenSession session = new SaTokenSession(false,
            () -> new jakarta.ws.rs.NotAuthorizedException("invalid credentials"));

    /**
     * 将验证通过的用户绑定到当前请求。
     *
     * @param username 登录名
     * @param password 样例账户口令
     * @return 会话令牌
     */
    public String login(String username, String password) {
        return session.login(username, password);
    }

    /**
     * 仅恢复本应用仍持有的会话组件。
     */
    @PreDestroy
    public void close() {
        session.close();
    }
}
