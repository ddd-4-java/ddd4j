package io.ddd4j.sample.micronaut.satoken;

import io.ddd4j.sample.bootstrap.auth.SaTokenSession;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PreDestroy;


/**
 * 由宿主持有 Sa-Token 会话，保留原生请求上下文和未授权响应。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Context
public final class NativeAuth {

    private final SaTokenSession session = new SaTokenSession(false,
            () -> new io.micronaut.http.exceptions.HttpStatusException(io.micronaut.http.HttpStatus.UNAUTHORIZED, "invalid credentials"));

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
