package io.ddd4j.data.jdbi.repository.impl;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.data.jdbi.repository.JdbiAggregateRepository;
import io.ddd4j.data.relational.internal.RowMapping;
import io.ddd4j.data.relational.internal.RowSelection;
import io.ddd4j.kit.lang.ReflectKit;
import lombok.extern.slf4j.Slf4j;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.result.RowView;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** 单表 Jdbi 仓储。子类声明聚合、行和主键类型；写入使用调用方的事务 Handle。 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<ID>, P, ID extends Serializable>
        extends JdbiAggregateRepository<M, P, ID> {
    private final RowMapping<M, P, ID> mapping = RowMapping.of(getClass(), BaseRepositoryImpl.class, index -> "?");

    /** 空业务子类由 {@link #bind} 在当前事务创建。 */
    protected BaseRepositoryImpl() {
    }

    /**
     * 实例化具体仓储并绑定本次事务的资源和租户。
     * @param <R> 业务仓储类型
     * @param repositoryType 声明泛型的具体业务仓储
     * @param handle 当前事务的驱动对象
     * @param tenantId 当前租户
     * @return 仅用于本次事务的仓储
     */
    public static <R extends BaseRepositoryImpl<?, ?, ?>> R bind(Class<R> repositoryType, Handle handle, String tenantId) {
        R repository = ReflectKit.newInstance(repositoryType);
        repository.bindResource(handle, tenantId);
        return repository;
    }

    /**
     * 从仓储泛型识别聚合和持久化行，表名与主键由行映射决定。
     *
     * @param handle 调用方事务使用的 Jdbi Handle
     * @param tenantId 当前仓储的租户
     */
    protected BaseRepositoryImpl(Handle handle, String tenantId) {
        super(handle, tenantId);
    }

    /**
     * 在本次调用内使用聚合的 save/update/delete 等便利方法，退出后恢复原来的仓储。
     *
     * @param <T> 作用域操作的结果类型
     * @param action 在当前仓储作用域内执行的操作
     * @return 作用域回调的返回值
     */
    public <T> T withRepository(Supplier<T> action) {
        return RepositoryRegistry.withRepository(mapping.modelType(), this, action);
    }

    @Override
    protected Optional<P> findRow(ID id, String tenantId) {
        return handle.createQuery(mapping.selectSql()).bind(0, id).bind(1, tenantId)
                .map(this::read).findOne();
    }

    @Override
    public List<M> findAll() {
        return handle.createQuery(mapping.listSql()).bind(0, tenantId)
                .map(row -> toModel(read(row))).list();
    }

    @Override
    public List<M> findByIds(Collection<ID> ids) {
        List<ID> keys = List.copyOf(new LinkedHashSet<>(ids));
        var models = new ArrayList<M>();
        for (int start = 0; start < keys.size(); start += RowMapping.QUERY_BATCH_SIZE) {
            List<ID> batch = keys.subList(start, Math.min(start + RowMapping.QUERY_BATCH_SIZE, keys.size()));
            var query = handle.createQuery(mapping.selectByIdsSql(batch.size())).bind(0, tenantId);
            for (int i = 0; i < batch.size(); i++) {
                query.bind(i + 1, batch.get(i));
            }
            mapping.inKeyOrder(batch, query.map(this::read).list()).forEach(row -> models.add(toModel(row)));
        }
        return models;
    }

    private P read(RowView row) {
        return mapping.read(row::getColumn);
    }

    @Override
    public Optional<M> findFirst(Query<M> query) {
        return select(query, mapping.select(query, tenantId), 0, 1).stream().findFirst();
    }

    @Override
    public List<M> findList(Query<M> query) {
        return select(query, mapping.select(query, tenantId), 0, -1);
    }

    @Override
    public long count(Query<M> query) {
        return count(mapping.select(query, tenantId));
    }

    @Override
    public Page<M> page(Query<M> query) {
        RowSelection selection = mapping.select(query, tenantId);
        long size = query.getSize();
        if (size < 0) {
            List<M> records = select(query, selection, 0, -1);
            return Page.succeed(records, records.size(), 1, records.size());
        }
        long current = Math.max(1, query.getCurrent());
        long offset = Math.multiplyExact(current - 1, size);
        long total = count(selection);
        List<M> records = offset < total && size > 0 ? select(query, selection, offset, size) : List.of();
        return Page.succeed(records, total, current, size);
    }

    /** {@inheritDoc} */
    @Override
    public List<Map<String, Object>> maps(Query<M> query) {
        var projection = mapping.project(query, tenantId);
        var statement = handle.createQuery(projection.sql());
        projection.bind(statement::bind);
        return statement.map(row -> projection.read(index -> row.getColumn(index + 1))).list();
    }

    private long count(RowSelection selection) {
        var statement = handle.createQuery(selection.countSql());
        selection.bind(statement::bind);
        return statement.mapTo(Long.class).one();
    }

    private List<M> select(Query<M> query, RowSelection selection, long offset, long limit) {
        var statement = handle.createQuery(selection.selectSql(offset, limit));
        selection.bind(statement::bind);
        List<M> records = statement.map(row -> toModel(read(row))).list();
        if (!records.isEmpty() && query.shouldFill()) {
            fill(query, records);
        }
        return records;
    }

    /** {@inheritDoc} */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        requireTransaction();
        var values = new ArrayList<>();
        String sql = mapping.patchSql(mapping.modelType().cast(aggregate), query, tenantId, now(), values);
        var statement = handle.createUpdate(sql);
        for (int i = 0; i < values.size(); i++) {
            statement.bind(i, values.get(i));
        }
        return statement.execute() > 0;
    }

    @Override
    public P toPersistenceObject(M aggregate) {
        return mapping.toRow(aggregate);
    }

    @Override
    public M toModel(P row) {
        return mapping.toModel(row);
    }

    @Override
    protected boolean assignedIds() {
        return mapping.assignedIds();
    }

    @Override
    protected M afterWrite(M aggregate, P row) {
        return mapping.afterWrite(aggregate, row, this::toModel);
    }

    @Override
    protected ID insertRow(P row, String tenantId, LocalDateTime now) {
        var statement = handle.createUpdate(mapping.insertSql());
        mapping.bindInsert(row, tenantId, now, statement::bindByType);
        if (mapping.assignedIds()) {
            if (statement.execute() != 1) {
                throw new IllegalStateException("Expected one inserted row");
            }
            return mapping.rowId(row);
        }
        return statement.executeAndReturnGeneratedKeys(mapping.idColumn()).mapTo(mapping.idType()).one();
    }

    @Override
    protected int updateRow(ID id, P row, String tenantId, LocalDateTime now) {
        var statement = handle.createUpdate(mapping.updateSql());
        mapping.bindUpdate(id, row, tenantId, now, statement::bindByType);
        return statement.execute();
    }

    @Override
    protected int deleteRow(ID id, String tenantId, LocalDateTime updatedTime) {
        var statement = handle.createUpdate(mapping.deleteSql());
        mapping.bindDelete(id, tenantId, updatedTime, statement::bindByType);
        return statement.execute();
    }
}
