package io.ddd4j.data.event.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.MybatisUtils;
import io.ddd4j.data.event.store.mybatis.MybatisEventStore;
import org.apache.ibatis.session.SqlSessionFactory;

/** 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份事件追加与读取规则。 */
public final class MybatisPlusEventStore extends MybatisEventStore {

    /** @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理 */
    public MybatisPlusEventStore(BaseMapper<?> mapper) {
        super(MybatisUtils.getMapperProxy(mapper).getSqlSession());
    }

    /** @param factory 独立事务使用的 MyBatis-Plus 会话工厂 */
    public MybatisPlusEventStore(SqlSessionFactory factory) {
        super(factory);
    }
}
