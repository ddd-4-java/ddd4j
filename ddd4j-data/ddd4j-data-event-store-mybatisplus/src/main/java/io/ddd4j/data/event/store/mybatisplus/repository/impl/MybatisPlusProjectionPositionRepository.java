package io.ddd4j.data.event.store.mybatisplus.repository.impl;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.data.event.store.mybatis.repository.impl.MybatisProjectionPositionRepository;
import io.ddd4j.data.mybatisplus.repository.MapperSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份投影检查点规则。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusProjectionPositionRepository extends MybatisProjectionPositionRepository {

    /**
     * 配置投影检查点读写所用的 Mapper 来源。
     *
     * @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理
     */
    public MybatisPlusProjectionPositionRepository(BaseMapper<?> mapper) {
        super(MapperSession.current(mapper));
    }

    /**
     * 配置投影检查点读写所用的 Mapper 来源。
     *
     * @param factory 独立事务使用的 MyBatis-Plus 会话工厂
     */
    public MybatisPlusProjectionPositionRepository(SqlSessionFactory factory) {
        super(factory);
    }
}
