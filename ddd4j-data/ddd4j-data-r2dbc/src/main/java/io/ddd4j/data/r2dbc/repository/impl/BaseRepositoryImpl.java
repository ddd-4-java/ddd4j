package io.ddd4j.data.r2dbc.repository.impl;

import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.ddd4j.kit.lang.BeanKit;
import io.ddd4j.kit.lang.ReflectKit;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Result;
import io.r2dbc.spi.Statement;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.UnaryOperator;

/**
 * 单表响应式仓储。在订阅时使用宿主的 R2DBC 连接，保留事务和取消信号。
 *
 * @param <M>  业务聚合根类型
 * @param <P>  与数据库行映射的对象类型
 * @param <Q>  聚合的默认查询类型
 * @param <ID> 聚合标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### BASE-DATA : BaseRepository ###")
public abstract class BaseRepositoryImpl<M extends AggregateRoot<ID>, P, Q extends Query<M>, ID extends Serializable>
        extends AbstractR2dbcAggregateRepository<M, P, Q, ID> {

    /**
     * 当前聚合及其数据行的映射定义。
     */
    private RowMapping<M, P, ID> mapping;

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
     * 空业务子类由 {@link #bind} 在当前事务创建。
     */
    protected BaseRepositoryImpl() {
    }

    /**
     * 从持久化行推导表映射，使用连接所对应驱动的占位符。
     *
     * @param connection 调用方事务使用的 R2DBC 连接
     * @param tenantId   当前仓储的租户
     */
    protected BaseRepositoryImpl(Connection connection, String tenantId) {
        super(connection, tenantId);
        configureMapping();
    }

    /**
     * 实例化具体仓储并绑定本次事务的资源和租户。
     *
     * @param <R>            业务仓储类型
     * @param repositoryType 声明泛型的具体业务仓储
     * @param connection     当前事务的驱动对象
     * @param tenantId       当前租户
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
     * 为当前语句创建可处理空值的参数绑定器。
     *
     * @param statement 已创建的数据库语句
     * @return 绑定到当前语句的写入回调
     */
    private static RowMapping.Binder binder(Statement statement) {
        return (index, value, type) -> {
            if (Objects.isNull(value)) {
                statement.bindNull(index, type);
            } else {
                statement.bind(index, value);
            }
        };
    }

    /**
     * 汇总写语句返回的影响行数。
     *
     * @param statement 已创建的数据库语句
     * @return 本次写入命中的行数
     */
    private static Mono<Integer> affected(Statement statement) {
        return Flux.from(statement.execute()).concatMap(Result::getRowsUpdated)
                .reduce(0, (count, value) -> Math.addExact(count, Math.toIntExact(value)));
    }

    /**
     * 在订阅时校验当前事务并执行专用插入语句，不借用其他连接。
     *
     * @param connection 当前事务连接
     * @param sql        参数化插入语句
     * @param binder     绑定本次写入的参数
     * @return 受影响的行数
     */
    protected final Mono<Long> insertData(Connection connection, String sql, UnaryOperator<Statement> binder) {
        return Mono.defer(() -> {
            R2dbcTransactions.requireTransaction(connection, "An active transaction is required");
            return R2dbcStatements.execute(connection, sql, binder);
        });
    }

    /**
     * 根据仓储的泛型实参配置聚合与数据行的映射。
     */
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

    /**
     * 在当前连接上按主键和租户读取有效行。
     *
     * @param id       要定位的主键
     * @param tenantId 当前仓储限定的租户标识
     * @return 可见的数据对象，未命中时为空信号
     */
    @Override
    protected Mono<P> findRow(ID id, String tenantId) {
        return rows(connection.createStatement(mapping.selectSql()).bind(0, id).bind(1, tenantId)).singleOrEmpty();
    }

    /**
     * 延迟到订阅时执行当前租户的列表查询。
     *
     * @return 按行映射的聚合流
     */
    @Override
    public Flux<M> list() {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return rows(connection.createStatement(mapping.listSql()).bind(0, tenantId)).map(this::toModel);
        });
    }

    /**
     * 批量读取指定主键对应的可见聚合。
     *
     * @param ids 待处理的主键集合
     * @return 与输入标识匹配的聚合
     */
    @Override
    public Flux<M> findByIds(Collection<ID> ids) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return Flux.fromIterable(ImmutableList.copyOf(ids)).distinct().buffer(RowMapping.QUERY_BATCH_SIZE)
                    .concatMap(batch -> {
                        Statement query = connection.createStatement(mapping.selectByIdsSql(batch.size())).bind(0, tenantId);
                        for (int i = 0; i < batch.size(); i++) {
                            query.bind(i + 1, batch.get(i));
                        }
                        return rows(query).collectList().flatMapIterable(result -> mapping.inKeyOrder(batch, result));
                    }).map(this::toModel);
        });
    }

    /**
     * 逐行解码语句返回的结果。
     *
     * @param statement 已创建的数据库语句
     * @return 映射后的数据对象流
     */
    private Flux<P> rows(Statement statement) {
        return Flux.from(statement.execute()).concatMap(result -> result.map((row, metadata) -> mapping.read(row::get)));
    }

    /**
     * 读取当前查询的首条可见聚合。
     *
     * @param query 业务查询条件
     * @return 首条可见记录，未命中则为空
     */
    public Mono<M> findFirst(Query<M> query) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return select(query, mapping.select(query, tenantId), 0, 1);
        }).singleOrEmpty();
    }

    /**
     * 读取符合业务条件的聚合集合。
     *
     * @param query 业务查询条件
     * @return 当前租户可见的匹配聚合
     */
    public Flux<M> findList(Query<M> query) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            return select(query, mapping.select(query, tenantId), 0, -1);
        });
    }

    /**
     * 统计满足当前查询条件的记录数。
     *
     * @param query 业务查询条件
     * @return 当前租户匹配的行数
     */
    public Mono<Long> count(Query<M> query) {
        return Mono.defer(() -> {
            requireBusinessCrud();
            return count(mapping.select(query, tenantId));
        });
    }

    /**
     * 先计数再读取当前页，只在有填充请求时等待业务关联查询。
     *
     * @param query 业务查询及页码
     * @return 填充完成的当前页
     */
    public Mono<Page<M>> page(Query<M> query) {
        return Mono.defer(() -> {
            requireBusinessCrud();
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
     * 按查询声明的业务别名读取投影结果。
     *
     * @param query 业务筛选及投影
     * @return 在当前连接上读取的投影行，按业务别名返回
     */
    public Flux<Map<String, Object>> maps(Query<M> query) {
        return Flux.defer(() -> {
            requireBusinessCrud();
            RowSelection.Projection projection = mapping.project(query, tenantId);
            Statement statement = connection.createStatement(projection.sql());
            projection.bind(statement::bind);
            return Flux.from(statement.execute())
                    .concatMap(result -> result.map((row, metadata) -> projection.read(row::get)));
        });
    }

    /**
     * 读取投影查询的首行结果。
     *
     * @param query 业务筛选及投影
     * @return 首条投影结果，未命中时返回空 Map
     */
    public Mono<Map<String, Object>> map(Query<M> query) {
        return maps(query).next().defaultIfEmpty(ImmutableMap.of());
    }

    /**
     * 执行与列表查询共享筛选条件的计数语句。
     *
     * @param selection 列表和计数共用的筛选及绑定信息
     * @return 满足本次筛选条件的总行数
     */
    private Mono<Long> count(RowSelection selection) {
        Statement statement = connection.createStatement(selection.countSql());
        selection.bind(statement::bind);
        return Flux.from(statement.execute())
                .concatMap(result -> result.map((row, metadata) -> row.get(0, Long.class))).single();
    }

    /**
     * 执行本页查询并将结果行映射为聚合。
     *
     * @param query     业务查询对象
     * @param selection 列表和计数共用的筛选及绑定信息
     * @param offset    跳过的记录数
     * @param limit     本次最多读取的记录数
     * @return 按查询顺序发出的聚合
     */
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
     *
     * @param query   包含填充请求的业务查询
     * @param records 已读取的聚合，分页查询仅包含当前页
     * @return 关联数据就绪的完成信号
     */
    protected Mono<Void> fill(Query<M> query, List<M> records) {
        return Mono.empty();
    }

    /**
     * 在订阅时按业务条件局部更新本租户的活动行。
     *
     * @param aggregate 载有待修改业务值的聚合
     * @param query     至少包含一个筛选条件
     * @return 实际命中至少一行时为 true
     */
    public Mono<Boolean> update(M aggregate, Query<M> query) {
        return Mono.defer(() -> {
            requireBusinessCrud();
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

    /**
     * 复制聚合的业务属性以供仓储写入。
     *
     * @param aggregate 参与本次写入的聚合
     * @return 供当前仓储写入的行对象
     */
    @Override
    public P toPersistenceObject(M aggregate) {
        return isStorageRepository() ? BeanKit.copy(aggregate, persistenceObjectClass) : mapping.toRow(aggregate);
    }

    /**
     * 将持久化行恢复为业务聚合。
     *
     * @param row 本次读写使用的数据对象
     * @return 承载该行数据的聚合
     */
    @Override
    public M toModel(P row) {
        return isStorageRepository() ? BeanKit.copy(row, modelClass) : mapping.toModel(row);
    }

    /**
     * 读取持久化映射对主键生成方式的约定。
     *
     * @return 由业务方提供主键时为 {@code true}
     */
    @Override
    protected boolean assignedIds() {
        return mapping.assignedIds();
    }

    /**
     * 使用写入后回读的数据恢复聚合状态。
     *
     * @param aggregate 参与本次写入的聚合
     * @param row       本次读写使用的数据对象
     * @return 包含持久化结果的聚合
     */
    @Override
    protected M afterWrite(M aggregate, P row) {
        return mapping.afterWrite(aggregate, row, this::toModel);
    }

    /**
     * 在当前事务中绑定租户和审计信息并新增数据行。
     *
     * @param row      本次读写使用的数据对象
     * @param tenantId 当前仓储限定的租户标识
     * @param now      本轮操作的时间基准
     * @return 写入的主键
     */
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

    /**
     * 按主键和租户更新业务列与审计列。
     *
     * @param id       要定位的主键
     * @param row      本次读写使用的数据对象
     * @param tenantId 当前仓储限定的租户标识
     * @param now      本轮操作的时间基准
     * @return 更新操作实际命中的行数
     */
    @Override
    protected Mono<Integer> updateRow(ID id, P row, String tenantId, LocalDateTime now) {
        Statement statement = connection.createStatement(mapping.updateSql());
        mapping.bindUpdate(id, row, tenantId, now, binder(statement));
        return affected(statement);
    }

    /**
     * 按主键和租户标记已删除并同步审计时间。
     *
     * @param id          要定位的主键
     * @param tenantId    当前仓储限定的租户标识
     * @param updatedTime 标记删除的审计时间
     * @return 实际影响的行数
     */
    @Override
    protected Mono<Integer> deleteRow(ID id, String tenantId, LocalDateTime updatedTime) {
        Statement statement = connection.createStatement(mapping.deleteSql());
        mapping.bindDelete(id, tenantId, updatedTime, binder(statement));
        return affected(statement);
    }
}
