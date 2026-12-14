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
package io.ddd4j.web.core.auth;

/**
 * HTTP 请求的认证模式。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum AuthenticationMode {

    /**
     * 不解析也不校验认证信息。
     */
    DISABLED,

    /**
     * Bearer Token 可缺省，但携带后必须有效。
     */
    OPTIONAL,

    /**
     * 必须携带有效的 Bearer Token。
     */
    REQUIRED
}
