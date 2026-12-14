package io.ddd4j.data.mq.store.mybatis;

import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;

import javax.sql.DataSource;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Objects;
import java.util.UUID;

/**
 * 在内存数据库上验证 MyBatis 收件去重与发件状态流转。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MybatisMQStoreTest extends MybatisMQStoreContract {
    /**
     * 连接本次消息存储契约用例的数据库。
     *
     * @return 支付表和消息表共享的数据源
     */
    @Override
    DataSource dataSource() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
        return source;
    }

    /**
     * 为消息事务契约初始化对应数据库的表结构。
     *
     * @param connection 本次操作使用的数据库连接
     * @throws Exception 读取测试脚本或初始化数据表失败时
     */
    @Override
    void createSchema(Connection connection) throws Exception {
        try (InputStreamReader sql = new InputStreamReader(Objects.requireNonNull(
                getClass().getClassLoader().getResourceAsStream(SCHEMA)), StandardCharsets.UTF_8)) {
            RunScript.execute(connection, sql);
        }
    }
}
