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
package io.ddd4j.data.event.store.jpa.entity;

import io.ddd4j.data.jpa.entity.TenantAwareId;

/**
 * 事件行的物理标识。聚合类型、聚合标识和流版本由租户内唯一键保护。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class StoredEventEntityId extends TenantAwareId {

    /**
     * 供 JPA 实例化。
     */
    public StoredEventEntityId() {
    }

    /**
     * 用事件行标识和租户标识构造复合主键。
     *
     * @param id       事件行雪花标识
     * @param tenantId 租户标识
     */
    public StoredEventEntityId(Long id, String tenantId) {
        super(id, tenantId);
    }
}
