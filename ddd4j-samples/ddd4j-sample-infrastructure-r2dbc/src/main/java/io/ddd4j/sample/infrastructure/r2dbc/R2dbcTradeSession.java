package io.ddd4j.sample.infrastructure.r2dbc;

import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.repository.ReactiveGoodsSpuRepository;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.repository.ReactiveTradeOrderRepository;
import io.ddd4j.sample.domain.trade.repository.ReactiveTradeSession;
import io.ddd4j.sample.infrastructure.CatalogSchema;
import io.ddd4j.sample.infrastructure.r2dbc.repository.impl.R2dbcGoodsSpuRepositoryImpl;
import io.ddd4j.sample.infrastructure.r2dbc.repository.impl.R2dbcTradeOrderRepositoryImpl;
import io.r2dbc.spi.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * 每次订阅独占一条连接和一对仓储，提交、异常回滚、取消回滚与关闭均交给基础事务实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcTradeSession implements ReactiveTradeSession {
    private final R2dbcTransactions transactions;
    private final Mono<Void> ready;

    private R2dbcTradeSession(R2dbcTransactions transactions) {
        this.transactions = Objects.requireNonNull(transactions);
        ready = Mono.empty();
    }

    /**
     * 准备事务执行器和首次订阅需要的表结构。
     *
     * @param factory 专用交易库的连接工厂
     */
    public R2dbcTradeSession(ConnectionFactory factory) {
        transactions = new R2dbcTransactions(factory);
        List<String> ddl = CatalogSchema.statements();
        ready = Mono.usingWhen(Mono.from(factory.create()),
                connection -> Flux.fromIterable(ddl).concatMap(sql -> Flux.from(connection.createStatement(sql).execute())
                                .concatMap(Result::getRowsUpdated))
                        .then(receiptColumns(connection))
                        .flatMapMany(count -> Flux.fromIterable(CatalogSchema.paymentMigration(count)))
                        .concatMap(sql -> Flux.from(connection.createStatement(sql).execute())
                                .concatMap(Result::getRowsUpdated)
                                .onErrorResume(R2dbcException.class, failure -> failure.getErrorCode() == 1060
                                        ? receiptColumns(connection).flatMap(count -> count == 3L
                                        ? Mono.<Long>empty() : Mono.error(failure))
                                        : Mono.error(failure))).then(),
                connection -> Mono.from(connection.close())).cache();
    }

    /**
     * 使用宿主提供的事务组件，表结构由宿主预先迁移。首次订阅不执行 DDL。
     *
     * @param transactions 与宿主连接工厂绑定的事务组件
     * @return 仅执行业务语句的交易会话
     */
    public static R2dbcTradeSession managed(R2dbcTransactions transactions) {
        return new R2dbcTradeSession(transactions);
    }

    private static Mono<Long> receiptColumns(Connection connection) {
        return Mono.defer(() -> Flux.from(connection.createStatement(CatalogSchema.RECEIPT_COLUMNS).execute())
                .concatMap(result -> result.map((row, metadata) -> row.get(0, Long.class))).single());
    }

    /**
     * 用宿主环境中的交易库连接参数创建响应式会话。
     *
     * @return 订阅时才取得连接的交易入口
     */
    public static R2dbcTradeSession open() {
        String url = System.getenv("CATALOG_R2DBC_URL");
        return open(StrKit.isBlank(url) ? required("CATALOG_JDBC_URL") : url,
                required("CATALOG_DB_USER"), required("CATALOG_DB_PASSWORD"));
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (StrKit.isBlank(value)) {
            throw new IllegalStateException("缺少环境变量 " + key);
        }
        return value;
    }

    /**
     * 从宿主现有的 MySQL 地址提取连接信息，不加载 JDBC 驱动或数据源。
     *
     * @param url      商品交易库的 MySQL 连接地址
     * @param username 数据库账号
     * @param password 数据库密码
     * @return 持有响应式事务管理器的会话入口
     */
    public static R2dbcTradeSession open(String url, String username, String password) {
        String address = url;
        if (url.startsWith("jdbc:mysql://")) {
            // JDBC 查询参数与响应式驱动不通用，原生 R2DBC 地址则完整保留其驱动选项。
            address = "r2dbc:" + url.substring("jdbc:".length()).split("[?]", 2)[0];
        }
        if (!address.startsWith("r2dbc:mysql://") && !address.startsWith("r2dbcs:mysql://")) {
            String key = url.startsWith("jdbc:") ? "CATALOG_JDBC_URL" : "CATALOG_R2DBC_URL";
            throw new IllegalArgumentException(key + " 必须指定专用 MySQL 数据库");
        }
        ConnectionFactoryOptions options = ConnectionFactoryOptions.parse(address).mutate()
                .option(ConnectionFactoryOptions.USER, username)
                .option(ConnectionFactoryOptions.PASSWORD, password).build();
        return new R2dbcTradeSession(ConnectionFactories.get(options));
    }

    /**
     * 订阅后执行一次交易，只有事务提交成功才向下游发出结果。
     *
     * @param <T>    回调的结果类型
     * @param tenant 当前交易的租户编号
     * @param work   使用当前仓储执行业务的回调
     * @return 事务完成后才发出结果的发布者
     */
    @Override
    public <T> Mono<T> execute(String tenant,
                               BiFunction<ReactiveGoodsSpuRepository, ReactiveTradeOrderRepository, Mono<T>> work) {
        return ready.then(transactions.execute(connection -> {
            R2dbcGoodsSpuRepositoryImpl goods = BaseRepositoryImpl.bind(R2dbcGoodsSpuRepositoryImpl.class, connection, tenant);
            R2dbcTradeOrderRepositoryImpl orders = BaseRepositoryImpl.bind(R2dbcTradeOrderRepositoryImpl.class, connection, tenant);
            return Mono.defer(() -> work.apply(goods, orders))
                    .contextWrite(orders::withRepository).contextWrite(goods::withRepository);
        })).onErrorMap(error -> error instanceof R2dbcException && ((R2dbcException) error).getErrorCode() == 1062,
                DuplicateTradeKey::new);
    }
}
