package io.ddd4j.data.mq.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.MybatisMQInboxStore;
import io.ddd4j.data.mq.store.mybatis.mapper.InboxRecordMapper;
import io.ddd4j.data.mq.store.mybatisplus.repository.impl.MybatisPlusInboxRecordRepositoryImpl;
import io.ddd4j.data.mybatisplus.repository.MapperSession;

/**
 * 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份消费去重规则。
 *
 * <p>复用 {@link InboxRecordMapper}。去重插入与保存点使用业务 Mapper 的原连接。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusMQInboxStore extends MybatisMQInboxStore {

    /**
     * 绑定与消费业务共用事务的收件箱存储。
     *
     * @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理
     */
    public MybatisPlusMQInboxStore(BaseMapper<?> mapper) {
        super(MapperSession.current(mapper), MybatisPlusInboxRecordRepositoryImpl::new);
    }
}
