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
package io.ddd4j.web.helidon;

import io.ddd4j.web.core.error.WebError;
import io.ddd4j.web.core.error.WebExceptionTranslator;
import io.ddd4j.web.error.BaseErrorConfiguration;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.ext.ExceptionMapper;
import javax.ws.rs.ext.Provider;

import java.util.List;
import java.util.Objects;

/**
 * Helidon MP 全局异常映射。
 *
 * <p>翻译、5xx 日志与响应体构造复用 {@link BaseErrorConfiguration}，
 * 此处只保留 JAX-RS 的 {@code Response} 写出与 {@link WebApplicationException} 归一。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Provider
public final class Ddd4jHelidonExceptionMapper extends BaseErrorConfiguration implements ExceptionMapper<RuntimeException> {

    /**
     * 使用默认异常翻译器创建映射器。
     */
    public Ddd4jHelidonExceptionMapper() {
        super();
    }

    /**
     * 使用指定异常翻译器创建映射器。
     *
     * @param translator 异常翻译器
     */
    public Ddd4jHelidonExceptionMapper(WebExceptionTranslator translator) {
        super(translator);
    }

    /**
     * 返回当前适配实现对应的运行框架名称。
     *
     * @return 框架标识
     */
    @Override
    protected String frameworkName() {
        return "Helidon";
    }

    /**
     * 先归一 JAX-RS {@link WebApplicationException}（保留容器给出的状态与消息），
     * 其余异常走 ddd4j 通用翻译。
     *
     * @param exception 当前请求抛出的异常
     * @return 命中的异常映射结果
     */
    @Override
    protected WebError doTranslate(Throwable exception) {
        if (exception instanceof WebApplicationException) {
            WebApplicationException webException = (WebApplicationException) exception;
            return httpStatusError(webException.getResponse().getStatus(),
                    webException.getResponse().getStatusInfo().getReasonPhrase(), webException.getMessage());
        }
        return super.doTranslate(exception);
    }

    /**
     * 将框架异常转换成带 HTTP 状态码和 JSON 正文的共用错误响应。
     *
     * @param exception 当前 HTTP 请求抛出的异常
     * @return 提交给运行框架的异常响应
     */
    @Override
    public Response toResponse(RuntimeException exception) {
        WebError error = translate(exception);
        logUnhandled(exception, error);
        Response.ResponseBuilder response = Response.status(error.status())
                .type(MediaType.APPLICATION_JSON_TYPE).entity(toResponse(error));
        if (error.status() == Response.Status.METHOD_NOT_ALLOWED.getStatusCode()
                && exception instanceof WebApplicationException) {
            WebApplicationException webException = (WebApplicationException) exception;
            // 保留 Jersey 路由器给出的允许方法。
            List<Object> allowedMethods = webException.getResponse().getHeaders().get(HttpHeaders.ALLOW);
            if (Objects.nonNull(allowedMethods)) {
                allowedMethods.forEach(value -> response.header(HttpHeaders.ALLOW, value));
            }
        }
        return response.build();
    }
}
