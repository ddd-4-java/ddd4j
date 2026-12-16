package io.ddd4j.sample.spring.satoken.adapter.web.advice;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import io.ddd4j.auth.spring.satoken.SaTokenExceptionHandler;
import io.ddd4j.core.api.R;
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
public class NativeAuthExceptionHandler extends SaTokenExceptionHandler {

    /**
     * @param failure 尚未建立有效会话
     * @return HTTP 401 和统一业务响应
     */
    @ExceptionHandler(NotLoginException.class)
    public ResponseEntity<R<Void>> authentication(NotLoginException failure) {
        return ResponseEntity.status(401).body(R.of(401, "请先登录"));
    }

    /**
     * @param failure 已登录但缺少对应权限
     * @return HTTP 403 和统一业务响应
     */
    @ExceptionHandler(NotPermissionException.class)
    public ResponseEntity<R<Void>> authorization(NotPermissionException failure) {
        return ResponseEntity.status(403).body(R.of(403, "无权执行此操作"));
    }
}
