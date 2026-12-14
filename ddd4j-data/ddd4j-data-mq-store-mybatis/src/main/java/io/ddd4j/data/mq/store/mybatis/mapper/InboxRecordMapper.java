package io.ddd4j.data.mq.store.mybatis.mapper;

import io.ddd4j.data.mq.store.mybatis.entity.InboxRecordEntity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.enhance.mapper.EnhanceMapper;

import java.time.Instant;

/**
 * 在消费事务的同一连接登记消费记录。重复键交由调用方回滚到保存点。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface InboxRecordMapper extends EnhanceMapper<InboxRecordEntity> {

    /**
     * 登记消费方和消息标识的唯一组合。
     *
     * @param consumer  消费方标识
     * @param id        全局消息标识
     * @param processed 消费登记时间
     * @param tenant    供检索的租户标识
     * @return 插入行数
     */
    int receive(@Param("consumer") String consumer, @Param("id") String id,
                @Param("processed") Instant processed, @Param("tenant") String tenant);
}
