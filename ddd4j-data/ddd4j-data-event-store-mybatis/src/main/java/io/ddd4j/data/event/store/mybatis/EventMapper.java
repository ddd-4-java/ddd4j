package io.ddd4j.data.event.store.mybatis;

import io.ddd4j.core.constant.EventStoreConstants;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/** 同一条流按版本有序，跨流读取按全局位置有序。 */
interface EventMapper {
    String CREATE_TABLE_SQL =
            "CREATE TABLE IF NOT EXISTS " + EventStoreConstants.TABLE_NAME + " ("
                    + EventStoreConstants.COLUMN_AGGREGATE_ID + " VARCHAR(255) NOT NULL, "
                    + EventStoreConstants.COLUMN_AGGREGATE_TYPE + " VARCHAR(255) NOT NULL, "
                    + EventStoreConstants.COLUMN_VERSION + " BIGINT NOT NULL, "
                    + EventStoreConstants.COLUMN_POSITION + " BIGINT NOT NULL, "
                    + EventStoreConstants.COLUMN_EVENT_TYPE + " VARCHAR(512) NOT NULL, "
                    + EventStoreConstants.COLUMN_EVENT_ID + " VARCHAR(64), "
                    + EventStoreConstants.COLUMN_CORRELATION_ID + " VARCHAR(64), "
                    + EventStoreConstants.COLUMN_CAUSATION_ID + " VARCHAR(64), "
                    + EventStoreConstants.COLUMN_PAYLOAD + " TEXT NOT NULL, "
                    + EventStoreConstants.COLUMN_TIMESTAMP + " TIMESTAMP NOT NULL, "
                    + "PRIMARY KEY (" + EventStoreConstants.COLUMN_AGGREGATE_TYPE + ", "
                    + EventStoreConstants.COLUMN_AGGREGATE_ID + ", "
                    + EventStoreConstants.COLUMN_VERSION + "), "
                    + "CONSTRAINT uk_position UNIQUE (" + EventStoreConstants.COLUMN_POSITION + ")"
                    + ")";

    String COLUMNS = "aggregate_type AS aggregateType, aggregate_id AS aggregateId, version, position, "
            + "event_type AS eventType, event_id AS eventId, correlation_id AS correlationId, "
            + "causation_id AS causationId, payload, timestamp";

    @Update(CREATE_TABLE_SQL)
    void createTable();

    @Select("SELECT COUNT(*) FROM DDD4J_EVENT_STORE WHERE aggregate_type=#{type} AND aggregate_id=#{id}")
    long version(@Param("type") String type, @Param("id") String id);

    @Select("SELECT COALESCE(MAX(position), 0) FROM DDD4J_EVENT_STORE")
    long position();

    @Insert("INSERT INTO DDD4J_EVENT_STORE (aggregate_type, aggregate_id, version, position, event_type, "
            + "event_id, correlation_id, causation_id, payload, timestamp) VALUES "
            + "(#{aggregateType}, #{aggregateId}, #{version}, #{position}, #{eventType}, #{eventId}, "
            + "#{correlationId}, #{causationId}, #{payload}, #{timestamp})")
    int insert(Row row);

    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE aggregate_type=#{type} AND aggregate_id=#{id} "
            + "AND version BETWEEN #{start} AND #{end} ORDER BY version")
    List<Row> read(@Param("type") String type, @Param("id") String id,
                   @Param("start") long start, @Param("end") long end);

    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE position >= #{start} ORDER BY position LIMIT #{limit}")
    List<Row> readAll(@Param("start") long start, @Param("limit") int limit);

    @Getter
    @Setter
    final class Row {
        private String aggregateType;
        private String aggregateId;
        private long version;
        private long position;
        private String eventType;
        private String eventId;
        private String correlationId;
        private String causationId;
        private String payload;
        private LocalDateTime timestamp;
    }
}
