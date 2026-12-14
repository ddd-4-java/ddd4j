package io.ddd4j.sample.spring.shiro;

import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authz.AuthorizationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/**
 * 将原生安全失败优先转换为 HTTP 状态，避免被通用 Web 异常处理器映射为 500。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NativeAuthExceptionHandler {
    /**
     * 将宿主认证异常映射为未认证响应。
     *
     * @param failure 原生认证异常
     * @return 未认证响应
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<String> authentication(AuthenticationException failure) {
        return ResponseEntity.status(401).body("authentication required");
    }

    /**
     * 将宿主授权异常映射为禁止访问响应。
     *
     * @param failure 原生授权异常
     * @return 禁止访问响应
     */
    @ExceptionHandler(AuthorizationException.class)
    public ResponseEntity<String> authorization(AuthorizationException failure) {
        return ResponseEntity.status(403).body("permission denied");
    }

    /**
     * 保留入口异常指定的 HTTP 状态并构造错误响应。
     *
     * @param failure 入口明确的状态异常
     * @return 保留 HTTP 状态的响应
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> status(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).body("request rejected");
    }
}
