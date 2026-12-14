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
package io.ddd4j.core.subject;

/**
 * 支持将当前会话操作绑定到单个请求凭证的认证后端。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TokenScopedSubject extends Subject {

    /**
     * 为已验签的请求创建独立会话视图。后续读取仍须检查凭证是否已注销。
     *
     * @param token 本次请求提交且已由本后端校验的令牌
     * @return 可随请求跨线程传递的主体
     */
    Subject forToken(String token);
}
