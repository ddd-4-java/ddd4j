package io.ddd4j.data.mybatis.transaction;

import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.VendorDatabaseIdProvider;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Function;

/**
 * 将一次存储操作绑定到独立会话或宿主已有的会话。后者只借用，提交和回滚由宿主负责。
 *
 * @param <T> 存储 Mapper
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisTransactions<T> {
    /**
     * 独立事务模式使用的会话工厂。
     */
    private final SqlSessionFactory factory;
    /**
     * 从调用方借用的事务会话。
     */
    private final SqlSession current;
    /**
     * 负责本存储读写的 Mapper 接口。
     */
    private final Class<T> type;

    /**
     * 每次操作打开独立会话，成功后提交。
     *
     * @param factory 会话工厂
     * @param type 读写使用的 Mapper 接口
     */
    public MybatisTransactions(SqlSessionFactory factory, Class<T> type) {
        this(factory, null, type);
    }

    /**
     * 借用宿主会话。每次读写前验证非自动提交，事务与会话生命周期由宿主管理。
     *
     * @param session 宿主事务中的会话
     * @param type 读写使用的 Mapper 接口
     */
    public MybatisTransactions(SqlSession session, Class<T> type) {
        this(null, session, type);
    }

    /**
     * 指定 Mapper 类型并区分自建会话和借用会话。
     *
     * @param factory 独立事务的会话工厂，借用会话时为空
     * @param current 宿主事务会话，独立模式时为空
     * @param type    Mapper 接口
     */
    private MybatisTransactions(SqlSessionFactory factory, SqlSession current, Class<T> type) {
        if (Objects.isNull(factory) == Objects.isNull(current)) {
            throw new IllegalArgumentException("Specify exactly one session factory or transaction session");
        }
        this.factory = factory;
        this.current = current;
        this.type = Objects.requireNonNull(type, "type");
        register(independent() ? Objects.requireNonNull(factory).getConfiguration() : Objects.requireNonNull(current).getConfiguration());
    }

    /**
     * 检查借用的会话是否使用手动提交。
     *
     * @param session 调用方提供的 MyBatis 会话
     * @return 调用方事务持有的连接
     */
    private static Connection transaction(SqlSession session) {
        try {
            Connection connection = session.getConnection();
            if (Objects.isNull(connection) || connection.getAutoCommit()) {
                throw new IllegalStateException("An active MyBatis transaction is required");
            }
            return connection;
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot inspect MyBatis transaction", failure);
        }
    }

    /**
     * 在当前会话配置中按需注册存储 Mapper。
     *
     * @param config 存储使用的 MyBatis 配置
     */
    private void register(Configuration config) {
        synchronized (config) {
            if (!config.hasMapper(type)) {
                config.addMapper(type);
            }
        }
    }

    /**
     * 判断此次存储操作是否自行管理事务。
     *
     * @return 是否由存储自行管理事务
     */
    public boolean independent() {
        return Objects.nonNull(factory);
    }

    /**
     * 在同一会话内完成一次存储操作。
     *
     * @param work 同一事务内的读写
     * @param <R>  操作结果类型
     * @return 读写结果
     */
    public <R> R execute(Function<T, R> work) {
        if (!independent()) {
            return work.apply(transactionMapper());
        }
        try (SqlSession session = factory.openSession(ExecutorType.SIMPLE, false)) {
            transaction(session);
            R result = work.apply(session.getMapper(type));
            session.commit();
            return result;
        }
    }

    /**
     * 构造只共享数据源的派发事务，避免复用宿主批处理器或接管业务事务。
     *
     * @return 独立提交并关闭会话的事务执行器
     */
    public MybatisTransactions<T> forDispatch() {
        if (independent()) {
            return this;
        }
        Configuration config = new Configuration(new Environment(type.getName(), new JdbcTransactionFactory(),
                current.getConfiguration().getEnvironment().getDataSource()));
        return new MybatisTransactions<>(new SqlSessionFactoryBuilder().build(config), type);
    }

    /**
     * 在打开独立建表会话之前识别数据库，避免单连接池中同时申请两个连接。
     *
     * @return 数据库产品标识
     */
    public String databaseId() {
        Configuration config = independent() ? factory.getConfiguration() : current.getConfiguration();
        return new VendorDatabaseIdProvider().getDatabaseId(config.getEnvironment().getDataSource());
    }

    /**
     * 取得与当前 Mapper 共用事务的数据库连接。
     *
     * @return 宿主事务的连接，保存点和 Mapper 写入必须使用同一会话
     */
    public Connection transactionConnection() {
        if (independent()) {
            throw new IllegalStateException("No caller-managed MyBatis session");
        }
        return transaction(current);
    }

    /**
     * 取得已绑定到宿主事务的 Mapper。
     *
     * @return 绑定到宿主事务的 Mapper
     */
    public T transactionMapper() {
        transactionConnection();
        return current.getMapper(type);
    }
}
