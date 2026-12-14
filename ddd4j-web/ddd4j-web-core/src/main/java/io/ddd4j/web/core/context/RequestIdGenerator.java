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

import java.util.UUID;

/**
 * 为缺失请求标识的请求生成服务端标识。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface RequestIdGenerator {

    /**
     * 创建基于随机 UUID 的请求标识生成器。
     *
     * @return 以随机 UUID 作为标识的生成器实现
     */
    static RequestIdGenerator uuid() {
        // 首次 UUID 随机数初始化在生成器创建时完成，避免首个请求承担初始化延迟。
        UUID.randomUUID();
        return () -> UUID.randomUUID().toString();
    }

    /**
     * 生成一个请求标识。
     *
     * @return 生成得到的请求标识字符串
     */
    String generate();
}
