package io.ddd4j.data.event.store.r2dbc;

import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.data.event.store.r2dbc.entity.StoredEventEntity;
import io.ddd4j.data.event.store.r2dbc.model.StoredEventRecord;
import io.ddd4j.data.event.store.r2dbc.query.StoredEventQuery;
import io.ddd4j.data.event.store.r2dbc.repository.impl.R2dbcStoredEventRepositoryImpl;
import io.ddd4j.kit.lang.MappingKit;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 验证专用仓储复用的类型映射、注册边界及订阅时拒绝的通用写操作。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class StorageRepositoryContractTest {

    /** 专用仓储只登记模型、行和查询之间的关系，不能抢占同名业务仓储。 */
    @Test
    void resolvesTheRowAndQueryWithoutRegisteringAnInstance() {
        Object original = MappingKit.get("MODEL_NAME", "storedEventRecord");
        R2dbcStoredEventRepositoryImpl repository = new R2dbcStoredEventRepositoryImpl();
        assertSame(StoredEventRecord.class, repository.resolveModelClass());
        assertSame(StoredEventEntity.class, MappingKit.get("MODEL_PO", StoredEventRecord.class));
        assertSame(StoredEventRecord.class, MappingKit.get("MODEL_PO", StoredEventEntity.class));
        assertSame(StoredEventQuery.class, MappingKit.get("MODEL_QUERY", StoredEventRecord.class));
        assertSame(StoredEventRecord.class, MappingKit.get("MODEL_QUERY", StoredEventQuery.class));
        assertSame(original, MappingKit.get("MODEL_NAME", "storedEventRecord"));
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repository(StoredEventRecord.class));
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repositoryForQuery(StoredEventQuery.class));
    }

    /** 不借用连接也能完成模型与持久化行的转换。 */
    @Test
    void copiesStreamIdentityWithoutAnOpenConnection() {
        R2dbcStoredEventRepositoryImpl repository = new R2dbcStoredEventRepositoryImpl();
        StoredEventEntity row = new StoredEventEntity();
        row.setId(71L);
        row.setTenantId("shop-a");
        row.setPosition(13L);
        StoredEventRecord model = repository.toModel(row);
        assertEquals(71L, model.id());
        assertEquals("shop-a", model.getTenantId());
        assertEquals(13L, repository.toPersistenceObject(model).getPosition());
    }

    /** 通用覆盖和删除不得越过事件追加协议，响应式调用只能在订阅后报告拒绝。 */
    @Test
    void rejectsHistoryRewritesOnSubscription() {
        R2dbcStoredEventRepositoryImpl repository = new R2dbcStoredEventRepositoryImpl();
        StepVerifier.create(repository.deleteDataById(1L)).expectError(UnsupportedOperationException.class).verify();
        StepVerifier.create(repository.updateById(new StoredEventRecord()))
                .expectError(UnsupportedOperationException.class).verify();
        StepVerifier.create(repository.saveBatch(Collections.singletonList(new StoredEventRecord())))
                .expectError(UnsupportedOperationException.class).verify();
    }
}
