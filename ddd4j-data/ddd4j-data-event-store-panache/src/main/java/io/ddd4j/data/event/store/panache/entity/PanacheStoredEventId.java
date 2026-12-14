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
package io.ddd4j.data.event.store.panache.entity;

import io.ddd4j.data.jpa.entity.TenantAwareId;

/**
 * Panache 与 JPA 共享同一种租户和雪花行标识。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class PanacheStoredEventId extends TenantAwareId {

    /**
     * Java 序列化兼容标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 供 ORM 实例化。
     */
    public PanacheStoredEventId() {
    }

    /**
     * 用事件行标识和租户标识构造复合主键。
     *
     * @param id       事件行标识
     * @param tenantId 流所属租户
     */
    public PanacheStoredEventId(Long id, String tenantId) {
        super(id, tenantId);
    }
}
