package io.ddd4j.data.event.store.panache.repository.impl;

import io.ddd4j.core.cqrs.eventstore.EventStoreTenant;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventEntity;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventId;
import io.ddd4j.data.event.store.panache.model.StoredEventRecord;
import io.ddd4j.data.event.store.panache.query.StoredEventQuery;
import io.ddd4j.data.event.store.panache.repository.PanacheStoredEventRepository;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;

import java.util.List;
import java.util.Objects;

/**
 * 使用宿主 EntityManager 维护 Panache 事件行。流查询带租户条件，全表位置分配不按租户分区。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheStoredEventRepositoryImpl
        extends BaseRepositoryImpl<StoredEventRecord, PanacheStoredEventEntity, StoredEventQuery, PanacheStoredEventId>
        implements PanacheStoredEventRepository {

    /**
     * 计数和读取共用的租户、类型和标识条件。
     */
    private static final String STREAM = " FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant "
            + "AND e.aggregateType = :aggregateType AND e.aggregateId = :aggregateId";

    /**
     * 由资源本地事务或容器 JTA 绑定的实体管理器。
     */
    private final EntityManager entityManager;

    /**
     * 绑定当前持久化上下文，不开启事务。
     *
     * @param entityManager 宿主实体管理器
     */
    public PanacheStoredEventRepositoryImpl(EntityManager entityManager) {
        super(Scope.STORAGE);
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    @Override
    public long count(StoredEventQuery stream) {
        return stream.bind(entityManager.createQuery("SELECT COUNT(e)" + STREAM, Long.class)).getSingleResult();
    }

    @Override
    public long nextPosition() {
        try {
            Long maximum = entityManager.createQuery(
                            "SELECT COALESCE(MAX(e.position), 0) FROM PanacheStoredEventEntity e", Long.class)
                    .getSingleResult();
            return (Objects.isNull(maximum) ? 0L : maximum) + 1L;
        } catch (NoResultException exception) {
            return 1L;
        }
    }

    @Override
    public PanacheStoredEventEntity insertData(PanacheStoredEventEntity row) {
        if (!EventStoreTenant.current().equals(Objects.requireNonNull(row, "row").getTenantId())) {
            throw new IllegalArgumentException("Event tenant does not match the current tenant");
        }
        return super.insertData(entityManager, row);
    }

    @Override
    public List<PanacheStoredEventEntity> findList(StoredEventQuery stream, long fromVersion, long toVersion) {
        return stream.bind(entityManager.createQuery("SELECT e" + STREAM
                                + " AND e.version BETWEEN :fromVersion AND :toVersion ORDER BY e.version ASC",
                        PanacheStoredEventEntity.class))
                .setParameter("fromVersion", fromVersion)
                .setParameter("toVersion", toVersion)
                .getResultList();
    }

    @Override
    public List<PanacheStoredEventEntity> findFromPosition(long fromPosition, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return entityManager.createQuery(
                        "SELECT e FROM PanacheStoredEventEntity e WHERE e.tenantId = :tenant AND e.position >= :fromPosition "
                                + "ORDER BY e.position ASC", PanacheStoredEventEntity.class)
                .setParameter("tenant", EventStoreTenant.current())
                .setParameter("fromPosition", fromPosition)
                .setMaxResults(limit)
                .getResultList();
    }
}
