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
package io.ddd4j.web.webmvc.extension.web;

import jakarta.servlet.http.HttpServletRequest;
import org.pf4j.ExtensionPoint;
import org.pf4j.PluginRuntimeException;

import java.util.Map;

/**
 * 参数签名扩展点（Spring Web 适配）。
 *
 * <p>本扩展点位于 ddd4j-web-webmvc 模块，
 * 因为它使用 Servlet API，属于 Web 适配层职责。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ParamSignatureExtensionPoint extends ExtensionPoint {

    /**
     * 计算请求参数签名。
     *
     * @param request HTTP 请求
     * @param params  请求参数
     * @throws PluginRuntimeException 插件处理失败时抛出
     */
    void sign(HttpServletRequest request, Map<String, Object> params) throws PluginRuntimeException;

    /**
     * 查询应用密钥标识。
     *
     * @param appid 应用标识
     * @return 应用密钥标识
     */
    String getAppkey(String appid);

    /**
     * 查询应用密钥。
     *
     * @param appid 应用标识
     * @return 应用密钥
     */
    String getAppSecret(String appid);

}
