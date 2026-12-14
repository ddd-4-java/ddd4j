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
package io.ddd4j.data.event.store.jpa.repository;

import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntityId;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;
import io.ddd4j.data.event.store.jpa.query.StoredEventQuery;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;

/**
 * 事件历史的 JPA 仓储。读取、计数、实体插入和模型映射沿用聚合仓储契约。
 *
 * <p>流版本与查询结果按当前租户隔离。事件只能通过事件存储追加，
 * 不允许通过通用仓储入口覆盖或删除历史。位置锁与位置分配在同一事务中操作全表，
 * 使不同租户的事件共享全局顺序。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface JpaStoredEventRepository
        extends JpaAggregateRepository<StoredEventRecord, StoredEventEntity, StoredEventQuery, StoredEventEntityId> {

    /**
     * 每批校验通过后锁定全表末行一次。空表首次追加的竞争由唯一约束裁决。
     */
    void lockLatestPosition();

    /**
     * 读取包含当前事务内已追加事件的全局最大位置并分配后继位置。
     *
     * @return 下一条事件的全局位置，空表从一开始
     */
    long nextPosition();
}
