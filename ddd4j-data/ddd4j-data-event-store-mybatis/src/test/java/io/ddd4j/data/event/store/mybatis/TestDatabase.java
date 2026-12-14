package io.ddd4j.data.event.store.mybatis;

import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.defaults.DefaultSqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 真实 MyBatis 会话工厂。用另一条连接观察提交结果，用执行器插件制造确定的竞争。 */
public final class TestDatabase extends DefaultSqlSessionFactory {

    private TestDatabase(DataSource source) {
        super(new Configuration(new Environment("test", new JdbcTransactionFactory(), source)));
    }

    public static TestDatabase create(DataSource source) {
        return new TestDatabase(source);
    }

    static TestDatabase create(String url) {
        return create(url, "sa", "");
    }

    static TestDatabase create(String url, String user, String password) {
        try {
            String driver = java.sql.DriverManager.getDriver(url).getClass().getName();
            return create(new UnpooledDataSource(driver, url, user, password));
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    public void execute(String sql, Object... args) {
        query(String.class, sql, args);
    }

    <T> List<T> query(Class<T> type, String sql, Object... args) {
        List<T> result = new ArrayList<>();
        try (Connection connection = getConfiguration().getEnvironment().getDataSource().getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < args.length; i++) {
                statement.setObject(i + 1, args[i]);
            }
            if (statement.execute()) {
                try (ResultSet rows = statement.getResultSet()) {
                    while (rows.next()) {
                        result.add(rows.getObject(1, type));
                    }
                }
            }
            return result;
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    interface Observer {
        default void logBeforeExecution(String sql) { }
        default void logAfterExecution(String sql) { }
        default void logException(String sql, SQLException failure) { }
    }

    void observe(Observer observer) {
        getConfiguration().addInterceptor(new WriteProbe(observer));
    }

    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static final class WriteProbe implements Interceptor {
        private final Observer observer;

        WriteProbe(Observer observer) {
            this.observer = observer;
        }

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            MappedStatement statement = (MappedStatement) invocation.getArgs()[0];
            String sql = statement.getBoundSql(invocation.getArgs()[1]).getSql().trim();
            observer.logBeforeExecution(sql);
            try {
                Object result = invocation.proceed();
                observer.logAfterExecution(sql);
                return result;
            } catch (Exception failure) {
                Throwable cause = failure;
                while (Objects.nonNull(cause) && !(cause instanceof SQLException)) {
                    cause = cause.getCause();
                }
                if (cause instanceof SQLException) {
                    observer.logException(sql, (SQLException) cause);
                }
                throw failure;
            }
        }
    }
}
