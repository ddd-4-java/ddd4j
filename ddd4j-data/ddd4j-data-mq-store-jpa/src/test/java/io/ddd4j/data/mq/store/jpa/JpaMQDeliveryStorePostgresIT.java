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
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class JpaMQDeliveryStorePostgresIT {

    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 测试派发器使用的租约与重试策略。
     */
    private static final MQDeliveryPolicy POLICY = new MQDeliveryPolicy(
            Duration.ofSeconds(60), 12, Duration.ofSeconds(1), Duration.ofSeconds(60), 0.0D);

    /**
     * 集成用例独享的 PostgreSQL 容器。
     */
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    /**
     * 为相互独立的测试事务提供实体管理器的工厂。
     */
    private EntityManagerFactory entityManagerFactory;

    /**
     * 为本轮用例建立隔离的数据库访问环境。
     */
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

    /**
     * 关闭本轮测试创建的实体管理器工厂。
     */
    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    /**
     * 两个工作线程竞争同一条 PostgreSQL 记录时只有一个领取成功。
     *
     * @throws Exception 等待并发任务或读取事务执行结果失败时
     */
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

    /**
     * PostgreSQL 租约过期后拒绝原持有者的操作。
     */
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

    /**
     * PostgreSQL 收件箱的并发首次登记只有一个成功。
     *
     * @throws Exception 等待并发任务或读取事务执行结果失败时
     */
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

    /**
     * 等待并发任务就绪后同时发起租约竞争。
     *
     * @param ready 记录参与竞争的任务是否已就绪的闭锁
     * @param start 允许所有竞争任务同时开始的信号
     * @param owner 本轮领取使用的派发者标识
     * @return 当前任务实际领取的消息
     * @throws Exception 等待并发任务或读取事务执行结果失败时
     */
    private List<MQOutboxRecord> claimAfterSignal(CountDownLatch ready, CountDownLatch start, String owner)
            throws Exception {
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        return claim(owner, NOW);
    }

    /**
     * 等待并发任务就绪后登记同一条收件箱消息。
     *
     * @param ready 记录参与竞争的任务是否已就绪的闭锁
     * @param start 允许所有竞争任务同时开始的信号
     * @return 仅首次登记成功时为 {@code true}
     * @throws Exception 等待并发任务或读取事务执行结果失败时
     */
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

    /**
     * 以指定的租约持有者领取到期消息。
     *
     * @param owner 本轮领取使用的派发者标识
     * @param now   当前操作的时间基准
     * @return 持有当前租约的消息列表
     */
    private List<MQOutboxRecord> claim(String owner, Instant now) {
        return independent(store -> store.claim(owner, now, 10, POLICY));
    }

    /**
     * 在独立于调用方的事务中执行读写。
     *
     * @param <T>  操作结果类型
     * @param work 需在测试事务中完成的读写
     * @return 独立事务的操作结果
     */
    private <T> T independent(Function<JpaMQOutboxStore, T> work) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            return work.apply(new JpaMQOutboxStore(entityManager));
        } finally {
            entityManager.close();
        }
    }

    /**
     * 在测试业务事务中登记一条待发消息。
     *
     * @param record 包含投递状态的发件箱记录
     */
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

    /**
     * 创建等待派发的测试消息。
     *
     * @param messageId 全局消息标识
     * @return 带固定目标和给定消息标识的待发记录
     */
    private MQOutboxRecord outbox(String messageId) {
        return MQOutboxRecord.pending(messageId, "catalog.orders", "{\"eventType\":\"catalog.order\"}",
                ImmutableMap.of("ddd4j-message-id", messageId), NOW);
    }
}
