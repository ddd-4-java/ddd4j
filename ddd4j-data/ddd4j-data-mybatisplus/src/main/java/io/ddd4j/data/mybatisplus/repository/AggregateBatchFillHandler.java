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
package io.ddd4j.data.mybatisplus.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;

import java.util.List;

/**
 * 按批补充聚合读模型的业务处理器，每批用于一次或一小组关联查询，避免无界 N+1。
 *
 * @param <M> 聚合类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@FunctionalInterface
public interface AggregateBatchFillHandler<M extends AggregateRoot<?>> {

    /**
     * 处理一批聚合对象，失败必须原样抛出以阻止结果被误认为已完整填充。
     *
     * @param query  当前查询及租户上下文
     * @param models 当前批次的聚合对象，保持原查询顺序
     */
    void fill(Query<M> query, List<M> models);
}
