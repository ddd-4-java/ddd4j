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

package io.ddd4j.web.core.context;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.web.core.version.ApiVersion;

import java.util.Locale;
import java.util.Objects;

/**
 * HTTP 请求在 ddd4j 内部的框架无关表示。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class WebRequestContext {

    /**
     * 当前请求的标识。
     */
    private final String requestId;
    /**
     * 用于关联一条调用链的跟踪标识。
     */
    private final String traceId;
    /**
     * 当前业务数据所属的租户标识。
     */
    private final String tenantId;
    /**
     * 当前请求中用于认证的 Authorization 头原值。
     */
    private final String authorization;
    /**
     * 当前请求使用的语言及区域配置。
     */
    private final Locale locale;
    /**
     * 根据原生连接和可信转发头解析的客户端地址。
     */
    private final String clientIp;
    /**
     * 当前 HTTP 请求的方法。
     */
    private final String method;
    /**
     * 当前框架解析出的请求路径。
     */
    private final String path;

    /**
     * 请求解析出的 API 版本，未启用版本解析或解析未接线时为 null。
     */
    private final ApiVersion apiVersion;

/**
 * HTTP 请求在 ddd4j 内部的框架无关表示。
 * @param requestId 请求标识
 * @param traceId 链路追踪标识
 * @param tenantId 租户标识
 * @param authorization 授权信息
 * @param locale 区域与语言设置
 * @param clientIp 字符串参数
 * @param method 方法
 * @param path 路径
 */

    /**
     * 未携带 API 版本的兼容构造器：委托九参构造器并传入 null 版本，
     * 旧调用方行为与接线前完全一致。
     *
     * @param requestId     请求标识
     * @param traceId       链路追踪标识
     * @param tenantId      租户标识
     * @param authorization 授权信息
     * @param locale        区域与语言设置
     * @param clientIp      客户端 IP
     * @param method        HTTP 方法
     * @param path          路径
     */
    public WebRequestContext(String requestId, String traceId, String tenantId, String authorization,
                             Locale locale, String clientIp, String method, String path) {
        this(requestId, traceId, tenantId, authorization, locale, clientIp, method, path, null);
    }

    /**
     * 携带 API 版本的完整构造器。
     *
     * @param requestId     请求标识
     * @param traceId       链路追踪标识
     * @param tenantId      租户标识
     * @param authorization 授权信息
     * @param locale        区域与语言设置
     * @param clientIp      客户端 IP
     * @param method        HTTP 方法
     * @param path          路径
     * @param apiVersion    请求解析出的 API 版本，可为 null（未接线时）
     */
    @JsonCreator
    public WebRequestContext(@JsonProperty("requestId") String requestId, @JsonProperty("traceId") String traceId,
                             @JsonProperty("tenantId") String tenantId, @JsonProperty("authorization") String authorization,
                             @JsonProperty("locale") Locale locale, @JsonProperty("clientIp") String clientIp,
                             @JsonProperty("method") String method, @JsonProperty("path") String path,
                             @JsonProperty("apiVersion") ApiVersion apiVersion) {
        this.requestId = StrKit.isBlank(requestId) ? null : requestId;
        this.traceId = StrKit.isBlank(traceId) ? this.requestId : traceId;
        this.tenantId = tenantId;
        this.authorization = authorization;
        this.locale = Objects.isNull(locale) ? Locale.getDefault() : locale;
        this.clientIp = clientIp;
        this.method = StrKit.isBlank(method) ? null : method.toUpperCase(Locale.ROOT);
        this.path = StrKit.isBlank(path) ? "/" : path;
        this.apiVersion = apiVersion;
    }

    /**
     * 获取请求标识。
     *
     * @return 请求标识
     */
    public String requestId() {
        return requestId;
    }

    /**
     * 获取追踪标识。
     *
     * @return 追踪标识
     */
    public String traceId() {
        return traceId;
    }

    /**
     * 获取租户标识。
     *
     * @return 租户标识
     */
    public String tenantId() {
        return tenantId;
    }

    /**
     * 将宿主授权异常映射为禁止访问响应。
     *
     * @return 授权头
     */
    public String authorization() {
        return authorization;
    }

    /**
     * 获取语言区域。
     *
     * @return 语言区域
     */
    public Locale locale() {
        return locale;
    }

    /**
     * 获取客户端 IP。
     *
     * @return 客户端 IP
     */
    public String clientIp() {
        return clientIp;
    }

    /**
     * 获取 HTTP 方法。
     *
     * @return HTTP 方法
     */
    public String method() {
        return method;
    }

    /**
     * 获取请求路径。
     *
     * @return 请求路径
     */
    public String path() {
        return path;
    }

    /**
     * 请求解析出的 API 版本（函数式风格访问器）。
     *
     * @return API 版本，未接线或未携带时为 null
     */
    @JsonProperty("apiVersion")
    public ApiVersion apiVersion() {
        return apiVersion;
    }

    /**
     * 请求解析出的 API 版本（JavaBean 风格访问器）。
     *
     * @return API 版本，未接线或未携带时为 null
     */
    public ApiVersion getApiVersion() {
        return apiVersion;
    }

    /**
     * 获取请求标识。
     *
     * @return 请求标识
     */
    public String getRequestId() {
        return requestId;
    }

    /**
     * 获取追踪标识。
     *
     * @return 追踪标识
     */
    public String getTraceId() {
        return traceId;
    }

    /**
     * 获取租户标识。
     *
     * @return 租户标识
     */
    public String getTenantId() {
        return tenantId;
    }

    /**
     * 获取授权头。
     *
     * @return 授权头
     */
    public String getAuthorization() {
        return authorization;
    }

    /**
     * 获取语言区域。
     *
     * @return 语言区域
     */
    public Locale getLocale() {
        return locale;
    }

    /**
     * 获取客户端 IP。
     *
     * @return 客户端 IP
     */
    public String getClientIp() {
        return clientIp;
    }

    /**
     * 获取 HTTP 方法。
     *
     * @return HTTP 方法
     */
    public String getMethod() {
        return method;
    }

    /**
     * 获取请求路径。
     *
     * @return 请求路径
     */
    public String getPath() {
        return path;
    }

    /**
     * 判断当前请求上下文与指定对象是否相等：八个基础字段加可选 {@code apiVersion} 全部参与比较。
     *
     * @param o 待比较的对象
     * @return 与指定对象相等返回 {@code true}，否则返回 {@code false}
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof WebRequestContext)) {
            return false;
        }
        WebRequestContext that = (WebRequestContext) o;
        return Objects.equals(requestId, that.requestId)
                && Objects.equals(traceId, that.traceId)
                && Objects.equals(tenantId, that.tenantId)
                && Objects.equals(authorization, that.authorization)
                && Objects.equals(locale, that.locale)
                && Objects.equals(clientIp, that.clientIp)
                && Objects.equals(method, that.method)
                && Objects.equals(path, that.path)
                && Objects.equals(apiVersion, that.apiVersion);
    }

    /**
     * 返回请求上下文的哈希码：八个基础字段加可选 {@code apiVersion} 全部参与计算。
     *
     * @return 请求上下文的哈希码
     */
    @Override
    public int hashCode() {
        int result = Objects.hashCode(requestId);
        result = 31 * result + Objects.hashCode(traceId);
        result = 31 * result + Objects.hashCode(tenantId);
        result = 31 * result + Objects.hashCode(authorization);
        result = 31 * result + Objects.hashCode(locale);
        result = 31 * result + Objects.hashCode(clientIp);
        result = 31 * result + Objects.hashCode(method);
        result = 31 * result + Objects.hashCode(path);
        result = 31 * result + Objects.hashCode(apiVersion);
        return result;
    }

    /**
     * 返回请求上下文的字符串表示，包含解析出的 {@code apiVersion}。
     *
     * @return 形如 {@code WebRequestContext[... , apiVersion=...]} 的字符串
     */
    @Override
    public String toString() {
        return "WebRequestContext[requestId=" + requestId + ", traceId=" + traceId + ", tenantId=" + tenantId + ", authorization=" + authorization + ", locale=" + locale + ", clientIp=" + clientIp + ", method=" + method + ", path=" + path + ", apiVersion=" + apiVersion + "]";
    }
}
