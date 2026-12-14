package io.ddd4j.data.mybatis.repository;

import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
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
public abstract class MybatisStore<T> {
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
     * 指定 Mapper 类型并区分自建会话和借用会话。
     *
     * @param factory 独立事务的会话工厂，借用会话时为空
     * @param current 宿主事务会话，独立模式时为空
     * @param type    Mapper 接口
     */
    protected MybatisStore(SqlSessionFactory factory, SqlSession current, Class<T> type) {
        if (Objects.isNull(factory) == Objects.isNull(current)) {
            throw new IllegalArgumentException("Specify exactly one session factory or transaction session");
        }
        this.factory = factory;
        this.current = current;
        this.type = type;
        register(independent() ? factory.getConfiguration() : current.getConfiguration());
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
    protected final boolean independent() {
        return Objects.nonNull(factory);
    }

    /**
     * 在同一会话内完成一次存储操作。
     *
     * @param work 同一事务内的读写
     * @param <R>  操作结果类型
     * @return 读写结果
     */
    protected final <R> R execute(Function<T, R> work) {
        if (!independent()) {
            return work.apply(transactionMapper());
        }
        return executeIndependent(factory, work);
    }

    /**
     * 单独创建派发工厂，复用数据源，不继承业务批处理器和事务管理器。
     *
     * @return 独立 JDBC 事务工厂
     */
    protected final SqlSessionFactory independentFactory() {
        if (independent()) {
            return factory;
        }
        Configuration config = new Configuration(new Environment(type.getName(), new JdbcTransactionFactory(),
                current.getConfiguration().getEnvironment().getDataSource()));
        register(config);
        return new SqlSessionFactoryBuilder().build(config);
    }

    /**
     * 在新建的非批处理会话中执行写入，失败时由会话关闭回滚。
     *
     * @param source 独立事务工厂
     * @param work   存储操作
     * @param <R>    结果类型
     * @return 提交成功后的结果
     */
    protected final <R> R executeIndependent(SqlSessionFactory source, Function<T, R> work) {
        try (SqlSession session = source.openSession(ExecutorType.SIMPLE, false)) {
            transaction(session);
            R result = work.apply(session.getMapper(type));
            session.commit();
            return result;
        }
    }

    /**
     * 取得与当前 Mapper 共用事务的数据库连接。
     *
     * @return 宿主事务的连接，保存点和 Mapper 写入必须使用同一会话
     */
    protected final Connection transactionConnection() {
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
    protected final T transactionMapper() {
        transactionConnection();
        return current.getMapper(type);
    }
}
