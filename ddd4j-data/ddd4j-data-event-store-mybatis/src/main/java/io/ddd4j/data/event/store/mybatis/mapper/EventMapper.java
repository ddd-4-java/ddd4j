package io.ddd4j.data.event.store.mybatis.mapper;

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
public interface EventMapper {
    /** 独立模式的建表语句。 */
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

    /** 事件字段及其属性别名。 */
    String COLUMNS = "aggregate_type AS aggregateType, aggregate_id AS aggregateId, version, position, "
            + "event_type AS eventType, event_id AS eventId, correlation_id AS correlationId, "
            + "causation_id AS causationId, payload, timestamp";

    /**
     * 在独立会话中初始化事件表。
     */
    @Update(CREATE_TABLE_SQL)
    void createTable();

    /**
     * 查询单个聚合流的版本。
     * @param type 聚合类型
     * @param id 聚合标识
     * @return 当前版本，空流返回零
     */
    @Select("SELECT COUNT(*) FROM DDD4J_EVENT_STORE WHERE aggregate_type=#{type} AND aggregate_id=#{id}")
    long version(@Param("type") String type, @Param("id") String id);

    /**
     * 读取全局最大事件位置。
     * @return 最大位置，表为空时返回零
     */
    @Select("SELECT COALESCE(MAX(position), 0) FROM DDD4J_EVENT_STORE")
    long position();

    /**
     * 追加一条不可变的事件记录。
     * @param row 已分配版本与位置的事件行
     * @return 插入行数
     */
    @Insert("INSERT INTO DDD4J_EVENT_STORE (aggregate_type, aggregate_id, version, position, event_type, "
            + "event_id, correlation_id, causation_id, payload, timestamp) VALUES "
            + "(#{aggregateType}, #{aggregateId}, #{version}, #{position}, #{eventType}, #{eventId}, "
            + "#{correlationId}, #{causationId}, #{payload}, #{timestamp})")
    int insert(Row row);

    /**
     * 按版本范围顺序读取一个聚合流。
     * @param type 聚合类型
     * @param id 聚合标识
     * @param start 起始版本（含）
     * @param end 终止版本（含）
     * @return 版本升序的事件行
     */
    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE aggregate_type=#{type} AND aggregate_id=#{id} "
            + "AND version BETWEEN #{start} AND #{end} ORDER BY version")
    List<Row> read(@Param("type") String type, @Param("id") String id,
                   @Param("start") long start, @Param("end") long end);

    /**
     * 从全局位置开始跨流读取。
     * @param start 起始全局位置（含）
     * @param limit 最多返回条数
     * @return 全局位置升序的事件行
     */
    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE position >= #{start} ORDER BY position LIMIT #{limit}")
    List<Row> readAll(@Param("start") long start, @Param("limit") int limit);

    /** 仅用于当前 Mapper 的行映射。 */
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
