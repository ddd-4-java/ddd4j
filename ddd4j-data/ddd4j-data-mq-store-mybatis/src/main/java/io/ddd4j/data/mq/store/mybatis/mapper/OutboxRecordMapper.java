package io.ddd4j.data.mq.store.mybatis.mapper;

import io.ddd4j.data.mq.store.mybatis.entity.OutboxRecordEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.enhance.mapper.EnhanceMapper;

import java.time.Instant;
import java.util.List;

/**
 * 业务会话只追加消息，派发会话负责条件领取、确认、重试和重放。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface OutboxRecordMapper extends EnhanceMapper<OutboxRecordEntity> {
    /**
     * 使用业务会话追加发件箱记录。
     *
     * @param row 已序列化消息头的发件箱实体
     * @return 插入行数
     */
    int insertData(OutboxRecordEntity row);

    /**
     * 查询到期或租约失效的消息。
     *
     * @param now   判断租约和到期状态的当前时间
     * @param limit 最多返回条数
     * @return 按到期时间和消息标识排序的候选标识
     */
    List<String> due(@Param("now") Instant now, @Param("limit") int limit);

    /**
     * 按到期条件竞争领取消息。
     *
     * @param id    全局消息标识
     * @param owner 租约持有者
     * @param now   判断租约和到期状态的当前时间
     * @param until 新租约截止时间
     * @return 成功时为一，竞争失败为零
     */
    int claim(@Param("id") String id, @Param("owner") String owner,
              @Param("now") Instant now, @Param("until") Instant until);

    /**
     * 回读领取后的记录。
     *
     * @param id 全局消息标识
     * @return 当前消息行
     */
    OutboxRecordEntity load(String id);

    /**
     * 在有效租约内确认投递。
     *
     * @param id    全局消息标识
     * @param owner 租约持有者
     * @param now   判断租约和到期状态的当前时间
     * @return 确认行数
     */
    int publish(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    /**
     * 在有效租约内读取投递次数。
     *
     * @param id    全局消息标识
     * @param owner 租约持有者
     * @param now   判断租约和到期状态的当前时间
     * @return 已领取次数，失去租约时为空
     */
    Integer attempts(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    /**
     * 重排下一次投递或转为终止状态。
     *
     * @param id     全局消息标识
     * @param owner  租约持有者
     * @param now    判断租约和到期状态的当前时间
     * @param status 数据库状态码
     * @param next   下次可投递时间
     * @param error  最近一次失败原因
     * @return 更新行数
     */
    int retry(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now,
              @Param("status") short status, @Param("next") Instant next, @Param("error") String error);

    /**
     * 重新安排已终止消息的派发。
     *
     * @param id   全局消息标识
     * @param next 下次可投递时间
     * @return 更新行数
     */
    int replay(@Param("id") String id, @Param("next") Instant next);
}
