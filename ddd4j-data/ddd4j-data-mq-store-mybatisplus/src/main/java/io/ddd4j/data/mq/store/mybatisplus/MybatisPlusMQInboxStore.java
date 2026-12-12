package io.ddd4j.data.mq.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.MybatisUtils;
import io.ddd4j.data.mq.store.mybatis.MybatisMQInboxStore;

/** 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份消费去重规则。 */
public final class MybatisPlusMQInboxStore extends MybatisMQInboxStore {

    /** @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理 */
    public MybatisPlusMQInboxStore(BaseMapper<?> mapper) {
        super(MybatisUtils.getMapperProxy(mapper).getSqlSession());
    }
}
