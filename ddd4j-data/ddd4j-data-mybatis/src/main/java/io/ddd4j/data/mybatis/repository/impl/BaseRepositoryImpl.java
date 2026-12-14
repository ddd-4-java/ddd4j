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
package io.ddd4j.data.mybatis.repository.impl;

import lombok.val;
import java.util.Collections;
import java.util.stream.Collectors;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.mybatis.repository.MybatisCrudMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.enhance.mapper.EnhanceMapper;
import org.apache.ibatis.executor.BatchExecutor;
import org.apache.ibatis.reflection.SystemMetaObject;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToIntFunction;

/**
 * 业务方入口基类（对齐 mybatisplus 模块的 BaseRepositoryImpl）。
 *
 * <p>普通业务仓储传入 {@link MybatisCrudMapper} 即可使用按主键的 CRUD。
 * 条件查询默认复用 Mapper 的 selectList SQL，复杂查询可覆盖 selectRows 与 countRows。</p>
 *
 * @param <MP> Mapper 类型（须继承 {@link EnhanceMapper}）
 * @param <M>  聚合根类型
 * @param <P>  持久化对象类型
 * @param <Q>  充血查询类型
 * @param <ID> 标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 4.0.0
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<MP extends EnhanceMapper<P>, M extends AggregateRoot<?>, P, Q extends Query<M>, ID extends Serializable>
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
        return Objects.isNull(id) ? Optional.empty() : Optional.ofNullable(baseMapper.selectById(id));
    }

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待插入的数据对象
     * @return 按 Mapper 配置回填生成主键的数据对象
     */
    public P insertData(P row) {
        requireBusinessCrud();
        return insertRow(Objects.requireNonNull(row, "row"));
    }

    /**
     * 按主键更新数据对象的可写业务字段。
     *
     * @param id  数据对象主键
     * @param row 提供可写业务字段的数据对象
     * @return 更新后的数据对象，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        requireBusinessCrud();
        Objects.requireNonNull(row, "row");
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        val rowMetadata = SystemMetaObject.forObject(row);
        String key = persistenceIdProperty();
        Object originalId = rowMetadata.getValue(key);
        int updated;
        try {
            rowMetadata.setValue(key, id);
            updateFill(row);
            updated = baseMapper.updateById(row);
        } finally {
            rowMetadata.setValue(key, originalId);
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
        return Objects.isNull(id) ? 0 : deleteRow(id);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected int deleteRow(ID id) {
        if (baseMapper instanceof MybatisCrudMapper<?>) {
            MybatisCrudMapper<?> mapper = (MybatisCrudMapper<?>) baseMapper;
            return mapper.deleteById(id);
        }
        throw new UnsupportedOperationException("Bind delete SQL through MybatisCrudMapper or override deleteRow");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected int deleteRows(Collection<ID> ids) {
        return ids.stream().filter(Objects::nonNull).distinct().mapToInt(this::deleteRow).sum();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected List<P> selectRows(Query<M> query, long offset, long limit) {
        if (Objects.isNull(query)) {
            return baseMapper.selectList().stream().skip(offset).limit(limit < 0 ? Long.MAX_VALUE : limit).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        }
        return super.selectRows(query, offset, limit);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected long countRows(Query<M> query) {
        return Objects.isNull(query) ? selectRows(null, 0, -1).size() : super.countRows(query);
    }

}
