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
package io.ddd4j.data.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import lombok.Getter;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 标准 Jakarta Persistence 审计实体基类。
 *
 * <p>本类型不依赖 Hibernate 或 Quarkus Panache。查询、分页与租户过滤由
 * Repository 适配器负责，持久化对象只承载映射和审计状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 4.0.0
 */
@MappedSuperclass
@Getter
public abstract class AuditEntityBase {

    /**
     * 创建者 ID，未提供操作人时为 0。
     */
    @Column(name = "created_by", nullable = false, updatable = false)
    protected long createdBy;

    /**
     * 创建时间。
     */
    @Column(name = "created_time", nullable = false, updatable = false)
    protected LocalDateTime createdTime;

    /**
     * 最近更新者 ID，未提供操作人时为 0。
     */
    @Column(name = "updated_by", nullable = false)
    protected long updatedBy;

    /**
     * 最后更新时间，首次插入且未显式赋值时为空。
     */
    @Column(name = "updated_time")
    protected LocalDateTime updatedTime;

    /**
     * 逻辑删除标记，0 表示未删除，1 表示已删除。
     */
    @Column(name = "deleted", nullable = false)
    protected byte deleted;

    /**
     * 将审计时间对齐到数据库列的精度。
     *
     * @return 表所使用的毫秒精度审计时间，业务表默认采用宿主本地时间
     */
    protected LocalDateTime auditTime() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * 首次持久化时补齐创建时间，保留调用方提供的审计值。
     */
    @PrePersist
    protected void onCreate() {
        if (Objects.isNull(createdTime)) {
            createdTime = auditTime();
        }
    }

    /**
     * 更新实体时刷新审计时间。
     */
    @PreUpdate
    protected void onUpdate() {
        updatedTime = auditTime();
    }

}
