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
package io.ddd4j.data.mybatis.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.data.mybatis.repository.impl.BaseRepositoryImpl;
import org.apache.ibatis.enhance.mapper.EnhanceMapper;

import java.io.Serializable;
import java.util.*;

/**
 * MyBatis 业务聚合和专用存储的类型契约。通用实现由 {@link BaseRepositoryImpl} 提供。
 *
 * @param <MP> 框架 Mapper 类型
 * @param <M> 聚合或持久化记录模型
 * @param <P> 持久化行
 * @param <Q> 行查询类型
 * @param <ID> 行标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisAggregateRepository<MP extends EnhanceMapper<P>, M extends AggregateRoot<?>, P, Q extends Query<M>, ID extends Serializable>
        extends AggregateCrudRepository<M, ID>, DomainObjectMapper<M, P>, Serializable {

    /**
     * 获取当前业务 Mapper。
     *
     * @return 已绑定的 Mapper
     */
    MP getBaseMapper();

    /**
     * 绑定业务 Mapper 并登记仓储。
     *
     * @param baseMapper 业务 Mapper
     */
    void setBaseMapper(MP baseMapper);
}
