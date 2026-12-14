package io.ddd4j.data.mybatisplus.plugins.handler;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import io.ddd4j.data.mybatisplus.entity.AuditEntityBase;
import org.apache.ibatis.reflection.MetaObject;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 通过 MyBatis-Plus 的原生填充入口维护选择审计基类的实体。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class AuditMetaObjectHandler implements MetaObjectHandler {

    /**
     * 创建可由宿主注册或从现有填充处理器调用的审计处理器。
     */
    public AuditMetaObjectHandler() {
    }

    /**
     * 插入时补齐创建时间，保留调用方填写的审计值。
     *
     * @param metaObject MyBatis-Plus 解析出的持久化对象元数据
     */
    @Override
    public void insertFill(MetaObject metaObject) {
        if (metaObject.getOriginalObject() instanceof AuditEntityBase
                && Objects.isNull(((AuditEntityBase) metaObject.getOriginalObject()).getCreatedTime())) {
            AuditEntityBase entity = (AuditEntityBase) metaObject.getOriginalObject();
            entity.setCreatedTime(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        }
    }

    /**
     * 更新时刷新时间，覆盖从旧记录读出的更新时间。
     *
     * @param metaObject MyBatis-Plus 解析出的持久化对象元数据
     */
    @Override
    public void updateFill(MetaObject metaObject) {
        if (metaObject.getOriginalObject() instanceof AuditEntityBase) {
            AuditEntityBase entity = (AuditEntityBase) metaObject.getOriginalObject();
            entity.setUpdatedTime(LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS));
        }
    }
}
