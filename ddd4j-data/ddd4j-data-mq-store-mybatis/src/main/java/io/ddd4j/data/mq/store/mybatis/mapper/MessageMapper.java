package io.ddd4j.data.mq.store.mybatis.mapper;

import io.ddd4j.mq.delivery.MQOutboxRecord;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

/** 宿主会话只执行追加和去重，派发会话负责其余操作。 */
public interface MessageMapper {
    /**
     * 随业务写入待投递记录。
     * @param item 待派发记录
     * @param headers 序列化后的消息头
     * @param status 数据库状态码
     * @param tenant 供检索的租户标识
     * @return 插入行数
     */
    int append(@Param("item") MQOutboxRecord item, @Param("headers") String headers,
               @Param("status") short status, @Param("tenant") String tenant);

    /**
     * 登记消费方和消息标识的唯一组合。
     * @param consumer 消费方标识
     * @param id 全局消息标识
     * @param processed 消费登记时间
     * @param tenant 供检索的租户标识
     * @return 插入行数
     */
    int receive(@Param("consumer") String consumer, @Param("id") String id,
                @Param("processed") Instant processed, @Param("tenant") String tenant);

    /**
     * 查询到期或租约失效的消息。
     * @param now 判断租约和到期状态的当前时间
     * @param limit 最多返回条数
     * @return 按到期时间和消息标识排序的候选标识
     */
    List<String> due(@Param("now") Instant now, @Param("limit") int limit);

    /**
     * 按到期条件竞争领取消息。
     * @param id 全局消息标识
     * @param owner 租约持有者
     * @param now 判断租约和到期状态的当前时间
     * @param until 新租约截止时间
     * @return 成功时为一，竞争失败为零
     */
    int claim(@Param("id") String id, @Param("owner") String owner,
              @Param("now") Instant now, @Param("until") Instant until);

    /**
     * 回读领取后的记录。
     * @param id 全局消息标识
     * @return 当前消息行
     */
    Row load(String id);

    /**
     * 在有效租约内确认投递。
     * @param id 全局消息标识
     * @param owner 租约持有者
     * @param now 判断租约和到期状态的当前时间
     * @return 确认行数
     */
    int publish(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    /**
     * 在有效租约内读取投递次数。
     * @param id 全局消息标识
     * @param owner 租约持有者
     * @param now 判断租约和到期状态的当前时间
     * @return 已领取次数，失去租约时为空
     */
    Integer attempts(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    /**
     * 重排下一次投递或转为终止状态。
     * @param id 全局消息标识
     * @param owner 租约持有者
     * @param now 判断租约和到期状态的当前时间
     * @param status 数据库状态码
     * @param next 下次可投递时间
     * @param error 最近一次失败原因
     * @return 更新行数
     */
    int retry(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now,
              @Param("status") short status, @Param("next") Instant next, @Param("error") String error);

    /**
     * 重新安排已终止消息的派发。
     * @param id 全局消息标识
     * @param next 下次可投递时间
     * @return 更新行数
     */
    int replay(@Param("id") String id, @Param("next") Instant next);

    /** 仅用于当前 Mapper 的行映射。 */
    @Getter
    @Setter
    final class Row {
        private String id;
        private String destination;
        private String body;
        private String headers;
        private Instant availableAt;
        private String owner;
        private Instant leaseUntil;
        private int attempts;
        private String lastError;
        private Instant publishedAt;
    }
}
