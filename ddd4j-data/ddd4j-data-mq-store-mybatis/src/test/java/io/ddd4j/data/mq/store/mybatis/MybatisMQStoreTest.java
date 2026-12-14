package io.ddd4j.data.mq.store.mybatis;

import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;

import javax.sql.DataSource;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Objects;
import java.util.UUID;

class MybatisMQStoreTest extends MybatisMQStoreContract {
    @Override
    DataSource dataSource() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL");
        return source;
    }

    @Override
    void createSchema(Connection connection) throws Exception {
        try (InputStreamReader sql = new InputStreamReader(Objects.requireNonNull(
                getClass().getClassLoader().getResourceAsStream(SCHEMA)), StandardCharsets.UTF_8)) {
            RunScript.execute(connection, sql);
        }
    }
}
