package io.ddd4j.data.mq.store.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.MybatisUtils;
import io.ddd4j.data.mq.store.mybatis.MybatisMQOutboxStore;

/** 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份消息追加与独立派发规则。 */
public final class MybatisPlusMQOutboxStore extends MybatisMQOutboxStore {

    /** @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理 */
    public MybatisPlusMQOutboxStore(BaseMapper<?> mapper) {
        super(MybatisUtils.getMapperProxy(mapper).getSqlSession());
    }
}
