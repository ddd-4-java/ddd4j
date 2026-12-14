package io.ddd4j.data.jpa.entity;

import java.lang.reflect.Field;
import jakarta.persistence.Column;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TenantAwareEntityBaseTest {

    @Test
    void mapsTheFiveBusinessColumns() throws NoSuchFieldException {
        assertColumn("createdBy", "created_by", long.class, false, false);
        assertColumn("createdTime", "created_time", LocalDateTime.class, false, false);
        assertColumn("updatedBy", "updated_by", long.class, false, true);
        assertColumn("updatedTime", "updated_time", LocalDateTime.class, true, true);
        assertColumn("deleted", "deleted", byte.class, false, true);
    }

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

    private static final class TestEntity extends TenantAwareEntity {
    }
}
