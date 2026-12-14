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
package io.ddd4j.core.ddd.event;

import java.io.Serializable;

/**
 * 领域实体标识的最小契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface EntityId extends Serializable {

    /**
     * 返回实体类型。
     *
     * @return 实体类型
     */
    EntityType getType();

    /**
     * 返回不包含类型前缀的标识值。
     *
     * @return 标识值
     */
    String asString();

    /**
     * 返回包含类型前缀的稳定标识值。
     *
     * @return 类型化标识值
     */
    String asTypedString();

}
