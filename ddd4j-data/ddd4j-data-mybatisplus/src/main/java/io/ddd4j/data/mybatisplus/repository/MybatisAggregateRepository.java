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

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;

/**
 * MyBatis-Plus 业务聚合和专用存储的类型契约。通用实现由 {@link BaseRepositoryImpl} 提供。
 *
 * @param <MP> 框架 Mapper 类型
 * @param <M>  聚合或持久化记录模型
 * @param <P>  持久化行
 * @param <Q>  行查询类型
 * @param <ID> 行标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface MybatisAggregateRepository<MP extends BaseMapper<P>, M extends AggregateRoot<ID>, P, Q extends Query<M>, ID extends Serializable>
        extends AggregateCrudRepository<M, ID>, DomainObjectMapper<M, P> {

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

    /**
     * 配置可选的批量聚合填充处理器及最大批次大小。
     *
     * @param handler       实际批量加载与填充逻辑
     * @param fillBatchSize 单批最大数量，必须为正数
     */
    void setBatchFillHandler(AggregateBatchFillHandler<M> handler, int fillBatchSize);

    /**
     * 创建带租户/系统隔离的 {@link QueryWrapper}（CQRS 读侧复杂查询入口）。
     *
     * <pre>{@code
     * QueryWrapper<UserPO> wrapper = repo.queryWrapper()
     *     .select("id", "name", "phone")
     *     .eq("status", "ACTIVE")
     *     .like("name", "张")
     *     .ge("create_time", startTime)
     *     .orderByDesc("create_time")
     *     .last("LIMIT 10");
     * List<UserPO> list = repo.getBaseMapper().selectList(wrapper);
     * }</pre>
     *
     * @return 已注入租户/系统条件的 QueryWrapper
     */
    QueryWrapper<P> queryWrapper();

    /**
     * 创建带租户/系统隔离的 {@link QueryWrapper}（忽略租户隔离）。
     *
     * @return 已注入系统条件但忽略租户的 QueryWrapper
     */
    QueryWrapper<P> queryWrapperIgnoreTenant();

    /**
     * 按业务键更新聚合根。
     *
     * @param model 聚合根模型
     * @return 是否更新成功
     */
    boolean updateByKey(M model);

    /**
     * 按业务键批量更新；每次写入均使用业务键 Wrapper 和现有更新填充。
     *
     * <p>本方法只负责持久化编排，不承诺跨语句原子性；调用方需要整批原子时必须
     * 在应用服务事务中调用，任一更新失败会返回 false。</p>
     *
     * @param models 待更新聚合，最多 100 条
     * @return 全部更新成功时为 true；空集合或存在未命中时为 false
     */
    boolean updateByKey(Collection<? extends M> models);

    /**
     * 按业务键删除，保留业务键 Wrapper 中的租户与系统条件。
     *
     * @param key 业务键，不能为 null 或空白字符串
     * @return 删除影响记录数大于零时为 true
     */
    boolean deleteByKey(Serializable key);

    /**
     * 按业务键集合删除，最多 100 个键；空集合返回 false 且不执行 SQL。
     *
     * @param keys 业务键集合
     * @return 删除影响记录数大于零时为 true
     */
    boolean deleteByKeys(Collection<Serializable> keys);

    /**
     * 按业务键查询聚合根。
     *
     * @param key 业务键
     * @return 匹配的聚合根
     */
    M getByKey(String key);

    /**
     * 按业务键批量查询聚合根。
     *
     * @param keys 业务键列表
     * @return 匹配的聚合根列表
     */
    List<M> listByKey(List<Serializable> keys);
}
