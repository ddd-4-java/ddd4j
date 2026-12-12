package io.ddd4j.data.mq.store.mybatis;

import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

final class MybatisStoreTransactions {
    private MybatisStoreTransactions() {
    }

    static SqlSession prepare(SqlSession session) {
        Configuration config = session.getConfiguration();
        synchronized (config) {
            if (!config.hasMapper(MessageMapper.class)) {
                config.addMapper(MessageMapper.class);
            }
        }
        return session;
    }

    static Connection transaction(SqlSession session) throws SQLException {
        Connection connection = session.getConnection();
        if (Objects.isNull(connection) || connection.getAutoCommit()) {
            throw new IllegalStateException("An active MyBatis transaction is required");
        }
        return connection;
    }

    // 派发必须另借物理连接，不能复用绑定当前业务事务的 SqlSession。
    static SqlSessionFactory dispatch(Configuration business) {
        Configuration config = new Configuration(new Environment("outbox", new JdbcTransactionFactory(),
                business.getEnvironment().getDataSource()));
        config.addMapper(MessageMapper.class);
        return new SqlSessionFactoryBuilder().build(config);
    }
}
