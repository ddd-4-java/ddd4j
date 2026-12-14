package io.ddd4j.data.event.store.mybatis.mapper;

import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 按流标识读写投影的下一事件位置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PositionMapper {

    /**
     * 检查点的公共查询字段。
     */
    String SELECT = "SELECT stream_id AS streamId, next_event_number AS nextEventNumber FROM ddd4j_projection_position";

    /**
     * 按流读取检查点。
     *
     * @param id 流标识
     * @return 不存在时返回 null
     */
    @Select(SELECT + " WHERE stream_id = #{id}")
    DefaultProjectionPosition find(String id);

    /**
     * 列出所有流的进度。
     *
     * @return 检查点列表
     */
    @Select(SELECT)
    List<DefaultProjectionPosition> all();

    /**
     * 更新已有检查点。
     *
     * @param position 流标识与下次读取位置
     * @return 更新行数
     */
    @Update("UPDATE ddd4j_projection_position SET next_event_number=#{nextEventNumber} WHERE stream_id=#{streamId}")
    int update(DefaultProjectionPosition position);

    /**
     * 登记新流的检查点。
     *
     * @param position 流标识与下次读取位置
     * @return 插入行数
     */
    @Insert("INSERT INTO ddd4j_projection_position (stream_id, next_event_number) VALUES (#{streamId}, #{nextEventNumber})")
    int insert(DefaultProjectionPosition position);

    /**
     * 移除指定流的检查点。
     *
     * @param id 流标识
     * @return 删除行数
     */
    @Delete("DELETE FROM ddd4j_projection_position WHERE stream_id=#{id}")
    int delete(String id);
}
