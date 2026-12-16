package io.ddd4j.sample.adapter.http.spring;

import io.ddd4j.core.api.R;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.web.core.error.WebStatusException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.NoSuchElementException;

/**
 * 区分格式错误、资源缺失和业务冲突。认证失败由各原生后端映射。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestControllerAdvice
public class TradeFailureHandler {
    /**
     * 不将 JSON 解析堆栈或 SQL 细节发给客户端。
     *
     * @return 参数不合法的 HTTP 400 响应
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, BindException.class,
            ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class,
            IllegalArgumentException.class, ArithmeticException.class})
    public ResponseEntity<R<Void>> badRequest() {
        return ResponseEntity.badRequest().body(R.of(400, "请求字段或金额无效"));
    }

    /**
     * 跨租户的不可见资源与缺失记录使用相同响应。
     *
     * @return 目标不可见的 HTTP 404 响应
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<R<Void>> missing() {
        return ResponseEntity.status(404).body(R.of(404, "记录不存在或规格在此门店不可售"));
    }

    /**
     * 重复业务键、订单状态或金额冲突。
     *
     * @param failure 触发状态映射的异常
     * @return 业务冲突的 HTTP 409 响应
     */
    @ExceptionHandler({DuplicateTradeKey.class, GoodsStateConflict.class, TradeOrderStateConflict.class})
    public ResponseEntity<R<Void>> conflict(RuntimeException failure) {
        return ResponseEntity.status(409).body(R.of(409, failure.getMessage()));
    }

    /**
     * 保留 Web 幂等组件给出的冲突状态。
     *
     * @param failure 触发状态映射的异常
     * @return 保留原状态码的错误响应
     */
    @ExceptionHandler(WebStatusException.class)
    public ResponseEntity<R<Void>> web(WebStatusException failure) {
        return ResponseEntity.status(failure.getStatus()).body(R.of(failure.getStatus(), failure.getMessage()));
    }
}
