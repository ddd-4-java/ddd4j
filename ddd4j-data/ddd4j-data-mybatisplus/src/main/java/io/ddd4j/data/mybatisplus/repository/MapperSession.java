package io.ddd4j.data.mybatisplus.repository;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.MybatisUtils;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.defaults.DefaultSqlSession;

import java.sql.SQLException;

/**
 * 从业务 Mapper 找回实际会话，保持宿主事务、一级缓存和批处理模式一致。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MapperSession {

    /**
     * 直接从 Mapper 代理解析宿主会话。
     */
    private MapperSession() {
    }

    /**
     * 取得当前 Mapper 所绑定的会话。
     *
     * @param mapper 宿主创建的 Mapper
     * @return Mapper 所用会话或会话代理，调用方不得自行关闭
     */
    public static SqlSession current(BaseMapper<?> mapper) {
        return MybatisUtils.getMapperProxy(mapper).getSqlSession();
    }

    /**
     * 检查 Mapper 会话是否由调用方手动提交。
     *
     * @param mapper 宿主创建的 Mapper
     * @return 是否在手动提交的原生会话中，需避免另开批处理会话
     */
    public static boolean usesManualTransaction(BaseMapper<?> mapper) {
        SqlSession session = current(mapper);
        if (!(session instanceof DefaultSqlSession)) {
            return false;
        }
        try {
            return !session.getConnection().getAutoCommit();
        } catch (SQLException e) {
            throw new PersistenceException("Cannot determine transaction mode for batch writes", e);
        }
    }
}
