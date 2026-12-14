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
package io.ddd4j.web.webmvc.core;

import io.ddd4j.core.api.ApiCode;
import io.ddd4j.core.api.R;
import io.ddd4j.core.exception.AuthenticationException;
import io.ddd4j.core.exception.AuthorizationException;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.core.exception.ValidateException;
import io.ddd4j.core.util.ExceptionKit;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 全局 REST 异常通知处理器。
 * <p>统一处理参数校验异常、业务运行时异常、NPE、404 及通用运行时异常，返回统一错误响应。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestControllerAdvice
@Slf4j(topic = "### BASE-WEB : GlobalRestExceptionAdvice ###")
public class GlobalRestExceptionAdvice {

    /**
     * 处理参数绑定异常。
     *
     * @param request HTTP 请求
     * @param model   视图模型
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({BindException.class})
    public R<String> bindException(HttpServletRequest request, Model model, BindException e) {
        String projectStackTrace = ExceptionKit.getProjectStackTraces(e);
        List<String> errList = e.getFieldErrors().stream().map(DefaultMessageSourceResolvable::getDefaultMessage).collect(Collectors.toList());
        log.error("请求参数校验失败：{} {}\n**StackTraces:** {}", errList, model, projectStackTrace);
        return R.of(ApiCode.BAD_REQUEST.getCode(), String.join(",", errList));
    }

    /**
     * 处理参数校验异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({ValidateException.class})
    public R<String> validatorException(HttpServletRequest request, ValidateException e) {
        String projectStackTrace = ExceptionKit.getProjectStackTraces(e);
        log.error("请求参数校验失败：{}\n**StackTraces:** {}", e.getMessage(), projectStackTrace);
        return R.of(ApiCode.BAD_REQUEST.getCode(), e.getMessage());
    }

    /**
     * 处理方法参数无效异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({MethodArgumentNotValidException.class})
    public R<String> methodArgumentNotValidExceptionHandler(HttpServletRequest request, MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String projectStackTrace = ExceptionKit.getProjectStackTraces(e);
        log.error("请求参数校验失败：{}\n**StackTraces:** {}", fieldError.getDefaultMessage(), projectStackTrace);
        return R.of(ApiCode.BAD_REQUEST.getCode(), fieldError.getDefaultMessage());
    }

    /**
     * 处理 404 地址未找到异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler(NoHandlerFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public R<String> handle(HttpServletRequest request, NoHandlerFoundException e) {
        log.error("", e);
        return R.of(404, "地址错误！！！" + request.getRequestURI() + "非法访问!");
    }

    /**
     * 将认证失败映射为 HTTP 未认证响应。
     *
     * @param exception 认证失败异常
     * @return 使用异常消息或默认说明的 401 响应
     */
    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<R<String>> authenticationFailed(AuthenticationException exception) {
        String message = exception.getMessage();
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
                ApiCode.UNAUTHORIZED.toResponse(StringUtils.hasText(message) ? message : ApiCode.UNAUTHORIZED.getReason()));
    }

    /**
     * 将授权失败映射为 HTTP 禁止访问响应。
     *
     * @param exception 授权失败异常
     * @return 使用异常消息或默认说明的 403 响应
     */
    @ExceptionHandler(AuthorizationException.class)
    public ResponseEntity<R<String>> authorizationFailed(AuthorizationException exception) {
        String message = exception.getMessage();
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                ApiCode.FORBIDDEN.toResponse(StringUtils.hasText(message) ? message : ApiCode.FORBIDDEN.getReason()));
    }

    /**
     * 处理业务运行时异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({BizRuntimeException.class})
    public R<String> serviceException(HttpServletRequest request, BizRuntimeException e) {
        log.warn("服务异常：", e);
        return R.fail(e.getMessage());
    }

    /**
     * 处理空指针异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({NullPointerException.class})
    public R<String> nullPointerException(HttpServletRequest request, NullPointerException e) {
        String projectStackTrace = ExceptionKit.getProjectStackTraces(e);
        log.error("空指针异常\n**StackTraces:** {}", projectStackTrace);
        return R.of(ApiCode.FAIL.getCode(), e.getMessage());
    }

    /**
     * 处理通用运行时异常。
     *
     * @param request HTTP 请求
     * @param e       捕获的异常
     * @return 标准错误响应
     */
    @ExceptionHandler({RuntimeException.class})
    public R<String> runTimeException(HttpServletRequest request, RuntimeException e) {
        String projectStackTrace = ExceptionKit.getProjectStackTraces(e);
        log.error("运行时异常\n**StackTraces:** {}", projectStackTrace);
        return R.of(ApiCode.FAIL.getCode(), e.getMessage());
    }

}
