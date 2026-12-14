package io.ddd4j.data.projection.mybatis;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import io.ddd4j.data.mybatis.repository.MybatisStore;
import io.ddd4j.data.projection.mybatis.mapper.PositionMapper;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 读写投影的下一读取位置。宿主可让检查点写入和视图更新使用同一会话。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class MybatisProjectionPositionRepository extends MybatisStore<PositionMapper> implements ProjectionPositionRepository {

    /**
     * 配置投影检查点读写所用的会话。
     *
     * @param factory 每次操作使用独立事务的工厂
     */
    public MybatisProjectionPositionRepository(SqlSessionFactory factory) {
        super(factory, null, PositionMapper.class);
    }

    /**
     * 配置投影检查点读写所用的会话。
     *
     * @param session 与视图写入共用的宿主事务会话
     */
    public MybatisProjectionPositionRepository(SqlSession session) {
        super(null, session, PositionMapper.class);
    }

    /**
     * 读取指定投影流的检查点。
     *
     * @param streamId 投影流标识
     * @return 已保存的投影位置，不存在时为空
     */
    @Override
    public Optional<ProjectionPosition> findByStreamId(String streamId) {
        return execute(mapper -> Optional.ofNullable(mapper.find(streamId)));
    }

    /**
     * 读取 Mapper 保存的全部投影位置。
     *
     * @return 所有投影流的检查点快照
     */
    @Override
    public List<ProjectionPosition> findAll() {
        return execute(mapper -> new ArrayList<>(mapper.all()));
    }

    /**
     * 持久化投影流下次读取的位置。
     *
     * @param position 待持久化的检查点
     * @return 存储后的投影位置
     */
    @Override
    public ProjectionPosition save(ProjectionPosition position) {
        DefaultProjectionPosition value = new DefaultProjectionPosition(position.getStreamId(), position.getNextEventNumber());
        return execute(mapper -> {
            if (mapper.update(value) == 0 && Objects.isNull(mapper.find(value.getStreamId()))) {
                mapper.insert(value);
            }
            return value;
        });
    }

    /**
     * 删除指定投影流的检查点。
     *
     * @param streamId 投影流标识
     */
    @Override
    public void deleteByStreamId(String streamId) {
        execute(mapper -> mapper.delete(streamId));
    }

    /**
     * 将投影重读位置重置为流起点。
     *
     * @param streamId 投影流标识
     */
    @Override
    public void resetToZero(String streamId) {
        save(DefaultProjectionPosition.zero(streamId));
    }
}
