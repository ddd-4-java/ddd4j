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

import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.data.mq.store.jpa.entity.InboxRecordEntity;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.EntityTransaction;
import javax.persistence.Persistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 通过真实 Hibernate 与 H2 验证 Outbox/Inbox 的事务、竞争和恢复语义。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class JpaMQDeliveryStoreTest {

    /**
     * 计算消息可用时间和租约边界的固定时刻。
     */
    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    /**
     * 为相互独立的测试事务提供实体管理器的工厂。
     */
    private EntityManagerFactory entityManagerFactory;

    /**
     * 为本轮用例建立隔离的数据库访问环境。
     */
    @BeforeEach
    void setUp() {
        entityManagerFactory = Persistence.createEntityManagerFactory("ddd4j-data-mq-store-test");
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        EntityTransaction transaction = entityManager.getTransaction();
        transaction.begin();
        entityManager.createQuery("delete from OutboxRecordEntity").executeUpdate();
        entityManager.createQuery("delete from InboxRecordEntity").executeUpdate();
        transaction.commit();
        entityManager.close();
    }

    /**
     * 关闭本轮测试创建的实体管理器工厂。
     */
    @AfterEach
    void tearDown() {
        entityManagerFactory.close();
    }

    /**
     * 消息实体复用审计映射，批量更新保留创建时间。
     */
    @Test
    void messageAuditUsesSharedMappingAndBulkUpdatesKeepCreationTime() {
        assertThat(AuditEntityBase.class.isAssignableFrom(InboxRecordEntity.class)).isTrue();
        append(outbox("audit"));
        AuditEntityBase created = findOutbox("audit");
        assertThat(created.getCreatedTime()).isNotNull();
        assertThat(created.getCreatedTime().getNano() % 1_000_000).isZero();
        assertThat(created.getUpdatedTime()).isNull();
        assertThat(created.getCreatedBy()).isZero();
        assertThat(created.getUpdatedBy()).isZero();
        assertThat(created.getDeleted()).isZero();

        assertThat(newStore().claim("worker", NOW, 1, policy(3))).hasSize(1);
        AuditEntityBase claimed = findOutbox("audit");
        assertThat(claimed.getCreatedTime()).isEqualTo(created.getCreatedTime());
        assertThat(claimed.getUpdatedTime()).isAfterOrEqualTo(created.getCreatedTime());
        assertThat(claimed.getUpdatedTime().getNano() % 1_000_000).isZero();
    }

    /**
     * 发件箱登记随调用方事务一起回滚。
     */
    @Test
    void outboxAppendMustJoinAndRollbackCallerTransaction() {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        new JpaMQOutboxStore(entityManager).append(outbox("rollback-1"));
        entityManager.getTransaction().rollback();
        entityManager.close();

        assertThat(findOutbox("rollback-1")).isNull();

        EntityManager committed = entityManagerFactory.createEntityManager();
        committed.getTransaction().begin();
        new JpaMQOutboxStore(committed).append(outbox("commit-1"));
        committed.getTransaction().commit();
        committed.close();
        assertThat(findOutbox("commit-1")).isNotNull();
    }

    /**
     * 过期消息可以重新领取，失去租约的执行者无法完成投递。
     */
    @Test
    void claimAndOwnershipMustSurviveExpiryWhileRejectingStaleOwner() {
        append(outbox("message-1"));
        append(outbox("message-2"));
        MQDeliveryPolicy policy = policy(12);

        List<MQOutboxRecord> claimed = newStore().claim("worker-a", NOW, 10, policy);
        assertThat(claimed).hasSize(2).allSatisfy(record -> {
            assertThat(record.leaseOwner()).isEqualTo("worker-a");
            assertThat(record.attempts()).isEqualTo(1);
            assertThat(record.status()).isEqualTo(MQOutboxStatus.LEASED);
        });
        assertThat(newStore().claim("worker-b", NOW, 10, policy)).isEmpty();
        assertThat(newStore().markPublished("message-1", "worker-b", NOW)).isFalse();
        assertThat(newStore().reschedule("message-1", "worker-b", NOW, "wrong owner", policy)).isFalse();

        assertThat(newStore().reschedule("message-1", "worker-a", NOW.plusSeconds(1), "failed", policy)).isTrue();
        assertThat(newStore().markPublished("message-1", "worker-a", NOW.plusSeconds(2))).isFalse();

        List<MQOutboxRecord> recovered = newStore().claim("worker-b", NOW.plusSeconds(61), 10, policy);
        assertThat(recovered).hasSize(2).allSatisfy(record -> {
            assertThat(record.leaseOwner()).isEqualTo("worker-b");
            assertThat(record.attempts()).isEqualTo(2);
        });
        assertThat(newStore().markPublished("message-1", "worker-a", NOW.plusSeconds(62))).isFalse();
        assertThat(newStore().markPublished("message-1", "worker-b", NOW.plusSeconds(62))).isTrue();
        assertThat(newStore().markPublished("message-2", "worker-b", NOW.plusSeconds(62))).isTrue();
    }

    /**
     * 用尽重试次数的记录进入死信，显式重放时重置投递状态。
     */
    @Test
    void exhaustedRecordMustBecomeDeadAndExplicitReplayMustResetDelivery() {
        append(outbox("dead-1"));
        MQDeliveryPolicy policy = policy(1);
        newStore().claim("worker-a", NOW, 1, policy);

        assertThat(newStore().reschedule("dead-1", "worker-a", NOW.plusSeconds(1), "fatal", policy)).isTrue();
        OutboxRecordEntity dead = findOutbox("dead-1");
        assertThat(dead.getStatus()).isEqualTo(MQOutboxStatus.DEAD);
        assertThat(dead.getLastError()).isEqualTo("fatal");
        assertThat(newStore().claim("worker-b", NOW.plusSeconds(120), 10, policy)).isEmpty();

        assertThat(newStore().replay("dead-1", NOW.plusSeconds(120))).isTrue();
        OutboxRecordEntity replayed = findOutbox("dead-1");
        assertThat(replayed.getStatus()).isEqualTo(MQOutboxStatus.PENDING);
        assertThat(replayed.getAttempts()).isZero();
        assertThat(newStore().replay("dead-1", NOW.plusSeconds(121))).isFalse();
        assertThat(newStore().claim("worker-b", NOW.plusSeconds(120), 1, policy))
                .singleElement()
                .satisfies(record -> assertThat(record.attempts()).isEqualTo(1));
    }

    /**
     * 收件箱按消费者去重，回滚首次登记后允许重试。
     */
    @Test
    void inboxMustDeduplicatePerConsumerAndRollbackFirstRecord() {
        EntityManager first = entityManagerFactory.createEntityManager();
        first.getTransaction().begin();
        assertThat(new JpaMQInboxStore(first).recordIfAbsent("consumer-a", "message-1", NOW)).isTrue();
        first.getTransaction().commit();
        first.close();

        EntityManager duplicate = entityManagerFactory.createEntityManager();
        duplicate.getTransaction().begin();
        assertThat(new JpaMQInboxStore(duplicate).recordIfAbsent("consumer-a", "message-1", NOW)).isFalse();
        assertThat(new JpaMQInboxStore(duplicate).recordIfAbsent("consumer-b", "message-1", NOW)).isTrue();
        duplicate.getTransaction().commit();
        duplicate.close();

        EntityManager rollback = entityManagerFactory.createEntityManager();
        rollback.getTransaction().begin();
        assertThat(new JpaMQInboxStore(rollback).recordIfAbsent("consumer-a", "rollback-1", NOW)).isTrue();
        rollback.getTransaction().rollback();
        rollback.close();

        EntityManager retry = entityManagerFactory.createEntityManager();
        retry.getTransaction().begin();
        assertThat(new JpaMQInboxStore(retry).recordIfAbsent("consumer-a", "rollback-1", NOW)).isTrue();
        retry.getTransaction().commit();
        retry.close();
    }

    /**
     * 并发登记同一条收件箱消息时只有一次被认定为首次处理。
     *
     * @throws Exception 并发写入或读取登记结果失败时
     */
    @Test
    void concurrentInboxInsertMustAllowOnlyOneFirstRecord() throws Exception {
        EntityManagerFactory factory = entityManagerFactory;
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger firstInserts = new AtomicInteger();
        try {
            Future<Boolean> first = executor.submit(() -> insertInbox(factory, ready, start));
            Future<Boolean> second = executor.submit(() -> insertInbox(factory, ready, start));
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            firstInserts.addAndGet(inserted(first));
            firstInserts.addAndGet(inserted(second));
            assertThat(firstInserts.get()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }

        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        assertThat(new JpaMQInboxStore(entityManager).recordIfAbsent("consumer-race", "race-1", NOW)).isFalse();
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    /**
     * 等待并发任务就绪后登记同一条收件箱消息。
     *
     * @param factory 本轮投影操作使用的实体管理器工厂
     * @param ready   记录参与竞争的任务是否已就绪的闭锁
     * @param start   允许所有竞争任务同时开始的信号
     * @return 仅首次登记成功时为 {@code true}
     * @throws Exception 并发写入或读取登记结果失败时
     */
    private boolean insertInbox(EntityManagerFactory factory, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        EntityManager entityManager = factory.createEntityManager();
        EntityTransaction transaction = entityManager.getTransaction();
        transaction.begin();
        ready.countDown();
        assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
        try {
            boolean inserted = new JpaMQInboxStore(entityManager).recordIfAbsent("consumer-race", "race-1", NOW);
            transaction.commit();
            return inserted;
        } catch (RuntimeException exception) {
            if (transaction.isActive()) {
                transaction.rollback();
            }
            return false;
        } finally {
            entityManager.close();
        }
    }

    /**
     * 将并发登记的结果折算为成功次数。
     *
     * @param result 异步登记收件箱的执行结果
     * @return 首次登记计一，重复登记计零
     * @throws Exception 并发写入或读取登记结果失败时
     */
    private int inserted(Future<Boolean> result) throws Exception {
        try {
            return result.get(15, TimeUnit.SECONDS) ? 1 : 0;
        } catch (java.util.concurrent.ExecutionException exception) {
            return 0;
        }
    }

    /**
     * 为本轮派发创建 JPA 发件箱。
     *
     * @return 使用测试实体管理器工厂的存储
     */
    private JpaMQOutboxStore newStore() {
        return new JpaMQOutboxStore(entityManagerFactory.createEntityManager());
    }

    /**
     * 在测试业务事务中登记一条待发消息。
     *
     * @param record 包含投递状态的发件箱记录
     */
    private void append(MQOutboxRecord record) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        entityManager.getTransaction().begin();
        new JpaMQOutboxStore(entityManager).append(record);
        entityManager.getTransaction().commit();
        entityManager.close();
    }

    /**
     * 按消息标识从持久化上下文回读投递进度。
     *
     * @param messageId 全局消息标识
     * @return 发件箱实体快照
     */
    private OutboxRecordEntity findOutbox(String messageId) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        OutboxRecordEntity result = entityManager.createQuery(
                        "select e from OutboxRecordEntity e where e.messageId = :messageId", OutboxRecordEntity.class)
                .setParameter("messageId", messageId).getResultList().stream().findFirst().orElse(null);
        entityManager.close();
        return result;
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

    /**
     * 为重试和死信用例设置尝试上限。
     *
     * @param maxAttempts 允许尝试的最大次数
     * @return 本次派发使用的重试策略
     */
    private MQDeliveryPolicy policy(int maxAttempts) {
        return new MQDeliveryPolicy(Duration.ofSeconds(60), maxAttempts,
                Duration.ofSeconds(1), Duration.ofSeconds(60), 0.0D);
    }
}
