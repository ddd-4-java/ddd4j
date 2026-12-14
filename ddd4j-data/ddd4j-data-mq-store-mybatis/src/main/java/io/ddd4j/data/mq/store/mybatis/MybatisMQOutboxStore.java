package io.ddd4j.data.mq.store.mybatis;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import io.ddd4j.data.mq.store.mybatis.mapper.MessageMapper;
import io.ddd4j.data.mybatis.repository.MybatisStore;
import io.ddd4j.kit.lang.JsonKit;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.message.MessageHeaders;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 业务会话追加，派发在同一数据源的独立 MyBatis 会话中完成。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisMQOutboxStore extends MybatisStore<MessageMapper> implements MQOutboxStore {
    /**
     * 读取消息头时使用的字符串键值映射类型。
     */
    private static final TypeReference<Map<String, String>> HEADER_TYPE = new TypeReference<Map<String, String>>() {
    };
    /**
     * 为派发阶段的独立事务提供会话的工厂。
     */
    private final SqlSessionFactory dispatch;

    /**
     * 绑定用于登记发件箱消息的持久化组件。
     *
     * @param session 业务事务的 MyBatis 会话或宿主提供的会话代理
     */
    public MybatisMQOutboxStore(SqlSession session) {
        super(null, session, MessageMapper.class);
        this.dispatch = independentFactory();
    }

    /**
     * 校验租约操作所需的消息标识、持有者和时间。
     *
     * @param messageId 全局消息标识
     * @param owner     当前租约持有者
     * @param time      校验租约使用的时间
     */
    private static void requireLease(String messageId, String owner, Instant time) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(owner, "leaseOwner");
        Objects.requireNonNull(time, "lease time");
    }

    /**
     * 从 Mapper 返回的行恢复待投递消息。
     *
     * @param row 待映射的数据行
     * @return 包含当前投递进度的发件箱记录
     */
    private static MQOutboxRecord readRecord(MessageMapper.Row row) {
        String json = row.getHeaders();
        Map<String, String> headers;
        try {
            headers = StrKit.isBlank(json) ? Map.of() : JsonKit.DEFAULT_OBJECT_MAPPER.readValue(json, HEADER_TYPE);
        } catch (JsonProcessingException invalidHeaders) {
            throw new IllegalArgumentException("Cannot deserialize outbox headers", invalidHeaders);
        }
        return new MQOutboxRecord(row.getId(), row.getDestination(), row.getBody(), headers, MQOutboxStatus.LEASED,
                row.getAvailableAt(), row.getOwner(), row.getLeaseUntil(), row.getAttempts(), row.getLastError(),
                row.getPublishedAt());
    }

    /**
     * 将待发消息随当前业务会话一起写入。
     *
     * @param record 待写入或投递的消息
     */
    @Override
    public void append(MQOutboxRecord record) {
        Objects.requireNonNull(record, "record");
        try {
            transactionMapper().append(record,
                    JsonKit.DEFAULT_OBJECT_MAPPER.writeValueAsString(record.headers()), record.status().code(),
                    record.headers().get(MessageHeaders.HEADER_TENANT_ID));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot append message", failure);
        }
    }

    /**
     * 在短事务中竞争待发送或已过期消息的租约。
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
        return executeIndependent(dispatch, mapper -> {
            List<MQOutboxRecord> claimed = new ArrayList<>();
            for (String id : mapper.due(now, limit)) {
                if (mapper.claim(id, leaseOwner, now, now.plus(policy.leaseDuration())) == 1) {
                    claimed.add(readRecord(mapper.load(id)));
                }
            }
            return claimed;
        });
    }

    /**
     * 仅对仍由当前执行者持有的有效租约登记发布确认。
     *
     * @param messageId   全局消息标识
     * @param leaseOwner  本次派发的租约持有者
     * @param publishedAt 代理确认接收消息的时间
     * @return 发布状态写入成功时为 {@code true}
     */
    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        requireLease(messageId, leaseOwner, publishedAt);
        return executeIndependent(dispatch, mapper -> mapper.publish(messageId, leaseOwner, publishedAt) == 1);
    }

    /**
     * 在租约有效期内按失败次数安排重试或转入死信。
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
        requireLease(messageId, leaseOwner, failedAt);
        Objects.requireNonNull(policy, "policy");
        return executeIndependent(dispatch, mapper -> {
            Integer attempts = mapper.attempts(messageId, leaseOwner, failedAt);
            if (Objects.isNull(attempts)) {
                return false;
            }
            MQOutboxStatus status = policy.exhausted(attempts) ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
            Instant next = policy.nextAvailableAt(attempts, failedAt, ThreadLocalRandom.current().nextDouble());
            return mapper.retry(messageId, leaseOwner, failedAt, status.code(), next, lastError) == 1;
        });
    }

    /**
     * 将死信恢复为待发状态并重置投递进度。
     *
     * @param messageId   全局消息标识
     * @param availableAt 消息下一次可领取的时间
     * @return 成功重置死信时为 {@code true}
     */
    @Override
    public boolean replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId");
        Objects.requireNonNull(availableAt, "availableAt");
        return executeIndependent(dispatch, mapper -> mapper.replay(messageId, availableAt) == 1);
    }
}
