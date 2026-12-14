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

import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.mq.store.jpa.entity.MessageStoreEntity;
import io.ddd4j.data.mq.store.jpa.entity.OutboxRecordEntity;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.delivery.MQOutboxStore;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * 以 JPA 条件更新实现 Outbox 的短事务领取、确认、重试与重放。
 *
 * <p>{@link #append} 必须加入业务事务；其他入口使用独立短事务，保证 Broker
 * 调用不会长期占用业务数据库锁。旧 owner 不能确认或重排已被接管的消息。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class JpaMQOutboxStore implements MQOutboxStore {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    protected final EntityManager entityManager;

    /**
     * 使用当前操作绑定的实体管理器；本类不作为跨线程共享实例使用。
     *
     * @param entityManager 当前业务或短事务绑定的实体管理器
     */
    public JpaMQOutboxStore(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    /**
     * 校验消息记录能随当前业务事务一同提交或回滚。
     *
     * @param message 事务缺失时的提示，Panache 子类仅允许已加入的 JTA 事务
     */
    protected void requireBusinessTransaction(String message) {
        JpaAggregateRepository.requireTransaction(entityManager, message);
    }

    /**
     * 在调用方业务事务中持久化待投递记录，失败时由调用方整体回滚。
     *
     * @param record 待写入或投递的消息
     */
    @Override
    public void append(MQOutboxRecord record) {
        Objects.requireNonNull(record, "record must not be null");
        requireBusinessTransaction("append requires an active business transaction");
        entityManager.persist(OutboxRecordEntityMapper.toEntity(record));
        entityManager.flush();
    }

    /**
     * 在独立短事务内原子领取待投递或过期租约记录。
     *
     * @param leaseOwner 本次派发的租约持有者
     * @param now        本轮操作的时间基准
     * @param limit      本轮操作的记录数上限
     * @param policy     决定租约时长和重试上限的投递策略
     * @return 本轮实际领取的记录
     */
    @Override
    public List<MQOutboxRecord> claim(String leaseOwner, Instant now, int limit, MQDeliveryPolicy policy) {
        if (StrKit.isBlank(leaseOwner)) {
            throw new IllegalArgumentException("leaseOwner must not be blank");
        }
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be greater than zero");
        }
        Objects.requireNonNull(now, "now must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return independent("claim", () -> {
            List<Long> candidateIds = entityManager.createQuery(
                            "select e.id from OutboxRecordEntity e "
                                    + "where e.deleted = 0 and e.availableAt <= :now and (e.status = :pending "
                                    + "or (e.status = :leased and e.leaseUntil < :now)) "
                                    + "order by e.availableAt, e.messageId", Long.class)
                    .setParameter("now", now)
                    .setParameter("pending", MQOutboxStatus.PENDING)
                    .setParameter("leased", MQOutboxStatus.LEASED)
                    .setMaxResults(limit)
                    .getResultList();
            List<MQOutboxRecord> claimed = new ArrayList<>(candidateIds.size());
            for (Long rowId : candidateIds) {
                int updated = entityManager.createQuery(
                                "update OutboxRecordEntity e set e.status = :leased, "
                                        + "e.leaseOwner = :owner, e.leaseUntil = :until, e.attempts = e.attempts + 1, e.updatedTime = :updatedTime "
                                        + "where e.id = :rowId and e.deleted = 0 and e.availableAt <= :now and (e.status = :pending "
                                        + "or (e.status = :leased and e.leaseUntil < :now))")
                        .setParameter("leased", MQOutboxStatus.LEASED)
                        .setParameter("owner", leaseOwner)
                        .setParameter("until", now.plus(policy.leaseDuration()))
                        .setParameter("rowId", rowId)
                        .setParameter("updatedTime", MessageStoreEntity.utcNow())
                        .setParameter("pending", MQOutboxStatus.PENDING)
                        .setParameter("now", now)
                        .executeUpdate();
                if (updated == 1) {
                    OutboxRecordEntity entity = entityManager.find(OutboxRecordEntity.class, rowId);
                    entityManager.refresh(entity);
                    claimed.add(OutboxRecordEntityMapper.toRecord(entity));
                }
            }
            return claimed;
        });
    }

    /**
     * 仅由未过期租约的持有者确认 Broker 已接收。
     *
     * @param messageId   全局消息标识
     * @param leaseOwner  本次派发的租约持有者
     * @param publishedAt 代理确认接收消息的时间
     * @return 发布状态写入成功时为 {@code true}
     */
    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(leaseOwner, "leaseOwner must not be null");
        Objects.requireNonNull(publishedAt, "publishedAt must not be null");
        return independent("markPublished", () -> entityManager.createQuery(
                        "update OutboxRecordEntity e set e.status = :published, e.publishedAt = :publishedAt, e.updatedTime = :updatedTime "
                                + "where e.messageId = :messageId and e.deleted = 0 and e.leaseOwner = :owner "
                                + "and e.status = :leased and e.leaseUntil >= :publishedAt")
                .setParameter("updatedTime", MessageStoreEntity.utcNow())
                .setParameter("published", MQOutboxStatus.PUBLISHED)
                .setParameter("publishedAt", publishedAt)
                .setParameter("messageId", messageId)
                .setParameter("owner", leaseOwner)
                .setParameter("leased", MQOutboxStatus.LEASED)
                .executeUpdate() == 1);
    }

    /**
     * 仅由未过期租约的持有者登记重试或死信，使用当前 attempts 判断上限。
     *
     * @param messageId  全局消息标识
     * @param leaseOwner 本次派发的租约持有者
     * @param failedAt   本次投递失败的时间
     * @param lastError  最近一次投递失败的原因
     * @param policy     决定租约时长和重试上限的投递策略
     * @return 成功变更投递状态时为 {@code true}
     */
    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                              MQDeliveryPolicy policy) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(leaseOwner, "leaseOwner must not be null");
        Objects.requireNonNull(failedAt, "failedAt must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        return independent("reschedule", () -> {
            List<Integer> attempts = entityManager.createQuery(
                            "select e.attempts from OutboxRecordEntity e where e.messageId = :messageId and e.deleted = 0 "
                                    + "and e.leaseOwner = :owner and e.status = :leased and e.leaseUntil >= :failedAt",
                            Integer.class)
                    .setParameter("messageId", messageId)
                    .setParameter("owner", leaseOwner)
                    .setParameter("leased", MQOutboxStatus.LEASED)
                    .setParameter("failedAt", failedAt)
                    .getResultList();
            if (attempts.isEmpty()) {
                return false;
            }
            int currentAttempts = attempts.get(0);
            MQOutboxStatus nextStatus = policy.exhausted(currentAttempts)
                    ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
            Instant nextAvailableAt = policy.nextAvailableAt(currentAttempts, failedAt, Math.random());
            return entityManager.createQuery(
                            "update OutboxRecordEntity e set e.status = :status, e.availableAt = :availableAt, "
                                    + "e.leaseOwner = null, e.leaseUntil = null, e.lastError = :lastError, e.updatedTime = :updatedTime "
                                    + "where e.messageId = :messageId and e.deleted = 0 and e.leaseOwner = :owner "
                                    + "and e.status = :leased and e.leaseUntil >= :failedAt and e.attempts = :attempts")
                    .setParameter("updatedTime", MessageStoreEntity.utcNow())
                    .setParameter("status", nextStatus)
                    .setParameter("availableAt", nextAvailableAt)
                    .setParameter("lastError", lastError)
                    .setParameter("messageId", messageId)
                    .setParameter("owner", leaseOwner)
                    .setParameter("leased", MQOutboxStatus.LEASED)
                    .setParameter("failedAt", failedAt)
                    .setParameter("attempts", currentAttempts)
                    .executeUpdate() == 1;
        });
    }

    /**
     * 将死信重置为待投递，清空旧租约、错误和尝试次数。
     *
     * @param messageId   全局消息标识
     * @param availableAt 消息下一次可领取的时间
     * @return 成功重置死信时为 {@code true}
     */
    @Override
    public boolean replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(availableAt, "availableAt must not be null");
        return independent("replay", () -> entityManager.createQuery(
                        "update OutboxRecordEntity e set e.status = :pending, e.availableAt = :availableAt, "
                                + "e.leaseOwner = null, e.leaseUntil = null, e.attempts = 0, "
                                + "e.lastError = null, e.publishedAt = null, e.updatedTime = :updatedTime "
                                + "where e.messageId = :messageId and e.deleted = 0 and e.status = :dead")
                .setParameter("updatedTime", MessageStoreEntity.utcNow())
                .setParameter("pending", MQOutboxStatus.PENDING)
                .setParameter("availableAt", availableAt)
                .setParameter("messageId", messageId)
                .setParameter("dead", MQOutboxStatus.DEAD)
                .executeUpdate() == 1);
    }

    /**
     * 在独立短事务中执行操作并提交，失败时完整回滚。JTA 适配器可覆盖事务边界。
     *
     * @param operation 操作名
     * @param action    需要事务保护的读写
     * @param <T>       返回值类型
     * @return 操作结果
     */
    protected <T> T independent(String operation, Supplier<T> action) {
        return JpaAggregateRepository.executeIndependent(entityManager,
                operation + " must run in an independent short transaction", action);
    }
}
