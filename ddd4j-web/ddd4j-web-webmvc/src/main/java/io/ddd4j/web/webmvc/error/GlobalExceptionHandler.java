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
package io.ddd4j.web.webmvc.error;
import io.ddd4j.core.exception.AuthorizationException;
import io.ddd4j.core.exception.AuthenticationException;
import io.ddd4j.core.api.ApiCode;

import hitool.core.format.ByteUnitFormat;
import io.ddd4j.core.api.R;
import io.ddd4j.core.exception.BizCheckedException;
import io.ddd4j.core.exception.BizIOException;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.core.exception.IdempotentException;
import io.ddd4j.kit.web.IpKit;
import io.ddd4j.web.webmvc.config.ServerI18nProperties;
import io.ddd4j.web.webmvc.util.WebUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.*;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.extension.context.NestedMessageSource;
import org.springframework.extension.web.multipart.MaxUploadSizePerFileExceededException;
import org.springframework.extension.web.servlet.support.RequestContextUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.util.Assert;
import org.springframework.util.CollectionUtils;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.*;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.method.annotation.MethodArgumentConversionNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;

import java.io.IOException;
import java.sql.*;
import java.util.*;

/**
 * 异常增强，以JSON的形式返回给客服端
 * 异常增强类型：NullPointerException,RunTimeException,ClassCastException,
 * NoSuchMethodException,IOException,IndexOutOfBoundsException
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 */
@ControllerAdvice
@ResponseBody
@Slf4j
public class GlobalExceptionHandler {

    /** \u89e3\u6790 Spring MVC \u9519\u8bef\u6d88\u606f\u4f7f\u7528\u7684\u56fd\u9645\u5316\u8d44\u6e90\u3002 */
    @Getter
    @Autowired
    private NestedMessageSource messageSource;
    /** \u4e3a\u670d\u52a1\u7aef\u5f02\u5e38\u54cd\u5e94\u9009\u62e9\u8bed\u8a00\u7684\u914d\u7f6e\u3002 */
    @Autowired
    private ServerI18nProperties serverI18NProperties;

    // --- 4xx Client Error ---

    /**
     * 404 (Not Found)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({NoHandlerFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public R<String> noHandlerFoundException(NoHandlerFoundException ex) {
        this.logException(ex);
        String defaultMessage = String.format("没有找到请求地址 [%s],请求方式 [%s]对应的处理对象.", ex.getRequestURL(), ex.getHttpMethod());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "not.found", defaultMessage);
            return ApiCode.NOT_FOUND.toResponse(message);
        }
        return ApiCode.NOT_FOUND.toResponse(defaultMessage);
    }

    /**
     * 405 (Method Not Allowed)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({HttpRequestMethodNotSupportedException.class})
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public R<String> httpRequestMethodNotSupportedException(HttpRequestMethodNotSupportedException ex) {
        this.logException(ex);
        String defaultMessage = String.format("[%s] 不支持的请求方法, 请使用 [%s].", ex.getMethod(), StringUtils.join(ex.getSupportedMethods()));
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "method.not.allowed", defaultMessage);
            return ApiCode.METHOD_NOT_ALLOWED.toResponse(message);
        }
        return ApiCode.METHOD_NOT_ALLOWED.toResponse(defaultMessage);
    }

    /**
     * 406 (Not Acceptable)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({HttpMediaTypeNotAcceptableException.class})
    @ResponseStatus(HttpStatus.NOT_ACCEPTABLE)
    public R<String> httpMediaTypeNotAcceptableException(HttpMediaTypeNotAcceptableException ex) {
        this.logException(ex);
        String[] supportedMediaTypes = new String[ex.getSupportedMediaTypes().size()];
        for (int i = 0; i < ex.getSupportedMediaTypes().size(); i++) {
            MediaType mediaType = ex.getSupportedMediaTypes().get(i);
            supportedMediaTypes[i] = mediaType.toString();
        }
        String defaultMessage = String.format("不匹配的媒体类型, 仅匹配 [%s].", StringUtils.join(supportedMediaTypes));
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.mediaType", defaultMessage);
            return ApiCode.NOT_ACCEPTABLE.toResponse(message);
        }
        return ApiCode.NOT_ACCEPTABLE.toResponse(defaultMessage);
    }

    /**
     * 415 (Unsupported Media Type)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({HttpMediaTypeNotSupportedException.class})
    @ResponseStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
    public R<String> httpMediaTypeNotSupportedException(HttpMediaTypeNotSupportedException ex) {
        this.logException(ex);
        String defaultMessage = String.format("不支持的媒体类型, 仅支持 [%s].", StringUtils.join(ex.getSupportedMediaTypes()));
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.mediaType", defaultMessage);
            return ApiCode.UNSUPPORTED_MEDIA_TYPE.toResponse(message);
        }
        return ApiCode.UNSUPPORTED_MEDIA_TYPE.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *  <a href="https://www.jianshu.com/p/4df0cac308dc">...</a>
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingMatrixVariableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingMatrixVariableException(MissingMatrixVariableException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少矩阵变量: [%s].", ex.getVariableName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.matrix-variable", defaultMessage);
            return ApiCode.MISSING_MATRIX_VARIABLE.toResponse(message);
        }
        return ApiCode.MISSING_MATRIX_VARIABLE.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingPathVariableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingPathVariableException(MissingPathVariableException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少URI模板变量: [%s].", ex.getVariableName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.path-variable", defaultMessage);
            return ApiCode.MISSING_PATH_VARIABLE.toResponse(message);
        }
        return ApiCode.MISSING_PATH_VARIABLE.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingRequestCookieException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingRequestCookieException(MissingRequestCookieException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少Cookie变量: [%s].", ex.getCookieName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.cookie", defaultMessage);
            return ApiCode.MISSING_REQUEST_COOKIE.toResponse(message);
        }
        return ApiCode.MISSING_REQUEST_COOKIE.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingRequestHeaderException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingRequestHeaderException(MissingRequestHeaderException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少请求头: [%s].", ex.getHeaderName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.header", defaultMessage);
            return ApiCode.MISSING_REQUEST_HEADER.toResponse(message);
        }
        return ApiCode.MISSING_REQUEST_HEADER.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingServletRequestParameterException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingServletRequestParameterException(MissingServletRequestParameterException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少参数: [%s]，类型为 [%s].", ex.getParameterName(), ex.getParameterType());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", defaultMessage);
            return ApiCode.MISSING_REQUEST_PARAM.toResponse(message);
        }
        return ApiCode.MISSING_REQUEST_PARAM.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MissingServletRequestPartException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> missingServletRequestPartException(MissingServletRequestPartException ex) {
        this.logException(ex);
        String defaultMessage = String.format("缺少请求对象: [%s].", ex.getRequestPartName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", defaultMessage);
            return ApiCode.MISSING_REQUEST_PART.toResponse(message);
        }
        return ApiCode.MISSING_REQUEST_PART.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({UnsatisfiedServletRequestParameterException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> unsatisfiedServletRequestParameterException(UnsatisfiedServletRequestParameterException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", ex.getMessage());
            return ApiCode.UNSATISFIED_PARAM.toResponse(message);
        }
        return ApiCode.UNSATISFIED_PARAM.toResponse();
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ServletRequestBindingException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> servletRequestBindingException(ServletRequestBindingException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", ex.getMessage());
            return ApiCode.BINDING_ERROR.toResponse(message);
        }
        return ApiCode.BINDING_ERROR.toResponse();
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(JacksonException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> jsonProcessingException(JacksonException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", ex.getMessage());
            return ApiCode.PARSING_ERROR.toResponse(message);
        }
        return ApiCode.PARSING_ERROR.toResponse();
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> httpMessageNotReadableException(HttpMessageNotReadableException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request.param", ex.getMessage());
            return ApiCode.PARSING_ERROR.toResponse(message);
        }
        return ApiCode.PARSING_ERROR.toResponse();
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ConstraintViolationException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<List<String>> constraintViolationException(ConstraintViolationException ex) {
        this.logException(ex);

        Set<ConstraintViolation<?>> constraintViolations = ex.getConstraintViolations();
        Iterator<ConstraintViolation<?>> iterator = constraintViolations.iterator();
        List<String> msgList = new ArrayList<>();
        while (iterator.hasNext()) {
            ConstraintViolation<?> cvl = iterator.next();
            msgList.add(Objects.toString(cvl.getMessage(), cvl.getMessageTemplate()));
        }
        if (CollectionUtils.isEmpty(msgList)) {
            String message = Objects.toString(ex.getMessage(), ApiCode.METHOD_ARGUMENT_NOT_VALID.getReason());
            return ApiCode.METHOD_ARGUMENT_NOT_VALID.toResponse(message, msgList);
        }
        return ApiCode.METHOD_ARGUMENT_NOT_VALID.toResponse(msgList.get(0), msgList);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MethodArgumentNotValidException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<?> methodArgumentNotValidException(MethodArgumentNotValidException ex) {
        this.logException(ex);
        return this.bindException(ex, ex.getBindingResult());
    }

    /**
     * 400 (Bad Request)
     * @see jakarta.validation.Valid
     * @see org.springframework.validation.Validator
     * @see org.springframework.validation.DataBinder
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({BindException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<?> bindException(BindException ex) {
        this.logException(ex);
        return this.bindException(ex, ex.getBindingResult());
    }


    /**
     * \u5904\u7406 WebFlux \u7ed1\u5b9a\u6821\u9a8c\u5f02\u5e38\u3002
     * @param ex \u7ed1\u5b9a\u6821\u9a8c\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(WebExchangeBindException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<?> webExchangeBindException(WebExchangeBindException ex) {
        this.logException(ex);
        return this.bindException(ex, ex.getBindingResult());
    }

    /**
     * \u5c06\u7ed1\u5b9a\u9519\u8bef\u8f6c\u6362\u4e3a\u6807\u51c6\u9519\u8bef\u54cd\u5e94\u3002
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @param result \u7ed1\u5b9a\u9519\u8bef\u8be6\u60c5
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    protected R<?> bindException(Exception ex, BindingResult result) {
        if (result.getErrorCount() > 0) {
            List<Map<String, String>> errorList = new ArrayList<>();
            for (FieldError error : result.getFieldErrors()) {
                Map<String, String> errorMap = new HashMap<>();
                errorMap.put("field", error.getField());
                errorMap.put("msg", error.getDefaultMessage());
                errorList.add(errorMap);
            }
            String message = result.getFieldErrors()
                    .stream()
                    .findFirst().map(FieldError::getDefaultMessage).orElse(ApiCode.METHOD_ARGUMENT_NOT_VALID.getReason());
            return ApiCode.METHOD_ARGUMENT_NOT_VALID.toResponse(message, errorList);
        } else {
            ObjectError error = result.getGlobalError();
            String message = this.getLocaleMessage(ex, "bad.request", Objects.requireNonNull(error).getDefaultMessage());
            return ApiCode.METHOD_ARGUMENT_NOT_VALID.toResponse(message);
        }
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({InvalidFormatException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> invalidFormatException(InvalidFormatException ex) {
        this.logException(ex);
        String defaultMessage = String.format("JSON 格式错误: %s", ex.getLocation().toString());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.BAD_REQUEST.toResponse(message);
        }
        return ApiCode.BAD_REQUEST.toResponse(defaultMessage);
    }

    /**
     * /**
     *  400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({TypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> typeMismatchException(TypeMismatchException ex) {
        this.logException(ex);
        String defaultMessage = String.format("Bean 属性 [%s]类型不匹配. 类型应该是 [%s].", ex.getPropertyName(), ex.getRequiredType());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.BAD_REQUEST.toResponse(message);
        }
        return ApiCode.BAD_REQUEST.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> methodArgumentTypeMismatchException(MethodArgumentTypeMismatchException ex) {
        this.logException(ex);
        String defaultMessage = String.format("参数类型不匹配，参数[%s]类型应该是 [%s].", ex.getName(), Objects.requireNonNull(ex.getRequiredType()).getSimpleName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.BAD_REQUEST.toResponse(message);
        }
        return ApiCode.BAD_REQUEST.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({MethodArgumentConversionNotSupportedException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> methodArgumentConversionNotSupportedException(MethodArgumentConversionNotSupportedException ex) {
        this.logException(ex);
        String defaultMessage = String.format("参数类型转换不支持，参数[%s]类型应该是 [%s].", ex.getName(), Objects.requireNonNull(ex.getRequiredType()).getSimpleName());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.BAD_REQUEST.toResponse(message);
        }
        return ApiCode.BAD_REQUEST.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ValidationException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public R<String> validationException(ValidationException ex) {
        this.logException(ex);
        String defaultMessage = "参数校验异常.";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.BAD_REQUEST.toResponse(message);
        }
        return ApiCode.BAD_REQUEST.toResponse(defaultMessage);
    }

    /**
     * 413 (Payload Too Large)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public R<String> maxUploadSizeExceededException(MaxUploadSizeExceededException ex) {
        this.logException(ex);
        String defaultMessage = String.format("所有文件超过允许的最大限制: %s", ByteUnitFormat.B.to(ByteUnitFormat.K, ex.getMaxUploadSize()));
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.REQUEST_TOO_LONG.toResponse(message);
        }
        return ApiCode.REQUEST_TOO_LONG.toResponse(defaultMessage);
    }

    /**
     * 413 (Payload Too Large)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(MaxUploadSizePerFileExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public R<String> maxUploadSizePerFileExceededException(MaxUploadSizePerFileExceededException ex) {
        this.logException(ex);
        String defaultMessage = String.format("单个文件超过允许的最大限制: %s", ByteUnitFormat.B.to(ByteUnitFormat.K, ex.getMaxUploadSizePerFile()));
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "bad.request", defaultMessage);
            return ApiCode.REQUEST_TOO_LONG.toResponse(message);
        }
        return ApiCode.REQUEST_TOO_LONG.toResponse(defaultMessage);
    }

    // --- 5xx Server Error ---

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ConstraintDeclarationException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> constraintDeclarationException(ConstraintDeclarationException ex) {
        this.logException(ex);
        String defaultMessage = "参数约束异常：约束声明不合法";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 400 (Bad Request)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ConstraintDefinitionException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> constraintDefinitionException(ConstraintDefinitionException ex) {
        this.logException(ex);
        String defaultMessage = "参数约束异常：约束定义不合法";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({GroupDefinitionException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> groupDefinitionException(GroupDefinitionException ex) {
        this.logException(ex);
        String defaultMessage = "参数约束异常：约束组定义不合法";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({UnexpectedTypeException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> unexpectedTypeException(UnexpectedTypeException ex) {
        this.logException(ex);
        String defaultMessage = "参数约束异常：参数指定了错误的约束验证器";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({ConversionNotSupportedException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> conversionNotSupportedException(ConversionNotSupportedException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler({HttpMessageConversionException.class, HttpMessageNotWritableException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> httpMessageConversionException(HttpMessageConversionException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(NullPointerException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> nullPointerException(NullPointerException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(ClassCastException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> classCastException(ClassCastException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(IOException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> iOException(IOException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.io.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(NoSuchMethodException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> noSuchMethodException(NoSuchMethodException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "no.such.method", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(IndexOutOfBoundsException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> indexOutOfBoundsException(IndexOutOfBoundsException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> illegalArgumentException(IllegalArgumentException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", ex.getMessage());
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse();
    }

    /*---------------------业务异常----------------------------*/

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(BizRuntimeException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> bizRuntimeException(BizRuntimeException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.runtime.error", ex.getMessage());
            return R.of(ex.getCode(), message);
        }
        return R.of(ex.getCode(), ex.getMessage());
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(BizCheckedException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> bizCheckedException(BizCheckedException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.checked.error", ex.getMessage());
            return R.of(ex.getCode(), message);
        }
        return R.of(ex.getCode(), ex.getMessage());
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(BizIOException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> bizIOException(BizIOException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.io.error", ex.getMessage());
            return R.of(ex.getCode(), message);
        }
        return R.of(ex.getCode(), ex.getMessage());
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(IdempotentException.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> idempotentException(IdempotentException ex) {
        this.logException(ex);
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.idempotent.error", ex.getMessage());
            return R.of(ex.getCode(), message);
        }
        return R.of(ex.getCode(), ex.getMessage());
    }

    /*---------------------JDBC异常----------------------------*/

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> dataAccessException(DataAccessException ex) {
        this.logException(ex);
        Throwable cause = ex.getCause();
        if (cause instanceof SQLSyntaxErrorException) {
            return sqlSyntaxErrorException((SQLSyntaxErrorException) ex.getCause());
        } else if (cause instanceof SQLIntegrityConstraintViolationException) {
            return sqlIntegrityConstraintViolationException((SQLIntegrityConstraintViolationException) ex.getCause());
        }
        String defaultMessage = "数据库访问异常，请稍后再试";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(BatchUpdateException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlBatchUpdateException(BatchUpdateException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据批量更新失败，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLIntegrityConstraintViolationException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlIntegrityConstraintViolationException(SQLIntegrityConstraintViolationException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据保存失败，有重复的数据.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLClientInfoException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlClientInfoException(SQLClientInfoException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库访问异常，客户端配置错误.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLRecoverableException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlRecoverableException(SQLRecoverableException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库访问异常，请稍后再试", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLSyntaxErrorException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlSyntaxErrorException(SQLSyntaxErrorException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：SQL 语法错误，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLTimeoutException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlTimeoutException(SQLTimeoutException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库连接超时，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLTransactionRollbackException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlTransactionRollbackException(SQLTransactionRollbackException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库错误，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLTransientConnectionException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlTransientConnectionException(SQLTransientConnectionException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库连接异常，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        log.warn(defaultMessage);
        log.warn("可尝试：1. 增加连接池的大小，2. 检查数据库连接状态，3. 优化SQL查询，4. 调整超时设置");
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLTransientException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlTransientException(SQLTransientException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据服务器繁忙，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlDuplicateKeyException(DataIntegrityViolationException ex) {
        this.logException(ex);
        String defaultMessage = "数据保存失败，有重复的数据.";
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.duplicate.key", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * 500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    @ExceptionHandler(SQLException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public R<String> sqlException(SQLException ex) {
        this.logException(ex);
        String defaultMessage = String.format("SQL-%s[%s]：数据库操作失败，请稍后再试.", ex.getSQLState(), ex.getErrorCode());
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.sql.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /*---------------------默认全局异常----------------------------*/

    /**
     * \u5168\u5c40\u5f02\u5e38\u6355\u6349\u5904\u7406
     *  500 (Internal Server Error)
     *
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     * @throws Exception \u5f02\u5e38\u5904\u7406\u5931\u8d25\u65f6\u629b\u51fa
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.OK)
    public R<String> defaultExceptionHandler(Exception ex) throws Exception {
        this.logException(ex);
        String defaultMessage = ApiCode.SERVER_ERROR.getReason();
        if (serverI18NProperties.isEnabled()) {
            String message = this.getLocaleMessage(ex, "sys.error", defaultMessage);
            return ApiCode.SERVER_ERROR.toResponse(message);
        }
        return ApiCode.SERVER_ERROR.toResponse(defaultMessage);
    }

    /**
     * \u5f02\u5e38\u4fe1\u606f\u56fd\u9645\u5316
     *
     * @param message \u9ed8\u8ba4\u9519\u8bef\u6d88\u606f
     * @param i18nCode \u56fd\u9645\u5316\u6d88\u606f\u952e
     * @param ex \u6355\u83b7\u7684\u5f02\u5e38
     * @return \u6807\u51c6\u9519\u8bef\u54cd\u5e94
     */
    protected String getLocaleMessage(Exception ex, String i18nCode, String message) {
        Object[] args = null;
        if (ex instanceof BizCheckedException) {
            BizCheckedException bizEx = (BizCheckedException) ex;
            i18nCode = bizEx.getI18nCode();
            args = bizEx.getArgs();
        } else if (ex instanceof BizIOException) {
            BizIOException bizEx = (BizIOException) ex;
            i18nCode = bizEx.getI18nCode();
            args = bizEx.getArgs();
        } else if (ex instanceof BizRuntimeException) {
            BizRuntimeException bizEx = (BizRuntimeException) ex;
            i18nCode = bizEx.getI18nCode();
            args = bizEx.getArgs();
        }
        if (serverI18NProperties.isEnabled() && StringUtils.isNotBlank(i18nCode)) {
            HttpServletRequest request = WebUtils.getHttpServletRequest();
            Assert.notNull(request, "request cannot be null");
            Locale locale = RequestContextUtils.getLocale(request);
            return getMessageSource().getMessage(i18nCode, args, message, locale);
        }
        return message;
    }

    /**
     * logException() 方法。
     * @param ex 异常对象。
     */
    protected void logException(Exception ex) {
        HttpServletRequest request = WebUtils.getHttpServletRequest();
        if (Objects.nonNull(request)) {
            log.error("URI : {} Request Fail. IP >> {} ", request.getRequestURI(), IpKit.getRemoteAddr(request));
        }
        log.error(ex.getMessage(), ex);
    }

    /**
     * 供独立使用场景创建异常处理器，默认关闭服务端国际化。
     */
    public GlobalExceptionHandler() {
        this(new NestedMessageSource(), new ServerI18nProperties());
    }

    /**
     * 使用指定的消息源和服务端国际化配置创建异常处理器。
     *
     * @param messageSource        用于解析本地化异常消息的消息源
     * @param serverI18NProperties 控制国际化和异常详情返回的服务端配置
     */
    public GlobalExceptionHandler(NestedMessageSource messageSource, ServerI18nProperties serverI18NProperties) {
        this.messageSource = messageSource;
        this.serverI18NProperties = serverI18NProperties;
    }

    /**
     * 将认证失败映射为未认证响应。
     *
     * @param exception 认证异常
     * @return 携带异常消息或默认说明的 401 响应
     */
    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public R<String> authenticationFailed(AuthenticationException exception) {
        String message = exception.getMessage();
        return ApiCode.UNAUTHORIZED.toResponse(StringUtils.isNotBlank(message) ? message : ApiCode.UNAUTHORIZED.getReason());
    }

    /**
     * 将授权失败映射为禁止访问响应。
     *
     * @param exception 授权异常
     * @return 携带异常消息或默认说明的 403 响应
     */
    @ExceptionHandler(AuthorizationException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public R<String> authorizationFailed(AuthorizationException exception) {
        String message = exception.getMessage();
        return ApiCode.FORBIDDEN.toResponse(StringUtils.isNotBlank(message) ? message : ApiCode.FORBIDDEN.getReason());
    }
}
