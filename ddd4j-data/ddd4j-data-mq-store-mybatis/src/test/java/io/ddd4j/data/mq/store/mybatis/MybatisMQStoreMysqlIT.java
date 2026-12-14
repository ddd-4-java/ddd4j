package io.ddd4j.data.mq.store.mybatis;

import com.mysql.cj.jdbc.MysqlDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 在 MySQL 验证消息收发事务、物理主键、去重标识和审计列。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class MybatisMQStoreMysqlIT extends MybatisMQStoreContract {
    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4").withInitScript(SCHEMA);

    /**
     * MySQL 表将行主键与消息标识分开并提供审计列。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
    @Test
    void mysqlSchemaSeparatesRowIdentityFromMessageIdentityAndDefinesAuditFields() throws SQLException {
        for (String table : new String[]{"ddd4j_mq_outbox", "ddd4j_mq_inbox"}) {
            try (Connection connection = dataSource().getConnection();
                 PreparedStatement fields = connection.prepareStatement("""
                         SELECT column_name, column_key, extra
                         FROM information_schema.columns
                         WHERE table_schema = DATABASE() AND table_name = ? AND column_name IN
                         ('id','tenant_id','created_by','created_time','updated_by','updated_time','deleted')
                         ORDER BY ordinal_position
                         """)) {
                fields.setString(1, table);
                try (ResultSet rows = fields.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("id", rows.getString("column_name"));
                    assertEquals("PRI", rows.getString("column_key"));
                    assertTrue(rows.getString("extra").contains("auto_increment"));
                    int found = 1;
                    while (rows.next()) {
                        found++;
                    }
                    assertEquals(7, found);
                }
            }
        }
    }

    /**
     * 连接本次消息存储契约用例的数据库。
     *
     * @return 支付表和消息表共享的数据源
     */
    @Override
    DataSource dataSource() {
        MysqlDataSource source = new MysqlDataSource();
        source.setURL(MYSQL.getJdbcUrl());
        source.setUser(MYSQL.getUsername());
        source.setPassword(MYSQL.getPassword());
        return source;
    }
}
