package io.ddd4j.data.event.store.jpa;

import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.constant.EventStoreConstants;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntityId;
import io.ddd4j.data.event.store.jpa.model.StoredEventRecord;
import io.ddd4j.data.event.store.jpa.query.StoredEventQuery;
import io.ddd4j.data.event.store.jpa.repository.JpaStoredEventRepository;
import io.ddd4j.data.event.store.jpa.repository.impl.JpaStoredEventRepositoryImpl;
import io.ddd4j.data.jpa.entity.TenantAwareEntity;
import io.ddd4j.data.jpa.entity.TenantAwareId;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import javax.persistence.*;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 同时校验物理标识、流版本唯一性和真实的仓储继承关系。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class StoredEventEntityMappingTest {

    /**
     * 事件实体和仓储复用 JPA 基础类型。
     */
    @Test
    void eventRepositoriesUseJpaBusinessFoundations() {
        assertTrue(JpaAggregateRepository.class.isInterface());
        assertTrue(JpaStoredEventRepository.class.isInterface());
        assertArrayEquals(new Class<?>[]{JpaAggregateRepository.class}, JpaStoredEventRepository.class.getInterfaces());
        assertEquals(BaseRepositoryImpl.class, JpaStoredEventRepositoryImpl.class.getSuperclass());
        assertTrue(Arrays.asList(JpaStoredEventRepositoryImpl.class.getInterfaces())
                .contains(JpaStoredEventRepository.class));
        assertTrue(JpaAggregateRepository.class.isAssignableFrom(BaseRepositoryImpl.class));
        assertTrue(JpaAggregateRepository.class.isAssignableFrom(JpaStoredEventRepositoryImpl.class));

        Type[] expected = {StoredEventRecord.class, StoredEventEntity.class, StoredEventQuery.class, StoredEventEntityId.class};
        ParameterizedType contract = (ParameterizedType) JpaStoredEventRepository.class.getGenericInterfaces()[0];
        ParameterizedType implementation = (ParameterizedType) JpaStoredEventRepositoryImpl.class.getGenericSuperclass();
        assertArrayEquals(expected, contract.getActualTypeArguments());
        assertArrayEquals(expected, implementation.getActualTypeArguments());
        Method[] operations = JpaStoredEventRepository.class.getDeclaredMethods();
        assertEquals(2, operations.length);
        assertEquals(ImmutableSet.of("lockLatestPosition", "nextPosition"),
                Arrays.stream(operations).map(Method::getName).collect(Collectors.toSet()));
    }

    /**
     * 事件映射遵循共享表的主键与位置唯一约束。
     *
     * @throws NoSuchFieldException 实体基类缺少指定审计字段时
     */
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

    /**
     * 从表映射中按名称定位唯一约束。
     *
     * @param table 待核对的表
     * @param name  要查找的约束名称
     * @return 与指定名称匹配的唯一约束
     */
    private UniqueConstraint constraint(Table table, String name) {
        for (UniqueConstraint key : table.uniqueConstraints()) {
            if (name.equals(key.name())) {
                return key;
            }
        }
        throw new AssertionError("Missing constraint " + name);
    }
}
