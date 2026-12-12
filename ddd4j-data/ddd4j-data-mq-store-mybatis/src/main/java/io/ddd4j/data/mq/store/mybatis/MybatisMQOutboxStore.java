package io.ddd4j.data.mq.store.mybatis;

import com.google.common.collect.ImmutableMap;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import io.ddd4j.kit.lang.JsonKit;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.message.MessageHeaders;

import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;

/** 业务会话追加，派发在同一数据源的独立 MyBatis 会话中完成。 */
public class MybatisMQOutboxStore implements MQOutboxStore {
    private static final TypeReference<Map<String, String>> HEADER_TYPE = new TypeReference<Map<String, String>>() { };
    private final SqlSession session;
    private final SqlSessionFactory dispatch;

    /** @param session 业务事务的 MyBatis 会话或宿主提供的会话代理 */
    public MybatisMQOutboxStore(SqlSession session) {
        this.session = MybatisStoreTransactions.prepare(session);
        this.dispatch = MybatisStoreTransactions.dispatch(session.getConfiguration());
    }

    @Override
    public void append(MQOutboxRecord record) {
        Objects.requireNonNull(record, "record");
        try {
            MybatisStoreTransactions.transaction(session);
            session.getMapper(MessageMapper.class).append(record,
                    JsonKit.DEFAULT_OBJECT_MAPPER.writeValueAsString(record.headers()), record.status().code(),
                    record.headers().get(MessageHeaders.HEADER_TENANT_ID));
        } catch (SQLException | JsonProcessingException failure) {
            throw new IllegalStateException("Cannot append message", failure);
        }
    }

    private <T> T independent(Function<MessageMapper, T> work) {
        try (SqlSession shortSession = dispatch.openSession(false)) {
            T result = work.apply(shortSession.getMapper(MessageMapper.class));
            shortSession.commit();
            return result;
        }
    }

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
        return independent(mapper -> {
            List<MQOutboxRecord> claimed = new ArrayList<>();
            for (String id : mapper.due(now, limit)) {
                if (mapper.claim(id, leaseOwner, now, now.plus(policy.leaseDuration())) == 1) {
                    claimed.add(readRecord(mapper.load(id)));
                }
            }
            return claimed;
        });
    }

    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        requireLease(messageId, leaseOwner, publishedAt);
        return independent(mapper -> mapper.publish(messageId, leaseOwner, publishedAt) == 1);
    }

    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                              MQDeliveryPolicy policy) {
        requireLease(messageId, leaseOwner, failedAt);
        Objects.requireNonNull(policy, "policy");
        return independent(mapper -> {
            Integer attempts = mapper.attempts(messageId, leaseOwner, failedAt);
            if (Objects.isNull(attempts)) {
                return false;
            }
            MQOutboxStatus status = policy.exhausted(attempts) ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
            Instant next = policy.nextAvailableAt(attempts, failedAt, ThreadLocalRandom.current().nextDouble());
            return mapper.retry(messageId, leaseOwner, failedAt, status.code(), next, lastError) == 1;
        });
    }

    @Override
    public boolean replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(availableAt, "availableAt");
        return independent(mapper -> mapper.replay(messageId, availableAt) == 1);
    }

    private static void requireLease(String messageId, String owner, Instant time) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(owner, "leaseOwner");
        Objects.requireNonNull(time, "lease time");
    }

    private static MQOutboxRecord readRecord(MessageMapper.Row row) {
        String json = row.getHeaders();
        Map<String, String> headers;
        try {
            headers = StrKit.isBlank(json) ? ImmutableMap.of() : JsonKit.DEFAULT_OBJECT_MAPPER.readValue(json, HEADER_TYPE);
        } catch (JsonProcessingException invalidHeaders) {
            throw new IllegalArgumentException("Cannot deserialize outbox headers", invalidHeaders);
        }
        return new MQOutboxRecord(row.getId(), row.getDestination(), row.getBody(), headers, MQOutboxStatus.LEASED,
                row.getAvailableAt(), row.getOwner(), row.getLeaseUntil(), row.getAttempts(), row.getLastError(),
                row.getPublishedAt());
    }
}
