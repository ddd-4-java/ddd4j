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
package io.ddd4j.mq.integration;

/**
 * 应用层事件映射端口，由业务显式决定哪些领域事实可以公开以及如何形成稳定协议。
 *
 * @param <E> 输入领域事件或应用事件类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface IntegrationEventMapper<E> {

    /**
     * 将领域事实映射为独立、版本化的集成事件。
     *
     * @param event 输入事件
     * @return 集成事件信封
     */
    IntegrationEventEnvelope map(E event);
}
