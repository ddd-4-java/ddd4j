package io.ddd4j.data.event.store.mybatis.mapper;

import cn.hutool.core.io.resource.ResourceUtil;
import io.ddd4j.data.mybatis.entity.TenantAwareEntity;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.UpdateProvider;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 同一条流按版本有序，跨流读取按全局位置有序。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface EventMapper {
    /**
     * 事件字段及其属性别名。
     */
    String COLUMNS = "aggregate_type AS aggregateType, aggregate_id AS aggregateId, version, position, "
            + "event_type AS eventType, event_id AS eventId, correlation_id AS correlationId, "
            + "causation_id AS causationId, payload, timestamp";

    /**
     * 独立模式选择新库建表资源。已存在的表须由宿主显式迁移。
     *
     * @param database JDBC 报告的数据库产品名称
     * @return 适用于当前数据库的建表语句
     */
    static String createTableSql(String database) {
        // MySQL 默认排序规则可能把大小写不同的租户视为同一租户。
        String script = "MySQL".equalsIgnoreCase(database) || "MariaDB".equalsIgnoreCase(database)
                ? "mysql/V2026_12_14_1__create_event_store.sql" : "standard/create_event_store.sql";
        return ResourceUtil.readUtf8Str("io/ddd4j/schema/event-store/" + script);
    }

    /**
     * 在独立会话中初始化事件表。
     *
     * @param database JDBC 报告的数据库产品名称
     */
    @UpdateProvider(type = EventMapper.class, method = "createTableSql")
    void createTable(String database);

    /**
     * 查询单个聚合流的版本。
     *
     * @param tenant 当前租户
     * @param type   聚合类型
     * @param id     聚合标识
     * @return 当前版本，空流返回零
     */
    @Select("SELECT COUNT(*) FROM DDD4J_EVENT_STORE WHERE tenant_id=#{tenant} AND aggregate_type=#{type} AND aggregate_id=#{id}")
    long version(@Param("tenant") String tenant, @Param("type") String type, @Param("id") String id);

    /**
     * 读取全局最大事件位置。
     *
     * @return 最大位置，表为空时返回零
     */
    @Select("SELECT COALESCE(MAX(position), 0) FROM DDD4J_EVENT_STORE")
    long position();

    /**
     * 追加一条不可变的事件记录。
     *
     * @param row 已分配版本与位置的事件行
     * @return 插入行数
     */
    @Insert("INSERT INTO DDD4J_EVENT_STORE (aggregate_type, aggregate_id, version, position, event_type, "
            + "event_id, correlation_id, causation_id, payload, timestamp, tenant_id, id, created_by, created_time, updated_by, deleted) VALUES "
            + "(#{aggregateType}, #{aggregateId}, #{version}, #{position}, #{eventType}, #{eventId}, "
            + "#{correlationId}, #{causationId}, #{payload}, #{timestamp}, "
            + "#{tenantId}, #{id}, #{createdBy}, #{createdTime}, #{updatedBy}, #{deleted})")
    int insert(Row row);

    /**
     * 按版本范围顺序读取一个聚合流。
     *
     * @param tenant 当前租户
     * @param type   聚合类型
     * @param id     聚合标识
     * @param start  起始版本（含）
     * @param end    终止版本（含）
     * @return 版本升序的事件行
     */
    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE tenant_id=#{tenant} AND aggregate_type=#{type} AND aggregate_id=#{id} "
            + "AND version BETWEEN #{start} AND #{end} ORDER BY version")
    List<Row> read(@Param("tenant") String tenant, @Param("type") String type, @Param("id") String id,
                   @Param("start") long start, @Param("end") long end);

    /**
     * 从全局位置开始跨流读取。
     *
     * @param tenant 当前租户
     * @param start  起始全局位置（含）
     * @param limit  最多返回条数
     * @return 全局位置升序的事件行
     */
    @Select("SELECT " + COLUMNS + " FROM DDD4J_EVENT_STORE WHERE tenant_id=#{tenant} AND position >= #{start} ORDER BY position LIMIT #{limit}")
    List<Row> readAll(@Param("tenant") String tenant, @Param("start") long start, @Param("limit") int limit);

    /**
     * 仅用于当前 Mapper 的行映射。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    final class Row extends TenantAwareEntity {
        /**
         * 事件行雪花标识。
         */
        private Long id;
        /**
         * 聚合类型。
         */
        private String aggregateType;
        /**
         * 聚合根的类型化标识。
         */
        private String aggregateId;
        /**
         * 租户内的流版本。
         */
        private long version;
        /**
         * 跨租户的全局位置。
         */
        private long position;
        /**
         * 反序列化使用的领域事件类型。
         */
        private String eventType;
        /**
         * 事件标识。
         */
        private String eventId;
        /**
         * 关联标识。
         */
        private String correlationId;
        /**
         * 上游事件标识。
         */
        private String causationId;
        /**
         * 序列化后的事件载荷。
         */
        private String payload;
        /**
         * 事件发生时间。
         */
        private LocalDateTime timestamp;
    }
}
