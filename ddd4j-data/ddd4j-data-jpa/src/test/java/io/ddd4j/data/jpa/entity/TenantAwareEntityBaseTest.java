package io.ddd4j.data.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 校验 JPA 实体的五个审计列映射及创建和更新时的填充规则。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class TenantAwareEntityBaseTest {

    /**
     * 核对审计字段的列名、类型及写入限制。
     *
     * @param fieldName  Java 审计字段名
     * @param columnName 预期映射的数据库列名
     * @param type       审计字段预期的 Java 类型
     * @param nullable   是否允许列值为空
     * @param updatable  是否允许更新该列
     * @throws NoSuchFieldException 实体基类缺少指定审计字段时
     */
    private static void assertColumn(String fieldName, String columnName, Class<?> type, boolean nullable,
                                     boolean updatable) throws NoSuchFieldException {
        Field field = AuditEntityBase.class.getDeclaredField(fieldName);
        Column column = field.getAnnotation(Column.class);
        assertNotNull(column);
        assertEquals(type, field.getType());
        assertEquals(columnName, column.name());
        assertEquals(nullable, column.nullable());
        assertEquals(updatable, column.updatable());
    }

    /**
     * 核对五个通用审计字段及其列映射。
     *
     * @throws NoSuchFieldException 实体基类缺少指定审计字段时
     */
    @Test
    void mapsTheFiveBusinessColumns() throws NoSuchFieldException {
        assertColumn("createdBy", "created_by", long.class, false, false);
        assertColumn("createdTime", "created_time", LocalDateTime.class, false, false);
        assertColumn("updatedBy", "updated_by", long.class, false, true);
        assertColumn("updatedTime", "updated_time", LocalDateTime.class, true, true);
        assertColumn("deleted", "deleted", byte.class, false, true);
    }

    /**
     * 新增记录默认可见且尚无最后更新时间。
     *
     * @throws NoSuchMethodException 找不到具有约定参数的主入口时
     */
    @Test
    void createsAnActiveRecordWithoutALastUpdateTime() throws NoSuchMethodException {
        TestEntity entity = new TestEntity();
        assertTrue(AuditEntityBase.class.getDeclaredMethod("onCreate").isAnnotationPresent(PrePersist.class));
        entity.onCreate();

        assertNotNull(entity.getCreatedTime());
        assertEquals(0, entity.getCreatedTime().getNano() % 1_000_000);
        assertNull(entity.getUpdatedTime());
        assertEquals(0L, entity.getCreatedBy());
        assertEquals(0L, entity.getUpdatedBy());
        assertEquals((byte) 0, entity.getDeleted());
    }

    /**
     * 保留指定的审计值并在更新时刷新更新时间。
     *
     * @throws NoSuchMethodException 找不到具有约定参数的主入口时
     */
    @Test
    void preservesAssignedAuditValuesAndRefreshesTheUpdateTime() throws NoSuchMethodException {
        TestEntity entity = new TestEntity();
        LocalDateTime historicalTime = LocalDateTime.of(2020, 1, 2, 3, 4, 5);
        entity.createdBy = 41L;
        entity.createdTime = historicalTime;
        entity.updatedBy = 42L;
        entity.updatedTime = historicalTime;
        entity.deleted = 1;
        entity.onCreate();

        assertEquals(historicalTime, entity.getUpdatedTime());
        assertTrue(AuditEntityBase.class.getDeclaredMethod("onUpdate").isAnnotationPresent(PreUpdate.class));
        entity.onUpdate();
        assertEquals(41L, entity.getCreatedBy());
        assertEquals(historicalTime, entity.getCreatedTime());
        assertEquals(42L, entity.getUpdatedBy());
        assertTrue(entity.getUpdatedTime().isAfter(historicalTime));
        assertEquals(0, entity.getUpdatedTime().getNano() % 1_000_000);
        assertEquals((byte) 1, entity.getDeleted());
    }

    /**
     * 触发租户实体基类持久化回调的最小实体。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static final class TestEntity extends TenantAwareEntity {
    }
}
