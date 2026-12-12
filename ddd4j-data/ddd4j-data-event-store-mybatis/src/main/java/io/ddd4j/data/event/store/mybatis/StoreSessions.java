package io.ddd4j.data.event.store.mybatis;

import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ExecutorType;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Function;

/**
 * 将一次存储操作绑定到独立会话或宿主已有的会话。后者只借用，提交和回滚由宿主负责。
 * @param <T> 事件或检查点 Mapper
 */
public final class StoreSessions<T> {
    private final SqlSessionFactory factory;
    private final SqlSession current;
    private final Class<T> type;

    /**
     * @param factory 独立事务的会话工厂，借用会话时为空
     * @param current 宿主事务会话，独立模式时为空
     * @param type Mapper 接口
     */
    public StoreSessions(SqlSessionFactory factory, SqlSession current, Class<T> type) {
        if (Objects.isNull(factory) == Objects.isNull(current)) {
            throw new IllegalArgumentException("Specify exactly one session factory or transaction session");
        }
        this.factory = factory;
        this.current = current;
        this.type = type;
        Configuration config = independent() ? factory.getConfiguration() : current.getConfiguration();
        synchronized (config) {
            if (!config.hasMapper(type)) {
                config.addMapper(type);
            }
        }
    }

    /** @return 是否由存储自行管理事务 */
    public boolean independent() {
        return Objects.nonNull(factory);
    }

    /**
     * @param work 同一事务内的读写
     * @param <R> 操作结果类型
     * @return 读写结果
     */
    public <R> R execute(Function<T, R> work) {
        if (!independent()) {
            requireTransaction(current);
            return work.apply(current.getMapper(type));
        }
        try (SqlSession session = factory.openSession(ExecutorType.SIMPLE, false)) {
            requireTransaction(session);
            R result = work.apply(session.getMapper(type));
            session.commit();
            return result;
        }
    }

    private static void requireTransaction(SqlSession session) {
        try {
            if (session.getConnection().getAutoCommit()) {
                throw new IllegalStateException("An active MyBatis transaction is required");
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Cannot inspect MyBatis transaction", failure);
        }
    }
}
