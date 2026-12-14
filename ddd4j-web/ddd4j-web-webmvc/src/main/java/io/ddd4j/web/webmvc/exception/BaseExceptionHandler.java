/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.web.webmvc.exception;

import com.alibaba.ttl.TransmittableThreadLocal;
import io.ddd4j.kit.web.IpKit;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;

/**
 * 统一异常处理基类。
 * <p>使用静态 ThreadLocal 持有当前请求，由框架适配层（如 Spring Filter / Quarkus RequestScope）注入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public abstract class BaseExceptionHandler {

    /**
     * 失败状态值。
     */
    public static final String STATUS_FAIL = "fail";
    /**
     * 错误状态值。
     */
    public static final String STATUS_ERROR = "error";

    /**
     * 异步请求标识值。
     */
    protected static final String XML_HTTP_REQUEST = "XMLHttpRequest";
    /**
     * 异步请求标识头名称。
     */
    protected static final String X_REQUESTED_WITH = "X-Requested-With";

    /**
     * 查找当前 Servlet 请求及其上下文的请求持有器。
     */
    private static final ThreadLocal<HttpServletRequest> REQUEST_HOLDER = new TransmittableThreadLocal<>();

    /**
     * 清除当前请求
     */
    /**
     * 清除当前请求
     */

    /**
     * 清除当前请求
     */
    public static void clearCurrentRequest() {
        REQUEST_HOLDER.remove();
    }

    /**
     * 获取当前请求
     */
    /**
     * 获取当前请求
     *
     * @return 当前 HTTP 请求
     */

    protected static HttpServletRequest getCurrentRequest() {
        return REQUEST_HOLDER.get();
    }

    /**
     * 设置当前请求（由框架适配层调用）
     */
    /**
     * 设置当前请求（由框架适配层调用）
     *
     * @param request HTTP 请求
     */

    public static void setCurrentRequest(HttpServletRequest request) {
        REQUEST_HOLDER.set(request);
    }

    /**
     * 解析异常日志中的客户端地址。
     *
     * @param request 当前请求
     * @return 代理头优先的客户端地址
     */
    static String clientAddress(Object request) {
        return IpKit.getRemoteAddr(request);
    }

    /**
     * 判断请求是否通过 XMLHttpRequest 发起。
     *
     * @param request 当前 HTTP 请求
     * @return 请求头标记为 XMLHttpRequest 时返回 true
     */
    protected boolean isAjaxRequest(HttpServletRequest request) {
        return XML_HTTP_REQUEST.equalsIgnoreCase(request.getHeader(X_REQUESTED_WITH));
    }

    /**
     * 记录请求异常。
     *
     * @param ex 捕获的异常
     */
    protected void logException(Exception ex) {
        HttpServletRequest request = getCurrentRequest();
        if (Objects.nonNull(request)) {
            log.error("URI : {} Request Fail. IP >> {} ", request.getRequestURI(), clientAddress(request));
        }
        log.error(ex.getMessage(), ex);
    }

    /**
     * 记录请求异常。
     *
     * @param ex        捕获的异常
     * @param detailMap 异常详情
     */
    protected void logException(Exception ex, Map<String, Object> detailMap) {
        HttpServletRequest request = getCurrentRequest();
        if (Objects.nonNull(request)) {
            log.error("URI : {} Request Fail. IP >> {} ", request.getRequestURI(), clientAddress(request));
        }
        for (Map.Entry<String, Object> entry : detailMap.entrySet()) {
            Object val = entry.getValue();
            if (val instanceof String) {
                MDC.put(entry.getKey(), String.valueOf(val));
            }
        }
        log.error(ex.getMessage(), ex);
    }

}
