package io.ddd4j.data.projection.mybatisplus;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.MybatisUtils;
import io.ddd4j.data.projection.mybatis.MybatisProjectionPositionRepository;
import org.apache.ibatis.session.SqlSessionFactory;

/** 从 MyBatis-Plus 业务 Mapper 取得宿主会话，复用同一份投影检查点规则。 */
public final class MybatisPlusProjectionPositionRepository extends MybatisProjectionPositionRepository {

    /** @param mapper 已绑定业务事务的 MyBatis-Plus Mapper 代理 */
    public MybatisPlusProjectionPositionRepository(BaseMapper<?> mapper) {
        super(MybatisUtils.getMapperProxy(mapper).getSqlSession());
    }

    /** @param factory 独立事务使用的 MyBatis-Plus 会话工厂 */
    public MybatisPlusProjectionPositionRepository(SqlSessionFactory factory) {
        super(factory);
    }
}
