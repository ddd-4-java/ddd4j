package io.ddd4j.data.r2dbc.repository.impl;

import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.r2dbc.repository.R2dbcAggregateRepository;
import io.ddd4j.kit.lang.ReflectKit;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import io.r2dbc.spi.Statement;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;

/** 单表响应式仓储。在订阅时使用宿主的 R2DBC 连接，保留事务和取消信号。 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<ID>, P, Q extends Query<M>, ID extends Serializable>
        extends R2dbcAggregateRepository<M, P, Q, ID> {
    private RowMapping<M, P, ID> mapping;

    /** 空业务子类由 {@link #bind} 在当前事务创建。 */
    protected BaseRepositoryImpl() {
    }

    /**
     * 实例化具体仓储并绑定本次事务的资源和租户。
     * @param <R> 业务仓储类型
     * @param repositoryType 声明泛型的具体业务仓储
     * @param connection 当前事务的驱动对象
     * @param tenantId 当前租户
     * @return 仅用于本次事务的仓储
     */
    public static <R extends BaseRepositoryImpl<?, ?, ?, ?>> R bind(Class<R> repositoryType, Connection connection, String tenantId) {
        R repository = ReflectKit.newInstance(repositoryType);
        BaseRepositoryImpl<?, ?, ?, ?> bound = repository;
        bound.bindResource(connection, tenantId);
        bound.configureMapping();
        return repository;
    }

    /**
     * 从持久化行推导表映射，使用连接所对应驱动的占位符。
     *
     * @param connection 调用方事务使用的 R2DBC 连接
     * @param tenantId 当前仓储的租户
     */
    protected BaseRepositoryImpl(Connection connection, String tenantId) {
        super(connection, tenantId);
        configureMapping();
    }

    private void configureMapping() {
        String database = connection.getMetadata().getDatabaseProductName();
        mapping = new RowMapping<>(modelClass, persistenceObjectClass, idClass, bindMarkers(database));
    }

    /**
     * PostgreSQL、H2 使用从 1 开始的编号，MySQL 与 MariaDB 使用问号。
     * 使用其他占位符的驱动可根据产品名返回位置转换函数。
     *
     * @param database 连接元数据中的数据库产品名
     * @return 从零起始绑定位置到 SQL 占位符的转换函数
     */
    protected IntFunction<String> bindMarkers(String database) {
        if ("PostgreSQL".equalsIgnoreCase(database) || "H2".equalsIgnoreCase(database)) {
            return index -> "$" + (index + 1);
        }
        return index -> "?";
    }

    @Override
    protected Mono<P> findRow(ID id, String tenantId) {
        return rows(connection.createStatement(mapping.selectSql()).bind(0, id).bind(1, tenantId)).singleOrEmpty();
    }

    @Override
    public Flux<M> list() {
        return Flux.defer(() -> rows(connection.createStatement(mapping.listSql()).bind(0, tenantId)).map(this::toModel));
    }

    @Override
    public Flux<M> findByIds(Collection<ID> ids) {
        return Flux.defer(() -> Flux.fromIterable(ImmutableList.copyOf(ids)).distinct().buffer(RowMapping.QUERY_BATCH_SIZE)
                .concatMap(batch -> {
                    Statement query = connection.createStatement(mapping.selectByIdsSql(batch.size())).bind(0, tenantId);
                    for (int i = 0; i < batch.size(); i++) {
                        query.bind(i + 1, batch.get(i));
                    }
                    return rows(query).collectList().flatMapIterable(result -> mapping.inKeyOrder(batch, result));
                }).map(this::toModel));
    }

    private Flux<P> rows(Statement statement) {
        return Flux.from(statement.execute()).concatMap(result -> result.map((row, metadata) -> mapping.read(row::get)));
    }

    /**
     * @param query 业务查询条件
     * @return 首条可见记录，未命中则为空
     */
    public Mono<M> findFirst(Query<M> query) {
        return Flux.defer(() -> select(query, mapping.select(query, tenantId), 0, 1)).singleOrEmpty();
    }

    /**
     * @param query 业务查询条件
     * @return 当前租户可见的匹配聚合
     */
    public Flux<M> findList(Query<M> query) {
        return Flux.defer(() -> select(query, mapping.select(query, tenantId), 0, -1));
    }

    /**
     * @param query 业务查询条件
     * @return 当前租户匹配的行数
     */
    public Mono<Long> count(Query<M> query) {
        return Mono.defer(() -> count(mapping.select(query, tenantId)));
    }

    /**
     * 先计数再读取当前页，只在有填充请求时等待业务关联查询。
     * @param query 业务查询及页码
     * @return 填充完成的当前页
     */
    public Mono<Page<M>> page(Query<M> query) {
        return Mono.defer(() -> {
            RowSelection selection = mapping.select(query, tenantId);
            long size = query.getSize();
            if (size < 0) {
                return select(query, selection, 0, -1).collectList()
                        .map(records -> Page.succeed(records, records.size(), 1, records.size()));
            }
            long current = Math.max(1, query.getCurrent());
            long offset = Math.multiplyExact(current - 1, size);
            return count(selection).flatMap(total -> {
                if (offset >= total || size == 0) {
                    return Mono.just(Page.succeed(ImmutableList.of(), total, current, size));
                }
                return select(query, selection, offset, size).collectList()
                        .map(records -> Page.succeed(records, total, current, size));
            });
        });
    }

    /**
     * @param query 业务筛选及投影
     * @return 在当前连接上读取的投影行，按业务别名返回
     */
    public Flux<Map<String, Object>> maps(Query<M> query) {
        return Flux.defer(() -> {
            RowSelection.Projection projection = mapping.project(query, tenantId);
            Statement statement = connection.createStatement(projection.sql());
            projection.bind(statement::bind);
            return Flux.from(statement.execute())
                    .concatMap(result -> result.map((row, metadata) -> projection.read(row::get)));
        });
    }

    /**
     * @param query 业务筛选及投影
     * @return 首条投影结果，未命中时返回空 Map
     */
    public Mono<Map<String, Object>> map(Query<M> query) {
        return maps(query).next().defaultIfEmpty(ImmutableMap.of());
    }

    private Mono<Long> count(RowSelection selection) {
        Statement statement = connection.createStatement(selection.countSql());
        selection.bind(statement::bind);
        return Flux.from(statement.execute())
                .concatMap(result -> result.map((row, metadata) -> row.get(0, Long.class))).single();
    }

    private Flux<M> select(Query<M> query, RowSelection selection, long offset, long limit) {
        Statement statement = connection.createStatement(selection.selectSql(offset, limit));
        selection.bind(statement::bind);
        Flux<M> records = rows(statement).map(this::toModel);
        if (!query.shouldFill()) {
            return records;
        }
        return records.collectList().flatMapMany(page -> page.isEmpty() ? Flux.empty()
                : fill(query, page).thenMany(Flux.fromIterable(page)));
    }

    /**
     * 在同一事务连接中补齐一批聚合的关联数据。
     * @param query 包含填充请求的业务查询
     * @param records 已读取的聚合，分页查询仅包含当前页
     * @return 关联数据就绪的完成信号
     */
    protected Mono<Void> fill(Query<M> query, List<M> records) {
        return Mono.empty();
    }

    /**
     * 在订阅时按业务条件局部更新本租户的活动行。
     * @param aggregate 载有待修改业务值的聚合
     * @param query 至少包含一个筛选条件
     * @return 实际命中至少一行时为 true
     */
    public Mono<Boolean> update(M aggregate, Query<M> query) {
        return Mono.defer(() -> {
            requireTransaction();
            val values = new ArrayList<>();
            String sql = mapping.patchSql(aggregate, query, tenantId, now(), values);
            Statement statement = connection.createStatement(sql);
            for (int i = 0; i < values.size(); i++) {
                statement.bind(i, values.get(i));
            }
            return affected(statement).map(count -> count > 0);
        });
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
    protected Mono<ID> insertRow(P row, String tenantId, LocalDateTime now) {
        Statement statement = connection.createStatement(mapping.insertSql());
        mapping.bindInsert(row, tenantId, now, binder(statement));
        if (mapping.assignedIds()) {
            return affected(statement).flatMap(count -> count == 1 ? Mono.just(mapping.rowId(row))
                    : Mono.error(new IllegalStateException("Expected one inserted row")));
        }
        return Flux.from(statement.returnGeneratedValues(mapping.idColumn()).execute())
                .concatMap(result -> result.map((data, metadata) -> data.get(0, idClass))).single();
    }

    @Override
    protected Mono<Integer> updateRow(ID id, P row, String tenantId, LocalDateTime now) {
        Statement statement = connection.createStatement(mapping.updateSql());
        mapping.bindUpdate(id, row, tenantId, now, binder(statement));
        return affected(statement);
    }

    @Override
    protected Mono<Integer> deleteRow(ID id, String tenantId, LocalDateTime updatedTime) {
        Statement statement = connection.createStatement(mapping.deleteSql());
        mapping.bindDelete(id, tenantId, updatedTime, binder(statement));
        return affected(statement);
    }

    private static RowMapping.Binder binder(Statement statement) {
        return (index, value, type) -> {
            if (Objects.isNull(value)) {
                statement.bindNull(index, type);
            } else {
                statement.bind(index, value);
            }
        };
    }

    private static Mono<Integer> affected(Statement statement) {
        return Flux.from(statement.execute()).concatMap(Result::getRowsUpdated)
                .reduce(0, (count, value) -> Math.addExact(count, Math.toIntExact(value)));
    }
}
