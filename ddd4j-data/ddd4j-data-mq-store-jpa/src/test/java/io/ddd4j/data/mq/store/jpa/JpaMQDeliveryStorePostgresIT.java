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
package io.ddd4j.data.mq.store.jpa;

import com.google.common.collect.ImmutableMap;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.Persistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用真实 PostgreSQL 验证 Outbox 条件认领与 Inbox 唯一键并发语义。
 */
@Testcontainers(disabledWithoutDocker = true)
class JpaMQDeliveryStorePostgresIT {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(60), 12, Duration.ofSeconds(1), Duration.ofSeconds(60), 0.0D);

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private EntityManagerFactory entityManagerFactory;

    @BeforeEach
    void setUp() {
        entityManagerFactory = Persistence.createEntityManagerFactory("ddd4j-data-mq-store-test", ImmutableMap.of(
                "javax.persistence.jdbc.driver", "org.postgresql.Driver",
                "javax.persistence.jdbc.url", POSTGRES.getJdbcUrl(),
                "javax.persistence.jdbc.user", POSTGRES.getUsername(),
                "javax.persistence.jdbc.password", POSTGRES.getPassword(),
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.hbm2ddl.auto", "create-drop"));
    }

    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    @Test
    void twoWorkersCanOnlyClaimOnePostgresRecord() throws Exception {
        append(outbox("race-claim"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<List<MQOutboxRecord>> first = executor.submit(() -> claimAfterSignal(ready, start, "worker-a"));
            Future<List<MQOutboxRecord>> second = executor.submit(() -> claimAfterSignal(ready, start, "worker-b"));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<MQOutboxRecord> firstResult = first.get(15, TimeUnit.SECONDS);
            List<MQOutboxRecord> secondResult = second.get(15, TimeUnit.SECONDS);
            assertThat(firstResult.size() + secondResult.size()).isEqualTo(1);
            List<MQOutboxRecord> winner = firstResult.isEmpty() ? secondResult : firstResult;
            assertThat(winner.get(0).attempts()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void expiredLeaseRejectsPreviousOwnerOnPostgres() {
        append(outbox("lease-1"));
        assertThat(claim("worker-a", NOW)).hasSize(1);
        assertThat(claim("worker-b", NOW)).isEmpty();

        assertThat(claim("worker-b", NOW.plusSeconds(61))).singleElement()
                .satisfies(record -> {
                    assertThat(record.leaseOwner()).isEqualTo("worker-b");
                    assertThat(record.attempts()).isEqualTo(2);
                });
        boolean previousOwner = independent(store -> store.markPublished("lease-1", "worker-a", NOW.plusSeconds(62)));
        boolean currentOwner = independent(store -> store.markPublished("lease-1", "worker-b", NOW.plusSeconds(62)));
        assertThat(previousOwner).isFalse();
        assertThat(currentOwner).isTrue();
    }

    @Test
    void postgresInboxAllowsOnlyOneConcurrentFirstRecord() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> first = executor.submit(() -> insertInbox(ready, start));
            Future<Boolean> second = executor.submit(() -> insertInbox(ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            int inserted = (first.get(15, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(15, TimeUnit.SECONDS) ? 1 : 0);
            assertThat(inserted).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        EntityManager duplicate = entityManagerFactory.createEntityManager();
        duplicate.getTransaction().begin();
        assertThat(new JpaMQInboxStore(duplicate).recordIfAbsent("consumer-race", "race-1", NOW)).isFalse();
        duplicate.getTransaction().commit();
        duplicate.close();

        EntityManager rollback = entityManagerFactory.createEntityManager();
        rollback.getTransaction().begin();
        assertThat(new JpaMQInboxStore(rollback).recordIfAbsent("consumer-race", "rollback-1", NOW)).isTrue();
        rollback.getTransaction().rollback();
        rollback.close();

        EntityManager retry = entityManagerFactory.createEntityManager();
        retry.getTransaction().begin();
        assertThat(new JpaMQInboxStore(retry).recordIfAbsent("consumer-race", "rollback-1", NOW)).isTrue();
        retry.getTransaction().commit();
        retry.close();
    }

    private List<MQOutboxRecord> claimAfterSignal(CountDownLatch ready, CountDownLatch start, String owner)
            throws Exception {
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        return claim(owner, NOW);
    }

    private boolean insertInbox(CountDownLatch ready, CountDownLatch start) throws Exception {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        try {
            boolean inserted = new JpaMQInboxStore(entityManager).recordIfAbsent("consumer-race", "race-1", NOW);
            entityManager.getTransaction().commit();
            return inserted;
        } catch (RuntimeException exception) {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            return false;
        } finally {
            entityManager.close();
        }
    }

    private List<MQOutboxRecord> claim(String owner, Instant now) {
        return independent(store -> store.claim(owner, now, 10, POLICY));
    }

    private <T> T independent(Function<JpaMQOutboxStore, T> work) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            return work.apply(new JpaMQOutboxStore(entityManager));
        } finally {
            entityManager.close();
        }
    }

    private void append(MQOutboxRecord record) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        try {
            new JpaMQOutboxStore(entityManager).append(record);
            entityManager.getTransaction().commit();
        } finally {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            entityManager.close();
        }
    }

    private MQOutboxRecord outbox(String messageId) {
        return MQOutboxRecord.pending(messageId, "catalog.orders", "{\"eventType\":\"catalog.order\"}",
                ImmutableMap.of("ddd4j-message-id", messageId), NOW);
    }
}
