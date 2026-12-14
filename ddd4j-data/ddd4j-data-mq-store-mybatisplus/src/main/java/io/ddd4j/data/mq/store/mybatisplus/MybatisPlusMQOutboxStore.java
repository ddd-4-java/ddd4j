package io.ddd4j.data.mq.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.mq.store.mybatis.MybatisMQOutboxStore;
import io.ddd4j.data.mq.store.mybatis.mapper.OutboxRecordMapper;
import io.ddd4j.data.mq.store.mybatisplus.repository.impl.MybatisPlusOutboxRecordRepositoryImpl;
import io.ddd4j.data.mybatisplus.repository.MapperSession;

/**
 * 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份消息追加与独立派发规则。
 *
 * <p>复用 {@link OutboxRecordMapper}。追加借用业务 Mapper 的原连接，派发只共享数据源。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusMQOutboxStore extends MybatisMQOutboxStore {

    /**
     * 绑定用于登记发件箱消息的持久化组件。
     *
     * @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理
     */
    public MybatisPlusMQOutboxStore(BaseMapper<?> mapper) {
        super(MapperSession.current(mapper), MybatisPlusOutboxRecordRepositoryImpl::new);
    }
}
