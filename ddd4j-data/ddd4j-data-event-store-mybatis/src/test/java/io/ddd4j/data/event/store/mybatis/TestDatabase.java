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

/**
 * 真实 MyBatis 会话工厂。用另一条连接观察提交结果，用执行器插件制造确定的竞争。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class TestDatabase extends DefaultSqlSessionFactory {

    /**
     * 使用指定数据源初始化 MyBatis 测试会话配置。
     *
     * @param source 测试数据库使用的数据源
     */
    private TestDatabase(DataSource source) {
        super(new Configuration(new Environment("test", new JdbcTransactionFactory(), source)));
    }

    /**
     * 使用独立的数据源配置创建测试数据库入口。
     *
     * @param source 测试数据库使用的数据源
     * @return 供用例复用的数据库访问对象
     */
    public static TestDatabase create(DataSource source) {
        return new TestDatabase(source);
    }

    /**
     * 使用独立的数据源配置创建测试数据库入口。
     *
     * @param url 测试数据库连接地址
     * @return 供用例复用的数据库访问对象
     */
    static TestDatabase create(String url) {
        return create(url, "sa", "");
    }

    /**
     * 使用独立的数据源配置创建测试数据库入口。
     *
     * @param url      测试数据库连接地址
     * @param user     连接测试数据库的用户名
     * @param password 连接测试数据库的凭据
     * @return 供用例复用的数据库访问对象
     */
    static TestDatabase create(String url, String user, String password) {
        try {
            String driver = java.sql.DriverManager.getDriver(url).getClass().getName();
            return create(new UnpooledDataSource(driver, url, user, password));
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * 执行准备数据或核对事务所需的 SQL。
     *
     * @param sql  要执行的参数化语句
     * @param args 与语句占位符依次对应的参数
     */
    public void execute(String sql, Object... args) {
        query(String.class, sql, args);
    }

    /**
     * 将查询结果按给定类型映射为列表。
     *
     * @param <T>  结果行映射后的类型
     * @param type 用于映射查询结果的 Java 类型
     * @param sql  要执行的参数化语句
     * @param args 与语句占位符依次对应的参数
     * @return 按查询顺序返回的结果行
     */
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

    /**
     * 在当前数据库配置中安装写入观察器。
     *
     * @param observer 接收数据库写入通知的观察者
     */
    void observe(Observer observer) {
        getConfiguration().addInterceptor(new WriteProbe(observer));
    }

    /**
     * 在 SQL 执行前后观察语句，供测试注入故障或记录执行顺序。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface Observer {
        /**
         * 在测试 SQL 执行前通知观察者。
         *
         * @param sql 要执行的参数化语句
         */
        default void logBeforeExecution(String sql) {
        }

        /**
         * 在测试 SQL 正常执行后通知观察者。
         *
         * @param sql 要执行的参数化语句
         */
        default void logAfterExecution(String sql) {
        }

        /**
         * 将失败的 SQL 和原始异常交给观察者。
         *
         * @param sql     要执行的参数化语句
         * @param failure 语句执行时捕获的原始异常
         */
        default void logException(String sql, SQLException failure) {
        }
    }

    /**
     * 在 MyBatis 执行写入时通知观察者的拦截器。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
    static final class WriteProbe implements Interceptor {
        /**
         * 接收写入探针通知的观察者。
         */
        private final Observer observer;

        /**
         * 将 Mapper 的写入生命周期事件交给观察者。
         *
         * @param observer 接收数据库写入通知的观察者
         */
        WriteProbe(Observer observer) {
            this.observer = observer;
        }

        /**
         * 在执行 Mapper 写入时通知观察者并保留原始执行结果。
         *
         * @param invocation 正在执行的 Mapper 调用
         * @return 被拦截的 Mapper 调用结果
         * @throws Throwable 底层 SQL 执行或拦截回调失败时
         */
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
