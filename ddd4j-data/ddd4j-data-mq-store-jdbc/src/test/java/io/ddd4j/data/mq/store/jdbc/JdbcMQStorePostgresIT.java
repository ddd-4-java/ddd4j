package io.ddd4j.data.mq.store.jdbc;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

@Testcontainers(disabledWithoutDocker = true)
class JdbcMQStorePostgresIT extends JdbcMQStoreContract {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Override
    DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    @Override
    void createSchema(Connection connection) throws SQLException {
        try (Statement sql = connection.createStatement()) {
            sql.execute("create table if not exists ddd4j_mq_outbox (message_id varchar(128) primary key, "
                    + "destination varchar(512) not null, payload text not null, headers text, status varchar(16) not null, "
                    + "available_at timestamptz not null, lease_owner varchar(128), lease_until timestamptz, "
                    + "attempts integer not null, last_error text, published_at timestamptz)");
            sql.execute("create table if not exists ddd4j_mq_inbox (consumer_id varchar(128) not null, "
                    + "message_id varchar(128) not null, processed_at timestamptz not null, "
                    + "primary key (consumer_id, message_id))");
        }
    }
}
