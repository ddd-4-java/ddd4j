package io.ddd4j.data.event.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.event.store.mybatis.MybatisEventStore;
import io.ddd4j.data.event.store.mybatis.mapper.EventMapper;
import io.ddd4j.data.event.store.mybatisplus.repository.MybatisPlusStoredEventRepository;
import io.ddd4j.data.event.store.mybatisplus.repository.impl.MybatisPlusStoredEventRepositoryImpl;
import io.ddd4j.data.mybatis.transaction.MybatisTransactions;
import io.ddd4j.data.mybatisplus.repository.MapperSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份事件追加与读取规则。
 *
 * <p>{@link MybatisPlusStoredEventRepository} 只追加历史。带入业务 Mapper 时由调用方提交，工厂模式可独立重试。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusEventStore extends MybatisEventStore {

    /**
     * 绑定用于追加和读取事件的 Mapper 来源。
     *
     * @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理
     */
    public MybatisPlusEventStore(BaseMapper<?> mapper) {
        super(new MybatisTransactions<>(MapperSession.current(mapper), EventMapper.class),
                MybatisPlusStoredEventRepositoryImpl::new);
    }

    /**
     * 绑定用于追加和读取事件的 Mapper 来源。
     *
     * @param factory 独立事务使用的 MyBatis-Plus 会话工厂
     */
    public MybatisPlusEventStore(SqlSessionFactory factory) {
        super(new MybatisTransactions<>(factory, EventMapper.class),
                MybatisPlusStoredEventRepositoryImpl::new);
    }
}
