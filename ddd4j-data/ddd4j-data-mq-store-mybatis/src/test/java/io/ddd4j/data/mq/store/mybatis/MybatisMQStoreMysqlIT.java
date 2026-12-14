package io.ddd4j.data.mq.store.mybatis;

import com.mysql.cj.jdbc.MysqlDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.PreparedStatement;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class MybatisMQStoreMysqlIT extends MybatisMQStoreContract {
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4").withInitScript(SCHEMA);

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

    @Override
    DataSource dataSource() {
        MysqlDataSource source = new MysqlDataSource();
        source.setURL(MYSQL.getJdbcUrl());
        source.setUser(MYSQL.getUsername());
        source.setPassword(MYSQL.getPassword());
        return source;
    }
}
