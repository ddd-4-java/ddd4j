/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.projection.r2dbc;

import io.ddd4j.core.cqrs.readmodel.ProjectionCommitResult;
import io.ddd4j.core.cqrs.readmodel.ProjectionConcurrentModificationException;
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration;
import io.r2dbc.postgresql.PostgresqlConnectionFactory;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用真实 PostgreSQL 验证 R2DBC 投影视图与检查点的条件提交。
 */
@Testcontainers(disabledWithoutDocker = true)
class R2dbcProjectionCommitterPostgresIT {

    private static final String STREAM = "orders";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private ConnectionFactory connectionFactory;
    private R2dbcProjectionCommitter committer;

    @BeforeEach
    void setUp() {
        connectionFactory = new PostgresqlConnectionFactory(PostgresqlConnectionConfiguration.builder()
                .host(POSTGRES.getHost())
                .port(POSTGRES.getMappedPort(5432))
                .database(POSTGRES.getDatabaseName())
                .username(POSTGRES.getUsername())
                .password(POSTGRES.getPassword())
                .build());
        execute("drop table if exists projection_view").block();
        execute("drop table if exists ddd4j_projection_position").block();
        execute("create table ddd4j_projection_position ("
                + "stream_id varchar(250) primary key, next_event_number bigint not null)").block();
        execute("create table projection_view ("
                + "stream_id varchar(250) primary key, next_event_number bigint not null)").block();
        committer = new R2dbcProjectionCommitter(connectionFactory);
    }

    @Test
    void postgresCommitUpdatesViewAndCheckpointTogether() {
        seed("ddd4j_projection_position", 5L);
        StepVerifier.create(committer.commit(STREAM, 5L, 11L, connection -> upsertView(connection, 11L)))
                .expectNext(ProjectionCommitResult.COMMITTED).verifyComplete();
        assertThat(position("ddd4j_projection_position")).isEqualTo(11L);
        assertThat(position("projection_view")).isEqualTo(11L);
    }

    @Test
    void postgresStalePositionSkipsViewWork() {
        seed("ddd4j_projection_position", 11L);
        AtomicBoolean called = new AtomicBoolean();
        StepVerifier.create(committer.commit(STREAM, 5L, 19L, connection -> {
                    called.set(true);
                    return Mono.empty();
                }))
                .expectNext(ProjectionCommitResult.SUPERSEDED).verifyComplete();
        assertThat(called).isFalse();
        assertThat(position("ddd4j_projection_position")).isEqualTo(11L);
        assertThat(position("projection_view")).isEqualTo(-1L);
    }

    @Test
    void postgresViewFailureRollsBackBothChanges() {
        seed("ddd4j_projection_position", 5L);
        seed("projection_view", 5L);
        StepVerifier.create(committer.commit(STREAM, 5L, 11L,
                        connection -> upsertView(connection, 11L)
                                .then(Mono.error(new IllegalStateException("view failed")))))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && "view failed".equals(error.getMessage()))
                .verify();
        assertThat(position("ddd4j_projection_position")).isEqualTo(5L);
        assertThat(position("projection_view")).isEqualTo(5L);
    }

    @Test
    void postgresConcurrentAdvanceRollsBackViewWork() {
        seed("ddd4j_projection_position", 5L);
        seed("projection_view", 5L);
        StepVerifier.create(committer.commit(STREAM, 5L, 11L,
                        connection -> upsertView(connection, 11L).then(advanceIndependently(9L))))
                .expectError(ProjectionConcurrentModificationException.class).verify();
        assertThat(position("ddd4j_projection_position")).isEqualTo(9L);
        assertThat(position("projection_view")).isEqualTo(5L);
    }

    private Mono<Void> upsertView(Connection connection, long nextPosition) {
        return Mono.from(connection.createStatement("insert into projection_view "
                        + "(stream_id, next_event_number) values ($1, $2) on conflict(stream_id) "
                        + "do update set next_event_number=excluded.next_event_number")
                .bind(0, STREAM)
                .bind(1, nextPosition)
                .execute()).flatMap(result -> Mono.from(result.getRowsUpdated())).then();
    }

    private Mono<Void> advanceIndependently(long nextPosition) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement("update ddd4j_projection_position "
                                        + "set next_event_number=$1 where stream_id=$2")
                                .bind(0, nextPosition)
                                .bind(1, STREAM)
                                .execute())
                                .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }

    private void seed(String table, long nextPosition) {
        execute("insert into " + table + " (stream_id, next_event_number) values ('"
                + STREAM + "', " + nextPosition + ")").block();
    }

    private long position(String table) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement("select next_event_number from "
                                        + table + " where stream_id='" + STREAM + "'").execute())
                                .flatMap(result -> Mono.from(result.map((row, metadata) -> row.get(0, Long.class)))),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close())).defaultIfEmpty(-1L).block();
    }

    private Mono<Void> execute(String sql) {
        return Mono.usingWhen(connectionFactory.create(), connection ->
                        Mono.from(connection.createStatement(sql).execute())
                                .flatMap(result -> Mono.from(result.getRowsUpdated())).then(),
                connection -> Mono.from(connection.close()),
                (connection, error) -> Mono.from(connection.close()),
                connection -> Mono.from(connection.close()));
    }
}
