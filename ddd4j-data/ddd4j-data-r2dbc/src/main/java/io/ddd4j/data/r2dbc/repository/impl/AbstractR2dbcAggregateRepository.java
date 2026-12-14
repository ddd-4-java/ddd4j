package io.ddd4j.data.r2dbc.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AbstractAggregateRepository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.ddd4j.kit.lang.StrKit;
import io.r2dbc.spi.Connection;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * 借用调用方的事务连接，通过响应式 SQL 持久化当前聚合状态。批量写入顺序使用同一连接。
 *
 * @param <M>  领域聚合
 * @param <P>  持久化对象
 * @param <Q>  默认查询类型
 * @param <ID> 聚合标识
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class AbstractR2dbcAggregateRepository<M extends AggregateRoot<ID>, P,
        Q extends Query<M>, ID extends Serializable>
        extends AbstractAggregateRepository<M, P, Q, ID>
        implements R2dbcAggregateRepository<M, P, Q, ID> {
    /**
     * 供业务 SQL 使用的调用方连接。
     */
    protected Connection connection;
    /**
     * 业务事务绑定的租户标识，同时用于写入与可见性判断。
     */
    protected String tenantId;

    /**
     * 供事务工厂创建空业务子类。
     */
    protected AbstractR2dbcAggregateRepository() {
    }

    /**
     * 选择事务内的业务仓储或专用存储。
     *
     * @param scope 注册与操作范围
     */
    protected AbstractR2dbcAggregateRepository(Scope scope) {
        super(scope);
    }

    /**
     * 在调用方提供的连接上初始化响应式聚合仓储。
     *
     * @param connection 调用方负责生命周期的连接，写入时应关闭自动提交并开启事务
     * @param tenantId   当前业务租户
     */
    protected AbstractR2dbcAggregateRepository(Connection connection, String tenantId) {
        bindResource(connection, tenantId);
    }

    /**
     * 按查询所属模型在订阅时查找仓储，不跨连接缓存实例。
     *
     * @param queryType      业务查询类型
     * @param repositoryType 期望的响应式仓储类型
     * @param <R>            响应式仓储
     * @return 当前订阅的仓储，缺少绑定时发出错误信号
     */
    public static <R extends R2dbcAggregateRepository<?, ?, ?, ?>> Mono<R> repositoryForQuery(
            Class<? extends Query<?>> queryType, Class<R> repositoryType) {
        return R2dbcAggregateRepository.repositoryForQuery(queryType, repositoryType);
    }

    /**
     * 仅在创建实例时绑定一次事务资源，避免复用实例时切换租户。
     *
     * @param connection 当前事务的驱动对象
     * @param tenantId   当前租户
     */
    protected final void bindResource(Connection connection, String tenantId) {
        requireBusinessCrud();
        if (Objects.nonNull(this.connection)) {
            throw new IllegalStateException("Repository already bound");
        }
        if (StrKit.isBlank(tenantId)) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        this.connection = Objects.requireNonNull(connection, "connection");
        this.tenantId = tenantId;
        registerToRegistry();
    }

    /**
     * 通过 {@code publisher.contextWrite(repository::withRepository)} 绑定当前订阅。
     *
     * @param context 外层订阅上下文
     * @return 仅当前上游可见的仓储作用域
     */
    public final Context withRepository(Context context) {
        return context.put(RepositoryRegistry.key(modelClass), this);
    }

    /**
     * 按标识加载当前租户可见的聚合。
     *
     * @param id 聚合标识
     * @return 当前租户可见的聚合，未找到返回空信号
     */
    public Mono<M> findById(ID id) {
        return findDataById(id).map(this::toModel);
    }

    /**
     * 查询可见聚合，未命中时完成而不发出元素。
     *
     * @param id 主键
     * @return 可见的聚合，未命中时为空
     */
    public Mono<M> getById(ID id) {
        return findById(id);
    }

    /**
     * 按调用方事务保存带生成标识的聚合。
     *
     * @param aggregate 待持久化的聚合
     * @return 持久化后的聚合
     */
    public Mono<M> saveOrUpdate(M aggregate) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            Objects.requireNonNull(aggregate, "aggregate");
            if (Objects.isNull(aggregate.id())) {
                return save(aggregate);
            }
            return updateById(aggregate).switchIfEmpty(Mono.defer(() -> assignedIds() ? save(aggregate)
                    : Mono.error(new IllegalStateException("Aggregate identity is not visible"))));
        });
    }

    /**
     * 顺序写入同一事务连接并返回处理数。
     *
     * @param aggregates 待处理的聚合集合
     * @return 实际处理的聚合数量
     */
    public Mono<Integer> saveOrUpdateBatch(Collection<M> aggregates) {
        return Flux.defer(() -> {
                    requireBusinessCrud();
                    return Flux.fromIterable(ImmutableList.copyOf(aggregates)).concatMap(this::saveOrUpdate);
                })
                .count().map(Math::toIntExact);
    }

    /**
     * 按标识集合查询当前租户的可见聚合。
     *
     * @param ids 待处理的主键集合
     * @return 指定主键中可见的聚合
     */
    public Flux<M> listByIds(Collection<ID> ids) {
        return findByIds(ids);
    }

    /**
     * 查询当前租户的全部可见聚合。
     *
     * @return 当前租户可见的聚合
     */
    public abstract Flux<M> list();

    /**
     * 删除实际命中时发出 true。
     *
     * @param id 主键
     * @return 命中并删除时为 true
     */
    public Mono<Boolean> removeById(ID id) {
        return deleteDataById(id).map(count -> count > 0);
    }

    /**
     * 批量删除中至少一条命中时发出 true。
     *
     * @param ids 待处理的主键集合
     * @return 至少删除一条记录时为 true
     */
    public Mono<Boolean> removeByIds(Collection<ID> ids) {
        return deleteByIds(ids).map(count -> count > 0);
    }

    /**
     * 新增聚合。默认由数据库生成主键，业务主键模式要求聚合提供标识。
     *
     * @param aggregate 待保存聚合
     * @return 保存后的聚合
     */
    public Mono<M> save(M aggregate) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            requireTransaction();
            Objects.requireNonNull(aggregate, "aggregate");
            if (!assignedIds() && Objects.nonNull(aggregate.id())) {
                return Mono.error(new IllegalStateException("New aggregate must not have a generated identity"));
            }
            return insertData(toPersistenceObject(aggregate)).map(row -> afterWrite(aggregate, row));
        });
    }

    /**
     * 根据标识更新已存在的聚合。
     *
     * @param aggregate 待更新聚合
     * @return 更新后的聚合，未命中返回空信号
     */
    public Mono<M> updateById(M aggregate) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            requireTransaction();
            return update(aggregate).flatMap(count -> count == 0 ? Mono.empty() : requiredData(aggregate.id()).map(row -> afterWrite(aggregate, row)));
        });
    }

    /**
     * 按输入顺序批量保存聚合。
     *
     * @param aggregates 待保存聚合
     * @return 按输入顺序返回保存结果
     */
    public Flux<M> saveBatch(Collection<M> aggregates) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return Flux.fromIterable(ImmutableList.copyOf(aggregates)).concatMap(this::save);
        });
    }

    /**
     * 对每个聚合按主键更新并累加命中行数。
     *
     * @param aggregates 待更新聚合
     * @return 受影响行数，缺失与其他租户的记录计 0
     */
    public Mono<Integer> updateBatchById(Collection<M> aggregates) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            List<M> batch = ImmutableList.copyOf(aggregates);
            if (batch.isEmpty()) {
                return Mono.just(0);
            }
            requireTransaction();
            return Flux.fromIterable(batch).concatMap(this::update).reduce(0, Integer::sum);
        });
    }

    /**
     * 批量读取当前租户可见的聚合并恢复请求顺序。
     *
     * @param ids 数据对象主键集合，重复主键只查询一次
     * @return 按输入顺序返回当前租户可见的聚合
     */
    public Flux<M> findByIds(Collection<ID> ids) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return Flux.fromIterable(new LinkedHashSet<>(ImmutableList.copyOf(ids))).concatMap(this::findById);
        });
    }

    /**
     * 对当前租户可见的记录执行批量逻辑删除。
     *
     * @param ids 数据对象主键集合
     * @return 逻辑删除命中的行数
     */
    public Mono<Integer> deleteByIds(Collection<ID> ids) {
        return Flux.defer(() -> {
                    requireBusinessCrud();
                    return Flux.fromIterable(new LinkedHashSet<>(ImmutableList.copyOf(ids))).concatMap(this::deleteById);
                })
                .reduce(0, Integer::sum);
    }

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象，未命中返回空信号
     */
    public Mono<P> findDataById(ID id) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            return Objects.isNull(id) ? Mono.empty() : findRow(id, tenantId);
        });
    }

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待新增的数据对象，租户及初始删除标记在订阅时由仓储设置
     * @return 根据生成主键重新读取的数据对象
     */
    public Mono<P> insertData(P row) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            requireTransaction();
            Objects.requireNonNull(row, "row");
            return insertRow(row, tenantId, now()).flatMap(this::requiredData);
        });
    }

    /**
     * 按主键更新数据对象的可写业务字段。
     *
     * @param id  数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空信号
     */
    public Mono<P> updateDataById(ID id, P row) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            requireTransaction();
            Objects.requireNonNull(row, "row");
            return writeData(id, row).flatMap(count -> count == 0 ? Mono.empty() : requiredData(id));
        });
    }

    /**
     * 按主键删除记录。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    public Mono<Integer> deleteById(ID id) {
        return deleteDataById(id);
    }

    /**
     * 按主键删除仓储可见的数据行。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    public Mono<Integer> deleteDataById(ID id) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            if (Objects.isNull(id)) {
                return Mono.just(0);
            }
            requireTransaction();
            return deleteRow(id, tenantId, now());
        });
    }

    /**
     * 按租户和主键查找未删除的数据行。
     *
     * @param id       聚合标识
     * @param tenantId 当前业务租户
     * @return 未删除的业务行
     */
    protected abstract Mono<P> findRow(ID id, String tenantId);

    /**
     * 将聚合映射为待持久化的行对象。
     *
     * @param aggregate 待持久化聚合
     * @return 对应持久化对象
     */
    public abstract P toPersistenceObject(M aggregate);

    /**
     * 从持久化对象恢复领域聚合。
     *
     * @param row 已读取的业务行
     * @return 领域聚合
     */
    public abstract M toModel(P row);

    /**
     * 为待写入的数据行绑定租户和创建审计信息。
     *
     * @param row      待写入的数据
     * @param tenantId 当前仓储的租户
     * @param now      本次写入使用的审计时间
     * @return 数据库生成的主键
     */
    protected abstract Mono<ID> insertRow(P row, String tenantId, LocalDateTime now);

    /**
     * 更新指定标识且属于当前租户的活动记录，创建字段由原值保留。
     *
     * @param id       聚合标识
     * @param row      待写入对象
     * @param tenantId 当前仓储的租户
     * @param now      本次写入使用的审计时间
     * @return 受影响行数
     */
    protected abstract Mono<Integer> updateRow(ID id, P row, String tenantId, LocalDateTime now);

    /**
     * 标记业务行已删除并记录更新时间。
     *
     * @param id          聚合标识
     * @param tenantId    当前业务租户
     * @param updatedTime 标记删除的时间
     * @return 实际标记删除的行数
     */
    protected abstract Mono<Integer> deleteRow(ID id, String tenantId, LocalDateTime updatedTime);

    /**
     * 使用业务侧主键的具体仓储可在新增时写入已有标识。
     *
     * @return 使用聚合分配的主键时为 true
     */
    protected boolean assignedIds() {
        return false;
    }

    /**
     * 按持久化结果补齐聚合；使用独立行类型时通过领域映射重新构造。
     *
     * @param aggregate 待持久化的聚合
     * @param row       持久化行
     * @return 带有数据库写入结果的聚合
     */
    protected M afterWrite(M aggregate, P row) {
        return toModel(row);
    }

    /**
     * 按聚合标识更新当前租户的业务行。
     *
     * @param aggregate 本次操作的领域聚合
     * @return 本次更新的影响行数
     */
    private Mono<Integer> update(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return Mono.just(0);
        }
        return writeData(aggregate.id(), toPersistenceObject(aggregate));
    }

    /**
     * 通过数据对象的主键执行行更新。
     *
     * @param id  业务记录的主键
     * @param row 待映射的数据行
     * @return 影响行数，主键为空时为零
     */
    private Mono<Integer> writeData(ID id, P row) {
        if (Objects.isNull(id)) {
            return Mono.just(0);
        }
        return updateRow(id, row, tenantId, now());
    }

    /**
     * 写入后回读数据，缺少结果时终止调用链。
     *
     * @param id 业务记录的主键
     * @return 已写入的数据对象或回读失败信号
     */
    private Mono<P> requiredData(ID id) {
        return findDataById(id).switchIfEmpty(Mono.error(new IllegalStateException("Written aggregate could not be read")));
    }

    /**
     * 写入前确认调用方已开启事务。
     */
    protected final void requireTransaction() {
        if (connection.isAutoCommit()) {
            throw new IllegalStateException("R2DBC writes require a transaction connection with auto-commit disabled");
        }
    }

    /**
     * 获取与业务表精度一致的写入时间。
     *
     * @return 与业务表时间精度一致的审计时间
     */
    protected final LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
