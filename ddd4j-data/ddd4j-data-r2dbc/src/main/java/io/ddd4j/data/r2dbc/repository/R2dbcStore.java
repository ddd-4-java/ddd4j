package io.ddd4j.data.r2dbc.repository;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Statement;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * 无业务主键的响应式存储共享的事务检查与参数绑定，连接生命周期归调用方。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class R2dbcStore {

    /**
     * 子类只持有各自操作所需的资源。
     */
    protected R2dbcStore() {
    }

    /**
     * 检查调用方提供的连接是否允许事务写入。
     *
     * @param connection 调用方提供的连接
     * @param message    误用自动提交连接时的操作提示
     */
    protected final void requireTransaction(Connection connection, String message) {
        if (connection.isAutoCommit()) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * 按驱动要求区分空值类型绑定和普通值绑定。
     *
     * @param statement 待绑定语句
     * @param index     从零开始的参数序号
     * @param value     可空值，时间点以 UTC 绑定
     * @param type      空值的数据库绑定类型
     */
    protected final void bindNullable(Statement statement, int index, Object value, Class<?> type) {
        if (Objects.isNull(value)) {
            statement.bindNull(index, type);
        } else if (value instanceof Instant) {
            statement.bind(index, ((Instant) value).atOffset(ZoneOffset.UTC));
        } else {
            statement.bind(index, value);
        }
    }
}
