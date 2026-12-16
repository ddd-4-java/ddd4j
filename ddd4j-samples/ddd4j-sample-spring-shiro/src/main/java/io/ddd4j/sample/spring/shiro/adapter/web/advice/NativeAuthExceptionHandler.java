package io.ddd4j.sample.spring.shiro.adapter.web.advice;

import io.ddd4j.auth.spring.shiro.ShiroExceptionHandler;
import io.ddd4j.core.api.R;
import io.ddd4j.core.exception.AuthenticationException;
import io.ddd4j.core.exception.AuthorizationException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 复用框架异常处理器，保留未登录与拒绝授权的状态差异。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NativeAuthExceptionHandler extends ShiroExceptionHandler {

    /**
     * @param failure 尚未建立有效会话
     * @return HTTP 401 和统一业务响应
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<R<Void>> authentication(AuthenticationException failure) {
        return ResponseEntity.status(401).body(R.of(401, "请先登录"));
    }

    /**
     * @param failure 已登录但缺少对应权限
     * @return HTTP 403 和统一业务响应
     */
    @ExceptionHandler(AuthorizationException.class)
    public ResponseEntity<R<Void>> authorization(AuthorizationException failure) {
        return ResponseEntity.status(403).body(R.of(403, "无权执行此操作"));
    }
}
