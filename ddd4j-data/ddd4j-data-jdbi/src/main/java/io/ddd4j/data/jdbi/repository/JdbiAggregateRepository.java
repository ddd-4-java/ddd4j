package io.ddd4j.data.jdbi.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.kit.lang.StrKit;
import org.jdbi.v3.core.Handle;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.Optional;

/**
 * 使用调用方的 Jdbi Handle 和业务 SQL 实现同步聚合仓储。实例生命周期限于当前 Handle 与租户。
 *
 * @param <M> 领域聚合
 * @param <P> 持久化对象
 * @param <Q> 默认查询类型
 * @param <ID> 聚合标识
 */
public abstract class JdbiAggregateRepository<M extends AggregateRoot<ID>, P,
        Q extends Query<M>, ID extends Serializable> implements AggregateCrudRepository<M, ID>, DomainObjectMapper<M, P> {
    /** 业务 SQL 共用的调用方 Handle。 */
    protected Handle handle;
    /** 业务事务绑定的租户标识，同时用于写入与可见性判断。 */
    protected String tenantId;
    private Class<M> registeredModel;

    /** 供事务工厂创建空业务子类。 */
    protected JdbiAggregateRepository() {
    }

    /**
     * @param handle 调用方借出的 Handle，写入需要已有事务
     * @param tenantId 当前业务租户
     */
    protected JdbiAggregateRepository(Handle handle, String tenantId) {
        bindResource(handle, tenantId);
    }

    /**
     * 仅在创建实例时绑定一次事务资源，避免复用实例时切换租户。
     * @param handle 当前事务的驱动对象
     * @param tenantId 当前租户
     */
    protected final void bindResource(Handle handle, String tenantId) {
        if (Objects.nonNull(this.handle)) {
            throw new IllegalStateException("Repository already bound");
        }
        if (StrKit.isBlank(tenantId)) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        this.handle = Objects.requireNonNull(handle, "handle");
        this.tenantId = tenantId;
        registerToRegistry();
    }

    /** @return 由具体业务仓储声明的默认查询类型 */
    protected final Class<? extends Query<M>> resolveQueryClass() {
        return RepositoryRegistry.resolveQueryClass(getClass(), JdbiAggregateRepository.class, 2);
    }

    /** {@inheritDoc} */
    @Override
    public final void registerToRegistry() {
        registeredModel = RepositoryRegistry.registerMappings(this, resolveQueryClass());
    }

    /**
     * 在本次调用内使用聚合的 save/update/delete 等便利方法，退出后恢复原来的仓储。
     *
     * @param <T> 作用域操作的结果类型
     * @param action 在当前仓储作用域内执行的操作
     * @return 作用域回调的返回值
     */
    public <T> T withRepository(Supplier<T> action) {
        return RepositoryRegistry.withRepository(registeredModel, this, action);
    }

    /** {@inheritDoc} */
    @Override
    public Optional<M> findById(ID id) {
        return findDataById(id).map(this::toModel);
    }

    /** {@inheritDoc} */
    @Override
    public M save(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        requireTransaction();
        if (!assignedIds() && Objects.nonNull(aggregate.id())) {
            throw new IllegalStateException("New aggregate must not have a generated identity");
        }
        return afterWrite(aggregate, insertData(toPersistenceObject(aggregate)));
    }

    @Override
    public M insertOrUpdate(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return save(aggregate);
        }
        M updated = updateById(aggregate);
        if (Objects.isNull(updated)) {
            if (assignedIds()) {
                return save(aggregate);
            }
            throw new IllegalStateException("Aggregate identity is not visible");
        }
        return updated;
    }

    /** {@inheritDoc} */
    @Override
    public M updateById(M aggregate) {
        requireTransaction();
        return update(aggregate) == 0 ? null : afterWrite(aggregate, requiredData(aggregate.id()));
    }

    /** {@inheritDoc} */
    @Override
    public List<M> saveBatch(Collection<M> aggregates) {
        return List.copyOf(aggregates).stream().map(this::save).toList();
    }

    /** {@inheritDoc} */
    @Override
    public int updateBatchById(Collection<M> aggregates) {
        List<M> batch = List.copyOf(aggregates);
        if (batch.isEmpty()) {
            return 0;
        }
        requireTransaction();
        return batch.stream().mapToInt(this::update).sum();
    }

    @Override
    public boolean removeById(ID id) {
        return deleteDataById(id) > 0;
    }

    @Override
    public int insertOrUpdateBatch(Collection<M> aggregates) {
        List<M> batch = List.copyOf(aggregates);
        batch.forEach(this::insertOrUpdate);
        return batch.size();
    }

    /** {@inheritDoc} */
    @Override
    public void deleteById(ID id) {
        deleteDataById(id);
    }

    /** {@inheritDoc} */
    @Override
    public int deleteByIds(Collection<ID> ids) {
        return new LinkedHashSet<>(List.copyOf(ids)).stream().mapToInt(this::deleteDataById).sum();
    }

    /** {@inheritDoc} */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        return new LinkedHashSet<>(List.copyOf(ids)).stream().map(this::findById).flatMap(Optional::stream).toList();
    }

    /**
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象
     */
    public Optional<P> findDataById(ID id) {
        return Objects.isNull(id) ? Optional.empty() : findRow(id, tenantId);
    }

    /**
     * @param row 待新增的数据对象，租户及初始删除标记由仓储设置
     * @return 根据生成主键重新读取的数据对象
     */
    public P insertData(P row) {
        requireTransaction();
        Objects.requireNonNull(row, "row");
        return requiredData(insertRow(row, tenantId, now()));
    }

    /**
     * @param id 数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        Objects.requireNonNull(row, "row");
        requireTransaction();
        return writeData(id, row) == 0 ? Optional.empty() : Optional.of(requiredData(id));
    }

    /**
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    public int deleteDataById(ID id) {
        if (Objects.isNull(id)) {
            return 0;
        }
        requireTransaction();
        return deleteRow(id, tenantId, now());
    }

    /**
     * 按主键和租户查找未删除的行。
     *
     * @param id 聚合标识
     * @param tenantId 当前业务租户
     * @return 可见的业务行
     */
    protected abstract Optional<P> findRow(ID id, String tenantId);

    /**
     * @param aggregate 待持久化的聚合
     * @return 对应的持久化对象
     */
    public abstract P toPersistenceObject(M aggregate);

    /**
     * @param row 已读取的业务行
     * @return 对应的领域聚合
     */
    public abstract M toModel(P row);

    /**
     * @param row 待写入的数据
     * @param tenantId 当前仓储的租户
     * @param now 本次写入使用的审计时间
     * @return 插入后的主键
     */
    protected abstract ID insertRow(P row, String tenantId, LocalDateTime now);

    /**
     * 更新时使用仓储绑定的租户与显式主键作为条件，保留创建信息并排除已删除的行。
     *
     * @param id 聚合标识
     * @param row 需要写入的业务数据
     * @param tenantId 当前仓储的租户
     * @param now 本次写入使用的审计时间
     * @return 实际影响行数
     */
    protected abstract int updateRow(ID id, P row, String tenantId, LocalDateTime now);

    /**
     * @param id 聚合标识
     * @param tenantId 当前业务租户
     * @param updatedTime 标记删除的时间
     * @return 实际标记删除的行数
     */
    protected abstract int deleteRow(ID id, String tenantId, LocalDateTime updatedTime);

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
     * @param row 持久化行
     * @return 带有数据库写入结果的聚合
     */
    protected M afterWrite(M aggregate, P row) {
        return toModel(row);
    }

    private int update(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return 0;
        }
        return writeData(aggregate.id(), toPersistenceObject(aggregate));
    }

    private int writeData(ID id, P row) {
        if (Objects.isNull(id)) {
            return 0;
        }
        return updateRow(id, row, tenantId, now());
    }

    private P requiredData(ID id) {
        return findDataById(id).orElseThrow(() -> new IllegalStateException("Written aggregate could not be read"));
    }

    /** 写入前确认调用方已开启事务。 */
    protected final void requireTransaction() {
        if (!handle.isInTransaction()) {
            throw new IllegalStateException("A caller-managed Jdbi transaction is required");
        }
    }

    /** @return 与业务表时间精度一致的审计时间 */
    protected final LocalDateTime now() {
        return LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
