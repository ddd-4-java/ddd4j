package io.ddd4j.sample.adapter.http.spring;

import io.ddd4j.annotation.BusinessType;
import io.ddd4j.annotation.api.ApiModule;
import io.ddd4j.annotation.api.ApiOperationLog;
import io.ddd4j.core.context.ThreadContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Objects;

/**
 * 将带操作注解的 MVC 请求结果发布到本地 Spring 上下文。日志不记录令牌、业务报文和异常内容。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
@RequiredArgsConstructor
public final class TradeOperationInterceptor implements HandlerInterceptor {
    private final ApplicationEventPublisher publisher;

    /**
     * 在主体和请求上下文释放前读取已校验的操作人及最终响应状态。
     *
     * @param request  携带租户标识的交易请求
     * @param response 记录最终 HTTP 状态码的响应
     * @param handler  用于读取操作日志注解的请求处理器
     * @param ex       请求处理异常，正常完成时为 {@code null}
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (!(handler instanceof HandlerMethod)) {
            return;
        }
        HandlerMethod method = (HandlerMethod) handler;
        ApiOperationLog action = method.getMethodAnnotation(ApiOperationLog.class);
        if (Objects.isNull(action)) {
            return;
        }
        ApiModule module = AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), ApiModule.class);
        String name = action.module().isEmpty() && Objects.nonNull(module) ? module.module() : action.module();
        int status = Objects.nonNull(ex) && response.getStatus() < 400 ? 500 : response.getStatus();
        Operation event = new Operation(name, action.business(), action.opt(), request.getHeader("X-Tenant-Id"),
                ThreadContext.get("sample.operatorId", Long.class).orElse(0L), status);
        log.info("交易操作 module={} action={} operator={} status={}", name, event.getBusiness(),
                event.getOperatorId(), status);
        publisher.publishEvent(event);
    }

    /**
     * HTTP 操作观察结果。与事务成功后发布的领域事件分开处理。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Value
    public static class Operation {
        String module;
        String business;
        BusinessType type;
        String tenantId;
        long operatorId;
        int status;
    }
}
