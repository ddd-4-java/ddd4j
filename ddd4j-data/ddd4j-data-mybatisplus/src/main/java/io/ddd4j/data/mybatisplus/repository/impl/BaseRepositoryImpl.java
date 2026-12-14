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
package io.ddd4j.data.mybatisplus.repository.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.executor.BatchExecutor;

import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * 业务仓储的统一继承入口，公共实现由 {@link AbstractMybatisAggregateRepository} 提供。
 *
 * <p>泛型解析、领域 CRUD、批量操作和查询注册继承父类。
 * 数据对象的写入、填充和逻辑删除沿用 MyBatis-Plus 映射。
 *
 * <pre>{@code
 * public class OrderRepositoryImpl
 *         extends BaseRepositoryImpl<OrderMapper, Order, OrderPO, OrderQuery, Long>
 *         implements OrderRepository {
 * }
 * }</pre>
 *
 * @param <MP> MyBatis-Plus Mapper 类型
 * @param <M>  聚合根类型，主键类型必须与 ID 相同
 * @param <P>  持久化对象类型
 * @param <Q>  领域查询类型
 * @param <ID> 聚合根标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<MP extends BaseMapper<P>, M extends AggregateRoot<ID>, P, Q extends Query<M>, ID extends Serializable>
        extends AbstractMybatisAggregateRepository<MP, M, P, Q, ID> {

    /**
     * 创建按专用协议读写的仓储。仅登记类型，禁止把事务资源注册为全局业务仓储。
     *
     * @param scope 专用存储的作用域
     */
    protected BaseRepositoryImpl(Scope scope) {
        super(scope);
        if (isStorageRepository()) {
            registerToRegistry();
        }
    }

    /**
     * 供宿主在构造后注入 Mapper。
     */
    protected BaseRepositoryImpl() {
        super();
    }

    /**
     * 绑定聚合仓储读写业务行所需的持久化组件。
     *
     * @param baseMapper 绑定到宿主 SQL 会话的 Mapper
     */
    protected BaseRepositoryImpl(MP baseMapper) {
        super(baseMapper);
    }

    /**
     * 返回会话的实际写入计数，便于调用方在需要立即确认时回滚到保存点。
     *
     * @param row    当前协议的写入行
     * @param insert 已绑定当前会话的语句
     * @return Mapper 返回的计数，批处理时包含延迟执行标记
     */
    protected final int insertImmediate(P row, ToIntFunction<P> insert) {
        return insert.applyAsInt(Objects.requireNonNull(row, "row"));
    }

    /**
     * 在已选定的会话中写入一行，保留 MyBatis 批处理的延迟计数语义。
     *
     * @param row    由专用协议准备的行
     * @param insert 当前会话的插入语句
     * @return 已交给 Mapper 的行
     */
    protected final P insertData(P row, ToIntFunction<P> insert) {
        int affected = insertImmediate(row, insert);
        if (affected != 1 && affected != BatchExecutor.BATCH_UPDATE_RETURN_VALUE) {
            throw new IllegalStateException("Expected one inserted row, got " + affected);
        }
        return row;
    }

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id 数据对象主键
     * @return 可见的数据对象，未命中返回空
     */
    public Optional<P> findDataById(ID id) {
        requireBusinessCrud();
        return Objects.isNull(id) ? Optional.empty() : Optional.ofNullable(getBaseMapper().selectById(id));
    }

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待插入的数据对象
     * @return 按 Mapper 配置回填生成主键的数据对象
     */
    public P insertData(P row) {
        requireBusinessCrud();
        Objects.requireNonNull(row, "row");
        insertFill(row);
        getBaseMapper().insert(row);
        return row;
    }

    /**
     * 按主键更新数据对象的可写业务字段。
     *
     * @param id  数据对象主键
     * @param row 提供可写业务字段的数据对象，空值由字段更新策略处理
     * @return 更新后的数据对象，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        requireBusinessCrud();
        Objects.requireNonNull(row, "row");
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        TableInfo table = tableInfo();
        String key = table.getKeyProperty();
        Object originalId = table.getPropertyValue(row, key);
        int updated;
        try {
            table.setPropertyValue(row, key, id);
            updateFill(row);
            updated = getBaseMapper().updateById(row);
        } finally {
            table.setPropertyValue(row, key, originalId);
        }
        return updated == 0 ? Optional.empty() : findDataById(id);
    }

    /**
     * 按主键删除仓储可见的数据行。
     *
     * @param id 数据对象主键
     * @return 本次删除影响的行数
     */
    public int deleteDataById(ID id) {
        requireBusinessCrud();
        return Objects.isNull(id) ? 0 : getBaseMapper().deleteById(id);
    }
}
