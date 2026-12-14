package io.ddd4j.data.panache.repository.impl;

import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableList;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.copier.CopyOptions;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AbstractAggregateRepository;
import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import io.ddd4j.data.panache.entity.TenantAwareEntity;
import io.ddd4j.data.panache.repository.PanacheAggregateRepository;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import javax.persistence.LockModeType;

import java.io.Serializable;
import java.util.*;
import java.util.function.Consumer;

/**
 * 使用宿主已装配的 Panache 仓储持久化当前聚合状态。租户由应用传入，事务由调用方界定。
 *
 * @param <M>  领域聚合
 * @param <P>  持久化实体
 * @param <Q>  默认查询类型
 * @param <ID> 聚合标识
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class AbstractPanacheAggregateRepository<M extends AggregateRoot<ID>, P extends TenantAuditedRow,
        Q extends Query<M>, ID extends Serializable>
        extends AbstractAggregateRepository<M, P, Q, ID>
        implements PanacheAggregateRepository<M, P, Q, ID> {
    /**
     * 当前宿主提供的 Panache 行仓储。
     */
    protected PanacheRepositoryBase<P, ID> rows;
    /**
     * 当前仓储绑定的业务租户。
     */
    protected String tenantId;
    /**
     * 实体主键对应的属性名。
     */
    private String idProperty;
    /**
     * 限定当前仓储可见行的查询条件。
     */
    private String visibleRow;

    /**
     * 供宿主工厂通过无参业务仓储绑定资源。
     */
    protected AbstractPanacheAggregateRepository() {
    }

    /**
     * 选择事务内的业务仓储或专用存储。
     *
     * @param scope 注册与操作范围
     */
    protected AbstractPanacheAggregateRepository(Scope scope) {
        super(scope);
    }

    /**
     * 绑定行仓储及其主键映射。
     *
     * @param rows       宿主注入的 Panache 仓储
     * @param idProperty 实体上已映射的主键属性，包括嵌入式标识属性
     * @param tenantId   当前业务租户
     */
    protected AbstractPanacheAggregateRepository(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId) {
        bindRows(rows, idProperty, tenantId);
    }

    /**
     * 显式类型构造器沿用宿主传入的聚合与实体类型。
     *
     * @param rows                   宿主注入的 Panache 行仓储
     * @param idProperty             实体映射的主键属性名
     * @param tenantId               当前业务租户
     * @param modelClass             领域聚合类型
     * @param persistenceObjectClass 持久化实体类型
     */
    protected AbstractPanacheAggregateRepository(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId,
                                                 Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(Scope.SCOPED, modelClass, persistenceObjectClass);
        bindRows(rows, idProperty, tenantId);
    }

    /**
     * 关联宿主提供的行仓储和租户范围。
     *
     * @param rows       宿主提供的 Panache 行仓储
     * @param idProperty 持久化主键属性
     * @param tenantId   当前租户
     */
    protected final void bindRows(PanacheRepositoryBase<P, ID> rows, String idProperty, String tenantId) {
        requireBusinessCrud();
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

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<M> findById(ID id) {
        requireBusinessCrud();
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
        requireBusinessCrud();
        Objects.requireNonNull(aggregate, "aggregate");
        requireTransaction();
        if (Objects.nonNull(aggregate.id())) {
            throw new IllegalStateException("New aggregate must not have a generated identity");
        }
        return toModel(insertData(toPersistenceObject(aggregate)));
    }

    /**
     * 根据标识和已有记录选择新增或更新。
     *
     * @param aggregate 参与本次写入的聚合
     * @return 本次写入后的聚合
     */
    @Override
    public M insertOrUpdate(M aggregate) {
        requireBusinessCrud();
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

    /**
     * {@inheritDoc}
     */
    @Override
    public M updateById(M aggregate) {
        requireBusinessCrud();
        requireTransaction();
        return updateRow(aggregate).orElse(null);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<M> saveBatch(Collection<M> aggregates) {
        requireBusinessCrud();
        return ImmutableList.copyOf(aggregates).stream().map(this::save).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int updateBatchById(Collection<M> aggregates) {
        requireBusinessCrud();
        List<M> batch = ImmutableList.copyOf(aggregates);
        if (batch.isEmpty()) {
            return 0;
        }
        requireTransaction();
        return (int) batch.stream().map(this::updateRow).filter(Optional::isPresent).count();
    }

    /**
     * 按标识删除当前仓储可见的记录。
     *
     * @param id 要定位的主键
     * @return 实际删除了记录时为 {@code true}
     */
    @Override
    public boolean removeById(ID id) {
        requireBusinessCrud();
        return deleteDataById(id) > 0;
    }

    /**
     * 对输入批次逐项执行新增或更新。
     *
     * @param aggregates 按业务调用顺序排列的聚合
     * @return 成功处理的聚合数
     */
    @Override
    public int insertOrUpdateBatch(Collection<M> aggregates) {
        requireBusinessCrud();
        List<M> batch = ImmutableList.copyOf(aggregates);
        batch.forEach(this::insertOrUpdate);
        return batch.size();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void deleteById(ID id) {
        requireBusinessCrud();
        deleteDataById(id);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int deleteByIds(Collection<ID> ids) {
        requireBusinessCrud();
        return new LinkedHashSet<>(ImmutableList.copyOf(ids)).stream().mapToInt(this::deleteDataById).sum();
    }

    /**
     * 按主键排序读取当前租户未删除的记录。
     *
     * @return 映射后的聚合列表
     */
    @Override
    public List<M> findAll() {
        requireBusinessCrud();
        return rows.list("tenantId = ?1 and deleted = 0 order by " + idProperty, tenantId)
                .stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        requireBusinessCrud();
        return new LinkedHashSet<>(ImmutableList.copyOf(ids)).stream().map(this::findById).filter(Optional::isPresent).map(Optional::get).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象
     */
    public Optional<P> findDataById(ID id) {
        requireBusinessCrud();
        return Objects.isNull(id) ? Optional.empty() : rows.find(visibleRow, id, tenantId).firstResultOptional();
    }

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待新增的数据对象，租户及初始删除标记由仓储设置
     * @return 已写入的数据对象，主键由实体映射处理
     */
    public P insertData(P row) {
        requireBusinessCrud();
        requireTransaction();
        Objects.requireNonNull(row, "row");
        if (rows.getEntityManager().contains(row)) {
            throw new IllegalArgumentException("insertData requires a new entity");
        }
        TenantAwareEntity businessRow = TenantAwareEntity.class.cast(row);
        businessRow.setTenantId(tenantId);
        businessRow.setDeleted((byte) 0);
        rows.persistAndFlush(row);
        return row;
    }

    /**
     * 更新已存在的数据对象，保留主键、租户和创建审计。
     *
     * @param id  数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空
     */
    public Optional<P> updateDataById(ID id, P row) {
        requireBusinessCrud();
        Objects.requireNonNull(row, "row");
        requireTransaction();
        return writeRow(id, target -> copyWritableProperties(row, target));
    }

    /**
     * 按主键删除仓储可见的数据行。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    public int deleteDataById(ID id) {
        requireBusinessCrud();
        requireTransaction();
        return writeRow(id, row -> TenantAwareEntity.class.cast(row).setDeleted((byte) 1)).isPresent() ? 1 : 0;
    }

    /**
     * 将允许更新的业务属性复制到受管实体。
     *
     * @param source 写入来源
     * @param target 当前事务锁定的实体
     */
    protected final void copyWritableProperties(P source, P target) {
        BeanUtil.copyProperties(source, target, CopyOptions.create().setIgnoreProperties(
                idProperty, "tenantId", "createdBy", "createdTime", "updatedTime", "deleted"));
    }

    /**
     * 将聚合映射为待持久化的行对象。
     *
     * @param aggregate 待插入聚合
     * @return 由业务层映射的持久化对象
     */
    public abstract P toPersistenceObject(M aggregate);

    /**
     * 把允许更新的业务字段和更新者写入已加载的受管对象。
     *
     * @param aggregate 待更新聚合
     * @param row       当前租户内的持久化对象
     */
    protected abstract void applyUpdate(M aggregate, P row);

    /**
     * 从持久化对象恢复领域聚合。
     *
     * @param row 已持久化的业务对象
     * @return 对应的领域聚合
     */
    public abstract M toModel(P row);

    /**
     * 锁定当前租户可见的行并应用聚合变更。
     *
     * @param aggregate 本次操作的领域聚合
     * @return 更新后的聚合，未命中时为空
     */
    private Optional<M> updateRow(M aggregate) {
        Objects.requireNonNull(aggregate, "aggregate");
        return writeRow(aggregate.id(), row -> applyUpdate(aggregate, row)).map(this::toModel);
    }

    /**
     * 在持有行锁期间修改实体并刷新到当前事务。
     *
     * @param id     业务记录的主键
     * @param change 在锁定实体上执行的变更
     * @return 修改后的实体，未命中时为空
     */
    private Optional<P> writeRow(ID id, Consumer<P> change) {
        return lockRow(id).map(row -> {
            change.accept(row);
            rows.flush();
            return row;
        });
    }

    /**
     * 按主键查找并锁定可写行。
     *
     * @param id 业务记录的主键
     * @return 当前事务锁定的实体，未命中时为空
     */
    private Optional<P> lockRow(ID id) {
        return Objects.isNull(id) ? Optional.empty()
                : rows.find(visibleRow, id, tenantId).withLock(LockModeType.PESSIMISTIC_WRITE).firstResultOptional();
    }

    /**
     * 写入前确认当前持久化上下文已加入调用方事务。
     */
    private void requireTransaction() {
        PanacheTransactions.requireJoined(rows.getEntityManager(), "A caller-managed Panache transaction is required");
    }
}
