package io.ddd4j.data.projection.mybatis;

import io.ddd4j.data.projection.mybatis.mapper.PositionMapper;
import io.ddd4j.data.mybatis.repository.MybatisStore;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 读写投影的下一读取位置。宿主可让检查点写入和视图更新使用同一会话。 */
public class MybatisProjectionPositionRepository extends MybatisStore<PositionMapper> implements ProjectionPositionRepository {

    /** @param factory 每次操作使用独立事务的工厂 */
    public MybatisProjectionPositionRepository(SqlSessionFactory factory) {
        super(factory, null, PositionMapper.class);
    }

    /** @param session 与视图写入共用的宿主事务会话 */
    public MybatisProjectionPositionRepository(SqlSession session) {
        super(null, session, PositionMapper.class);
    }

    @Override
    public Optional<ProjectionPosition> findByStreamId(String streamId) {
        return execute(mapper -> Optional.ofNullable(mapper.find(streamId)));
    }

    @Override
    public List<ProjectionPosition> findAll() {
        return execute(mapper -> new ArrayList<>(mapper.all()));
    }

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

    @Override
    public void deleteByStreamId(String streamId) {
        execute(mapper -> mapper.delete(streamId));
    }

    @Override
    public void resetToZero(String streamId) {
        save(DefaultProjectionPosition.zero(streamId));
    }
}
