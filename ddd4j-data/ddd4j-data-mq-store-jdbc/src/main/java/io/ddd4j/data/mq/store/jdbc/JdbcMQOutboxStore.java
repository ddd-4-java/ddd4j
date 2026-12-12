package io.ddd4j.data.mq.store.jdbc;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import io.ddd4j.kit.lang.JsonKit;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.delivery.MQDeliveryPolicy;
import io.ddd4j.mq.delivery.MQOutboxRecord;
import io.ddd4j.mq.delivery.MQOutboxStatus;
import io.ddd4j.mq.delivery.MQOutboxStore;
import io.ddd4j.mq.message.MessageHeaders;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** JDBC Outbox。追加借用业务连接，领取、确认、重试和重放各使用一个独立短事务。 */
public final class JdbcMQOutboxStore implements MQOutboxStore {
    private static final String COLUMNS = "msg_id, destination, message_body, message_headers, status, "
            + "next_retry_time, lease_owner, lease_expire_time, attempt_count, error_msg, published_time";
    private static final String ELIGIBLE = """
            deleted = 0 and next_retry_time <= ?
            and (status = %d or (status = %d and lease_expire_time < ?))
            """.formatted(MQOutboxStatus.PENDING.code(), MQOutboxStatus.LEASED.code());
    private static final String ACTIVE_LEASE = """
            deleted = 0 and msg_id = ? and lease_owner = ?
            and status = %d and lease_expire_time >= ?
            """.formatted(MQOutboxStatus.LEASED.code());
    private static final TypeReference<Map<String, String>> HEADER_TYPE = new TypeReference<>() { };

    private final DataSource dispatchDataSource;
    private final Supplier<Connection> currentConnection;

    /**
     * @param dispatchDataSource 每次派发操作独立借还连接的数据源，应指向与业务写入相同的数据库
     * @param currentConnection  返回本次业务操作已开启的 JDBC 事务连接，由调用方提交、回滚和关闭
     */
    public JdbcMQOutboxStore(DataSource dispatchDataSource, Supplier<Connection> currentConnection) {
        this.dispatchDataSource = Objects.requireNonNull(dispatchDataSource, "dispatchDataSource must not be null");
        this.currentConnection = Objects.requireNonNull(currentConnection, "currentConnection must not be null");
    }

    @Override
    public void append(MQOutboxRecord record) {
        Objects.requireNonNull(record, "record must not be null");
        JdbcStoreTransactions.participate("append", currentConnection, connection -> {
            try (PreparedStatement insert = connection.prepareStatement(
                    "insert into ddd4j_mq_outbox (" + COLUMNS + ", tenant_id) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                insert.setString(1, record.messageId());
                insert.setString(2, record.destination());
                insert.setString(3, record.payload());
                try {
                    insert.setString(4, JsonKit.DEFAULT_OBJECT_MAPPER.writeValueAsString(record.headers()));
                } catch (JsonProcessingException invalidHeaders) {
                    throw new IllegalArgumentException("Cannot serialize outbox headers", invalidHeaders);
                }
                insert.setShort(5, record.status().code());
                insert.setTimestamp(6, Timestamp.from(record.availableAt()));
                insert.setString(7, record.leaseOwner());
                insert.setTimestamp(8, timestamp(record.leaseUntil()));
                insert.setInt(9, record.attempts());
                insert.setString(10, record.lastError());
                insert.setTimestamp(11, timestamp(record.publishedAt()));
                insert.setString(12, record.headers().get(MessageHeaders.HEADER_TENANT_ID));
                return insert.executeUpdate();
            }
        });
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
        return JdbcStoreTransactions.independent("claim", dispatchDataSource, connection -> {
            Timestamp at = Timestamp.from(now);
            List<String> candidates = dueMessages(connection, at, limit);
            List<MQOutboxRecord> claimed = new ArrayList<>(candidates.size());
            try (PreparedStatement acquire = connection.prepareStatement("""
                    update ddd4j_mq_outbox
                    set status = %d, lease_owner = ?, lease_expire_time = ?,
                        attempt_count = attempt_count + 1, updated_time = CURRENT_TIMESTAMP(3)
                    where msg_id = ? and
                    """.formatted(MQOutboxStatus.LEASED.code()) + ELIGIBLE);
                 PreparedStatement load = connection.prepareStatement(
                         "select " + COLUMNS + " from ddd4j_mq_outbox where msg_id = ?")) {
                acquire.setString(1, leaseOwner);
                acquire.setTimestamp(2, Timestamp.from(now.plus(policy.leaseDuration())));
                acquire.setTimestamp(4, at);
                acquire.setTimestamp(5, at);
                for (String messageId : candidates) {
                    acquire.setString(3, messageId);
                    if (acquire.executeUpdate() == 1) {
                        load.setString(1, messageId);
                        try (ResultSet row = load.executeQuery()) {
                            if (!row.next()) {
                                throw new SQLException("Claimed outbox record disappeared");
                            }
                            claimed.add(readRecord(row));
                        }
                    }
                }
            }
            return claimed;
        });
    }

    private static List<String> dueMessages(Connection connection, Timestamp now, int limit) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("select msg_id from ddd4j_mq_outbox where "
                + ELIGIBLE + " order by next_retry_time, msg_id")) {
            query.setTimestamp(1, now);
            query.setTimestamp(2, now);
            query.setMaxRows(limit);
            List<String> result = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    result.add(rows.getString(1));
                }
            }
            return result;
        }
    }

    @Override
    public boolean markPublished(String messageId, String leaseOwner, Instant publishedAt) {
        Objects.requireNonNull(publishedAt, "publishedAt must not be null");
        return JdbcStoreTransactions.independent("markPublished", dispatchDataSource, connection -> {
            try (PreparedStatement update = connection.prepareStatement("""
                    update ddd4j_mq_outbox
                    set status = %d, published_time = ?, updated_time = CURRENT_TIMESTAMP(3)
                    where
                    """.formatted(MQOutboxStatus.PUBLISHED.code()) + ACTIVE_LEASE)) {
                update.setTimestamp(1, Timestamp.from(publishedAt));
                bindLease(update, 2, messageId, leaseOwner, publishedAt);
                return update.executeUpdate() == 1;
            }
        });
    }

    @Override
    public boolean reschedule(String messageId, String leaseOwner, Instant failedAt, String lastError,
                              MQDeliveryPolicy policy) {
        Objects.requireNonNull(policy, "policy must not be null");
        return JdbcStoreTransactions.independent("reschedule", dispatchDataSource, connection -> {
            int attempts;
            try (PreparedStatement query = connection.prepareStatement("select attempt_count from ddd4j_mq_outbox where "
                    + ACTIVE_LEASE + " for update")) {
                bindLease(query, 1, messageId, leaseOwner, failedAt);
                try (ResultSet row = query.executeQuery()) {
                    if (!row.next()) {
                        return false;
                    }
                    attempts = row.getInt(1);
                }
            }
            MQOutboxStatus status = policy.exhausted(attempts) ? MQOutboxStatus.DEAD : MQOutboxStatus.PENDING;
            Instant next = policy.nextAvailableAt(attempts, failedAt, ThreadLocalRandom.current().nextDouble());
            try (PreparedStatement update = connection.prepareStatement("update ddd4j_mq_outbox set status = ?, "
                    + "next_retry_time = ?, lease_owner = null, lease_expire_time = null, error_msg = ?, updated_time = CURRENT_TIMESTAMP(3) where " + ACTIVE_LEASE)) {
                update.setShort(1, status.code());
                update.setTimestamp(2, Timestamp.from(next));
                update.setString(3, lastError);
                bindLease(update, 4, messageId, leaseOwner, failedAt);
                return update.executeUpdate() == 1;
            }
        });
    }

    @Override
    public boolean replay(String messageId, Instant availableAt) {
        Objects.requireNonNull(messageId, "messageId must not be null");
        Objects.requireNonNull(availableAt, "availableAt must not be null");
        return JdbcStoreTransactions.independent("replay", dispatchDataSource, connection -> {
            try (PreparedStatement update = connection.prepareStatement("""
                    update ddd4j_mq_outbox
                    set status = %d, next_retry_time = ?, lease_owner = null, lease_expire_time = null,
                        attempt_count = 0, error_msg = null, published_time = null, updated_time = CURRENT_TIMESTAMP(3)
                    where msg_id = ? and deleted = 0 and status = %d
                    """.formatted(MQOutboxStatus.PENDING.code(), MQOutboxStatus.DEAD.code()))) {
                update.setTimestamp(1, Timestamp.from(availableAt));
                update.setString(2, messageId);
                return update.executeUpdate() == 1;
            }
        });
    }

    private static void bindLease(PreparedStatement statement, int index, String messageId, String leaseOwner,
                                  Instant at) throws SQLException {
        statement.setString(index, Objects.requireNonNull(messageId, "messageId must not be null"));
        statement.setString(index + 1, Objects.requireNonNull(leaseOwner, "leaseOwner must not be null"));
        statement.setTimestamp(index + 2, Timestamp.from(Objects.requireNonNull(at, "lease time must not be null")));
    }

    private static Timestamp timestamp(Instant value) {
        return Objects.isNull(value) ? null : Timestamp.from(value);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return Objects.isNull(value) ? null : value.toInstant();
    }

    private static MQOutboxRecord readRecord(ResultSet row) throws SQLException {
        String json = row.getString("message_headers");
        Map<String, String> headers;
        try {
            headers = StrKit.isBlank(json) ? Map.of() : JsonKit.DEFAULT_OBJECT_MAPPER.readValue(json, HEADER_TYPE);
        } catch (JsonProcessingException invalidHeaders) {
            throw new IllegalArgumentException("Cannot deserialize outbox headers", invalidHeaders);
        }
        return new MQOutboxRecord(row.getString("msg_id"), row.getString("destination"), row.getString("message_body"),
                headers, MQOutboxStatus.fromCode(row.getShort("status")), instant(row, "next_retry_time"),
                row.getString("lease_owner"), instant(row, "lease_expire_time"), row.getInt("attempt_count"),
                row.getString("error_msg"), instant(row, "published_time"));
    }
}
