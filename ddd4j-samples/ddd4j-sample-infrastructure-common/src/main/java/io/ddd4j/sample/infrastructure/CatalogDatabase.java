package io.ddd4j.sample.infrastructure;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.repository.TradeOrderRepository;
import io.ddd4j.sample.domain.trade.repository.TradeSession;

import javax.sql.DataSource;

import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * 商品交易的同步装配边界。宿主只携带一种同步实现，事务资源始终由该实现管理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogDatabase {

    private CatalogDatabase() {
    }

    /**
     * 创建样例专用的 MySQL 数据源。
     *
     * @param url      商品交易库的 MySQL 连接地址
     * @param username 数据库账号
     * @param password 数据库密码
     * @return 为样例创建的事务入口
     */
    public static TradeSession.Transactions open(String url, String username, String password) {
        if (!url.startsWith("jdbc:mysql://")) {
            throw new IllegalArgumentException("CATALOG_JDBC_URL 必须指定专用 MySQL 数据库");
        }
        return open(new CatalogDataSource(url, username, password));
    }

    /**
     * 只允许一个同步实现，避免因依赖顺序不同而选择不同仓储。
     *
     * @param source 宿主提供的数据源
     * @return 绑定当前适配器的事务入口
     */
    public static TradeSession.Transactions open(DataSource source) {
        List<Adapter> adapters = ImmutableList.copyOf(ServiceLoader.load(Adapter.class));
        if (adapters.size() != 1) {
            throw new IllegalStateException("商品交易需要唯一的同步持久化模块，实际为 " + adapters.size());
        }
        initializeSchema(source);
        return adapters.get(0).transactions(source);
    }

    /**
     * 在业务事务外逐句执行同一份建表脚本，失败时中止启动。
     *
     * @param source 宿主提供的数据源
     */
    public static void initializeSchema(DataSource source) {
        try (Connection connection = source.getConnection();
             Statement statement = connection.createStatement()) {
            for (String ddl : CatalogSchema.statements()) {
                statement.execute(ddl);
            }
            for (String migration : CatalogSchema.paymentMigration(receiptColumns(statement))) {
                try {
                    statement.execute(migration);
                } catch (SQLException failure) {
                    // 多个宿主可以同时初始化同一旧库。仅当另一实例已完整迁移时接受重复列。
                    if (failure.getErrorCode() != 1060 || receiptColumns(statement) != 3) {
                        throw failure;
                    }
                }
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("商品交易表初始化失败", failure);
        }
    }

    private static long receiptColumns(Statement statement) throws SQLException {
        try (ResultSet result = statement.executeQuery(CatalogSchema.RECEIPT_COLUMNS)) {
            if (!result.next()) {
                throw new SQLException("无法确认订单支付凭据列");
            }
            return result.getLong(1);
        }
    }

    /**
     * 在当前事务内绑定两个聚合，嵌套调用结束后恢复外层仓储。
     *
     * @param <T>    回调的结果类型
     * @param <G>    当前技术栈的商品仓储类型
     * @param <O>    当前技术栈的订单仓储类型
     * @param goods  本次事务的商品仓储
     * @param orders 本次事务的订单仓储
     * @param work   使用当前仓储执行业务的回调
     * @return 同一事务内的业务结果
     */
    public static <T, G extends AggregateCrudRepository<GoodsSpu, Long> & GoodsSpuRepository,
            O extends AggregateCrudRepository<TradeOrder, Long> & TradeOrderRepository> T
    inSession(G goods, O orders, Function<TradeSession, T> work) {
        return goods.withRepository(() -> orders.withRepository(() -> work.apply(new TradeSession() {
            @Override
            public GoodsSpuRepository goods() {
                return goods;
            }

            @Override
            public TradeOrderRepository orders() {
                return orders;
            }
        })));
    }

    /**
     * 保持请求线程原有的上下文。只将 MySQL 重复键错误转换为业务冲突。
     *
     * @param <T>         回调的结果类型
     * @param tenant      当前交易的租户编号
     * @param transaction 在当前租户作用域中执行的事务
     * @return 事务提交后的返回值
     */
    public static <T> T execute(String tenant, Supplier<T> transaction) {
        try (ThreadContext.Scope request = ThreadContext.open()) {
            ThreadContext.set(ContextConstants.TENANT_ID, Objects.requireNonNull(tenant));
            return transaction.get();
        } catch (RuntimeException failure) {
            for (Throwable cause = failure; Objects.nonNull(cause); cause = cause.getCause()) {
                if (cause instanceof SQLException && ((SQLException) cause).getErrorCode() == 1062) {
                    throw new DuplicateTradeKey(failure);
                }
            }
            throw failure;
        }
    }

    /**
     * 同步宿主在类路径中提供的唯一交易实现。
     */
    public interface Adapter {
        /**
         * 绑定宿主的数据源。
         *
         * @param source 宿主提供的数据源
         * @return 按租户执行的事务入口
         */
        TradeSession.Transactions transactions(DataSource source);
    }

    /** 用宿主注册的 JDBC 驱动按需建连，不改写进程级 DriverManager 配置。 */
    private static final class CatalogDataSource implements DataSource {
        private final String url;
        private final String username;
        private final String password;

        private CatalogDataSource(String url, String username, String password) {
            this.url = url;
            this.username = username;
            this.password = password;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return getConnection(username, password);
        }

        @Override
        public Connection getConnection(String user, String secret) throws SQLException {
            return DriverManager.getConnection(url, user, secret);
        }

        @Override
        public boolean isWrapperFor(Class<?> type) {
            return type.isInstance(this);
        }

        @Override
        public <T> T unwrap(Class<T> type) throws SQLException {
            if (isWrapperFor(type)) {
                return type.cast(this);
            }
            throw new SQLException("不支持的数据源类型 " + type.getName());
        }

        @Override
        public PrintWriter getLogWriter() {
            return DriverManager.getLogWriter();
        }

        @Override
        public void setLogWriter(PrintWriter writer) throws SQLException {
            throw new SQLFeatureNotSupportedException("请通过宿主数据源配置日志");
        }

        @Override
        public int getLoginTimeout() {
            return DriverManager.getLoginTimeout();
        }

        @Override
        public void setLoginTimeout(int seconds) throws SQLException {
            throw new SQLFeatureNotSupportedException("请通过宿主数据源配置连接超时");
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            throw new SQLFeatureNotSupportedException();
        }
    }
}
