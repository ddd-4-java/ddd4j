package @@package@@.infrastructure.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import lombok.Getter;
import lombok.Setter;

/**
 * 配置表行，租户、四个审计属性及逻辑删除标记由基础实体提供。
 *
 * @author PartMe.AI
 */
@Getter
@Setter
@TableName("work_config")
public class ConfigRow extends TenantAwareEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String configCode;
    private String configValue;
    private Long parentId;
}
