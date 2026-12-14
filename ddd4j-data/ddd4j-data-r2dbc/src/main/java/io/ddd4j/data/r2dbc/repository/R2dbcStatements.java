package io.ddd4j.data.r2dbc.repository;

import io.r2dbc.spi.Connection;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 在给定连接上绑定可空参数和执行更新。连接和事务的生命周期由调用方管理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcStatements {

    private R2dbcStatements() {
    }

    /**
     * 按驱动要求区分空值类型绑定和普通值绑定。
     *
     * @param statement 待绑定语句
     * @param index     从零开始的参数序号
     * @param value     可空值，时间点以 UTC 绑定
     * @param type      空值的数据库绑定类型
     */
    public static void bindNullable(Statement statement, int index, Object value, Class<?> type) {
        if (Objects.isNull(value)) {
            statement.bindNull(index, type);
        } else if (value instanceof Instant) {
            statement.bind(index, ((Instant) value).atOffset(ZoneOffset.UTC));
        } else {
            statement.bind(index, value);
        }
    }

    /**
     * 订阅时创建语句，按顺序绑定并读取驱动返回的更新行数。
     *
     * @param connection 当前事务的连接
     * @param sql        参数化更新语句
     * @param binder     按驱动索引绑定参数的操作
     * @return 受影响行数
     */
    public static Mono<Long> execute(Connection connection, String sql, UnaryOperator<Statement> binder) {
        return Mono.defer(() -> Mono.from(binder.apply(connection.createStatement(sql)).execute())
                .flatMap(result -> Mono.from(result.getRowsUpdated())));
    }
}
