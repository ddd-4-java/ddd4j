package io.ddd4j.data.event.store.jpa;

import io.ddd4j.core.constant.EventStoreConstants;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntityId;
import io.ddd4j.data.event.store.jpa.repository.JpaStoredEventRepository;
import io.ddd4j.data.event.store.jpa.repository.impl.JpaStoredEventRepositoryImpl;
import io.ddd4j.data.jpa.entity.TenantAwareEntity;
import io.ddd4j.data.jpa.entity.TenantAwareId;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.*;

/** 同时校验物理标识、流版本唯一性和真实的仓储继承关系。 */
class StoredEventEntityMappingTest {

    @Test
    void eventRepositoriesUseJpaBusinessFoundations() {
        assertTrue(Modifier.isAbstract(JpaStoredEventRepository.class.getModifiers()));
        assertEquals(BaseRepositoryImpl.class, JpaStoredEventRepository.class.getSuperclass());
        assertEquals(JpaStoredEventRepository.class, JpaStoredEventRepositoryImpl.class.getSuperclass());
        assertTrue(JpaAggregateRepository.class.isAssignableFrom(JpaStoredEventRepositoryImpl.class));
    }

    @Test
    void mapsSharedEventStoreIdentityAndPositionConstraint() throws NoSuchFieldException {
        Entity entity = StoredEventEntity.class.getAnnotation(Entity.class);
        assertNotNull(entity);
        assertEquals("StoredEventEntity", entity.name().isEmpty()
                ? StoredEventEntity.class.getSimpleName() : entity.name());
        assertEquals(TenantAwareEntity.class, StoredEventEntity.class.getSuperclass());
        assertEquals(TenantAwareId.class, StoredEventEntityId.class.getSuperclass());
        assertEquals(StoredEventEntityId.class, StoredEventEntity.class.getAnnotation(IdClass.class).value());
        for (String fieldName : new String[]{"tenantId", "id"}) {
            assertTrue(TenantAwareEntity.class.getDeclaredField(fieldName).isAnnotationPresent(Id.class));
        }
        for (String fieldName : new String[]{"aggregateType", "aggregateId", "version"}) {
            Field field = StoredEventEntity.class.getDeclaredField(fieldName);
            assertFalse(field.isAnnotationPresent(Id.class), fieldName);
        }
        Table table = StoredEventEntity.class.getAnnotation(Table.class);
        assertNotNull(table);
        assertEquals(EventStoreConstants.TABLE_NAME, table.name());
        assertEquals(2, table.uniqueConstraints().length);
        assertArrayEquals(new String[]{"tenant_id", "aggregate_type", "aggregate_id", "version"},
                constraint(table, "uk_event_store_stream_version").columnNames());
        assertArrayEquals(new String[]{EventStoreConstants.COLUMN_POSITION},
                constraint(table, "uk_event_store_position").columnNames());
    }

    private UniqueConstraint constraint(Table table, String name) {
        for (UniqueConstraint key : table.uniqueConstraints()) {
            if (name.equals(key.name())) {
                return key;
            }
        }
        throw new AssertionError("Missing constraint " + name);
    }
}
