package io.ddd4j.data.projection.mybatis;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import io.ddd4j.data.event.store.mybatis.StoreSessions;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 读写投影的下一读取位置。宿主可让检查点写入和视图更新使用同一会话。 */
public class MybatisProjectionPositionRepository implements ProjectionPositionRepository {
    private final StoreSessions<PositionMapper> sessions;

    /** @param factory 每次操作使用独立事务的工厂 */
    public MybatisProjectionPositionRepository(SqlSessionFactory factory) {
        sessions = new StoreSessions<>(factory, null, PositionMapper.class);
    }

    /** @param session 与视图写入共用的宿主事务会话 */
    public MybatisProjectionPositionRepository(SqlSession session) {
        sessions = new StoreSessions<>(null, session, PositionMapper.class);
    }

    @Override
    public Optional<ProjectionPosition> findByStreamId(String streamId) {
        return sessions.execute(mapper -> Optional.ofNullable(mapper.find(streamId)));
    }

    @Override
    public List<ProjectionPosition> findAll() {
        return sessions.execute(mapper -> new ArrayList<>(mapper.all()));
    }

    @Override
    public ProjectionPosition save(ProjectionPosition position) {
        DefaultProjectionPosition value = new DefaultProjectionPosition(position.getStreamId(), position.getNextEventNumber());
        return sessions.execute(mapper -> {
            if (mapper.update(value) == 0 && Objects.isNull(mapper.find(value.getStreamId()))) {
                mapper.insert(value);
            }
            return value;
        });
    }

    @Override
    public void deleteByStreamId(String streamId) {
        sessions.execute(mapper -> mapper.delete(streamId));
    }

    @Override
    public void resetToZero(String streamId) {
        save(DefaultProjectionPosition.zero(streamId));
    }
}

interface PositionMapper {
    String SELECT = "SELECT stream_id AS streamId, next_event_number AS nextEventNumber FROM ddd4j_projection_position";

    @Select(SELECT + " WHERE stream_id = #{id}")
    DefaultProjectionPosition find(String id);

    @Select(SELECT)
    List<DefaultProjectionPosition> all();

    @Update("UPDATE ddd4j_projection_position SET next_event_number=#{nextEventNumber} WHERE stream_id=#{streamId}")
    int update(DefaultProjectionPosition position);

    @Insert("INSERT INTO ddd4j_projection_position (stream_id, next_event_number) VALUES (#{streamId}, #{nextEventNumber})")
    int insert(DefaultProjectionPosition position);

    @Delete("DELETE FROM ddd4j_projection_position WHERE stream_id=#{id}")
    int delete(String id);
}
