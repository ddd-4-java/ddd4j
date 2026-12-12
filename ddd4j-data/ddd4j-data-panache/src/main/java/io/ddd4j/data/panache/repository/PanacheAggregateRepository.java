package io.ddd4j.data.panache.repository;

import io.ddd4j.data.panache.transaction.PanacheTransactions;
import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableList;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AbstractAggregateRepository;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.data.panache.entity.TenantAwareEntity;
import io.ddd4j.kit.lang.StrKit;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import javax.persistence.LockModeType;

import java.io.Serializable;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 使用宿主已装配的 Panache 仓储持久化当前聚合状态。租户由应用传入，事务由调用方界定。
 *
 * @param <M> 领域聚合
 * @param <P> 持久化实体
 * @param <Q> 默认查询类型
 * @param <ID> 聚合标识
 */
public abstract class PanacheAggregateRepository<M extends AggregateRoot<ID>, P extends TenantAwareEntity,
        Q extends Query<M>, ID extends Serializable>
        extends AbstractAggregateRepository<M, P, Q, ID>
        implements AggregateCrudRepository<M, ID> {
    /** 当前宿主提供的 Panache 行仓储。 */
    protected PanacheRepositoryBase<P, ID> rows;
    private String idProperty;
    private String visibleRow;
    /** 当前仓储绑定的业务租户。 */
    protected String tenantId;

    /** 供宿主工厂通过无参业务仓储绑定资源。 */
    protected PanacheAggregateRepository() {
    }

    /**
     * @param rows 宿主注入的 Panache 仓储
     * @param idProperty 实体上已映射的主键属性，包括嵌入式标识属性
     * @param tenantId 当前业务租户
     */
    protected PanacheAggregateRepository(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId) {
        bindRows(rows, idProperty, tenantId);
    }

    /**
     * 显式类型构造器沿用宿主传入的聚合与实体类型。
     *
     * @param rows 宿主注入的 Panache 行仓储
     * @param idProperty 实体映射的主键属性名
     * @param tenantId 当前业务租户
     * @param modelClass 领域聚合类型
     * @param persistenceObjectClass 持久化实体类型
     */
    protected PanacheAggregateRepository(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId,
                                         Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(Scope.SCOPED, modelClass, persistenceObjectClass);
        bindRows(rows, idProperty, tenantId);
    }

    /**
     * @param rows 宿主提供的 Panache 行仓储
     * @param idProperty 持久化主键属性
     * @param tenantId 当前租户
     */
    protected final void bindRows(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId) {
        if (Objects.nonNull(this.rows)) {
            throw new IllegalStateException("Panache repository is already bound");
        }
        this.rows = Objects.requireNonNull(rows, "rows");
        if (Objects.isNull(idProperty) || !idProperty.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
            throw new IllegalArgumentException("idProperty must be a mapped Java property name");
        }
        if (StrKit.isBlank(tenantId)) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        this.tenantId = tenantId;
        this.idProperty = idProperty;
        this.visibleRow = idProperty + " = ?1 and tenantId = ?2 and deleted = 0";
        registerToRegistry();
    }

    /** {@inheritDoc} */
    @Override
    public Optional<M> findById(ID id) {
        return findDataById(id).map(this::toModel);
    }

    /**
     * 插入新聚合，由数据库生成主键。
     *
     * @param aggregate 当前聚合
     * @return 持久化后的聚合
     */
    @Override
    public M save(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        requireTransaction();
        if (Objects.nonNull(aggregate.id())) {
            throw new IllegalStateException("New aggregate must not have a generated identity");
        }
        return toModel(insertData(toPersistenceObject(aggregate)));
    }

    @Override
    public M insertOrUpdate(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return save(aggregate);
        }
        M updated = updateById(aggregate);
        if (Objects.isNull(updated)) {
            throw new IllegalStateException("Aggregate identity is not visible");
        }
        return updated;
    }

    /** {@inheritDoc} */
    @Override
    public M updateById(M aggregate) {
        requireTransaction();
        return updateRow(aggregate).orElse(null);
    }

    /** {@inheritDoc} */
    @Override
    public List<M> saveBatch(Collection<M> aggregates) {
        return ImmutableList.copyOf(aggregates).stream().map(this::save).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /** {@inheritDoc} */
    @Override
    public int updateBatchById(Collection<M> aggregates) {
        List<M> batch = ImmutableList.copyOf(aggregates);
        if (batch.isEmpty()) {
            return 0;
        }
        requireTransaction();
        return (int) batch.stream().map(this::updateRow).filter(Optional::isPresent).count();
    }

    @Override
    public boolean removeById(ID id) {
        return deleteDataById(id) > 0;
    }

    @Override
    public int insertOrUpdateBatch(Collection<M> aggregates) {
        List<M> batch = ImmutableList.copyOf(aggregates);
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
        return new LinkedHashSet<>(ImmutableList.copyOf(ids)).stream().mapToInt(this::deleteDataById).sum();
    }

    @Override
    public List<M> findAll() {
        return rows.list("tenantId = ?1 and deleted = 0 order by " + idProperty, tenantId)
                .stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /** {@inheritDoc} */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        return new LinkedHashSet<>(ImmutableList.copyOf(ids)).stream().map(this::findById).filter(Optional::isPresent).map(Optional::get).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象
     */
    public Optional<P> findDataById(ID id) {
        return Objects.isNull(id) ? Optional.empty() : rows.find(visibleRow, id, tenantId).firstResultOptional();
    }

    /**
     * @param row 待新增的数据对象，租户及初始删除标记由仓储设置
     * @return 已写入的数据对象，主键由实体映射处理
     */
    public P insertData(P row) {
        requireTransaction();
        Objects.requireNonNull(row, "row");
        if (rows.getEntityManager().contains(row)) {
            throw new IllegalArgumentException("insertData requires a new entity");
        }
        row.setTenantId(tenantId);
        row.setDeleted((byte) 0);
        rows.persistAndFlush(row);
        return row;
    }

    /**
     * 更新已存在的数据对象，保留主键、租户和创建审计。
     *
     * @param id 数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        Objects.requireNonNull(row, "row");
        requireTransaction();
        return writeRow(id, target -> copyWritableProperties(row, target));
    }

    /**
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    public int deleteDataById(ID id) {
        requireTransaction();
        return writeRow(id, row -> row.setDeleted((byte) 1)).isPresent() ? 1 : 0;
    }

    /**
     * @param source 写入来源
     * @param target 当前事务锁定的实体
     */
    protected final void copyWritableProperties(P source, P target) {
        BeanUtil.copyProperties(source, target, CopyOptions.create().setIgnoreProperties(
                idProperty, "tenantId", "createdBy", "createdTime", "updatedTime", "deleted"));
    }

    /**
     * @param aggregate 待插入聚合
     * @return 由业务层映射的持久化对象
     */
    public abstract P toPersistenceObject(M aggregate);

    /**
     * 把允许更新的业务字段和更新者写入已加载的受管对象。
     *
     * @param aggregate 待更新聚合
     * @param row 当前租户内的持久化对象
     */
    protected abstract void applyUpdate(M aggregate, P row);

    /**
     * @param row 已持久化的业务对象
     * @return 对应的领域聚合
     */
    public abstract M toModel(P row);

    private Optional<M> updateRow(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        return writeRow(aggregate.id(), row -> applyUpdate(aggregate, row)).map(this::toModel);
    }

    private Optional<P> writeRow(ID id, Consumer<P> change) {
        return lockRow(id).map(row -> {
            change.accept(row);
            rows.flush();
            return row;
        });
    }

    private Optional<P> lockRow(ID id) {
        return Objects.isNull(id) ? Optional.empty()
                : rows.find(visibleRow, id, tenantId).withLock(LockModeType.PESSIMISTIC_WRITE).firstResultOptional();
    }

    private void requireTransaction() {
        PanacheTransactions.requireJoined(rows.getEntityManager(), "A caller-managed Panache transaction is required");
    }
}
