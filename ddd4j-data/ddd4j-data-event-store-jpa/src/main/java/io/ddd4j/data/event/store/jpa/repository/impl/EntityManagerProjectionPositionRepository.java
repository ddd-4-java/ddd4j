package io.ddd4j.data.event.store.jpa.repository.impl;

import java.util.Collections;
import java.util.stream.Collectors;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;
import io.ddd4j.data.event.store.jpa.entity.ProjectionPositionEntity;
import javax.persistence.EntityManager;
import javax.persistence.TransactionRequiredException;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * 纯 JPA 投影位置仓库，使用既有 ProjectionPositionEntity 映射，无 Spring 容器要求。
 * 查询返回不可变位置值和不可修改列表；缺行 reset 创建零位置。
 * 写操作参与调用方已开启的事务并 flush，失败由调用方回滚；不自行提交、清空或关闭上下文。
 * 同一实体管理器可与 EventStore、业务写入共享事务。应用负责事务范围和线程隔离。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class EntityManagerProjectionPositionRepository implements ProjectionPositionRepository {

    /**
     * 宿主提供并负责关闭的实体管理器。
     */
    private final EntityManager entityManager;

    /**
     * 使用指定的实体管理器读写投影检查点。
     *
     * @param entityManager 已配置 ProjectionPositionEntity 的实体管理器，由调用方管理生命周期
     */
    public EntityManagerProjectionPositionRepository(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    /**
     * 复制 JPA 实体的流标识及事件序号。
     *
     * @param entity 数据库返回的持久化实体
     * @return 独立于 JPA 实体的投影位置
     */
    private static ProjectionPosition snapshot(ProjectionPositionEntity entity) {
        return new DefaultProjectionPosition(entity.getStreamId(), entity.getNextEventNumber());
    }

    /**
     * 查询指定事件流的投影检查点。
     *
     * @param streamId 投影流 ID
     * @return 与给定流标识对应的投影检查点
     */
    @Override
    public Optional<ProjectionPosition> findByStreamId(String streamId) {
        return findEntity(streamId).map(EntityManagerProjectionPositionRepository::snapshot);
    }

    /**
     * 按投影流标识查找检查点。
     *
     * @param streamId 投影流标识
     * @return 检查点实体，未建立时为空
     */
    private Optional<ProjectionPositionEntity> findEntity(String streamId) {
        return Optional.ofNullable(entityManager.find(ProjectionPositionEntity.class, streamId));
    }

    /**
     * 查询存储中符合条件的记录。
     *
     * @return 满足条件的结果列表
     */
    @Override
    public List<ProjectionPosition> findAll() {
        return entityManager.createQuery("select p from ProjectionPositionEntity p", ProjectionPositionEntity.class)
                .getResultList().stream().map(EntityManagerProjectionPositionRepository::snapshot).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 在持久化存储中写入指定事件流的投影检查点。
     *
     * <p>此实现调用 <code>requireTransaction()</code>。</p>
     *
     * @param position 投影位置
     * @return 实际返回<code>snapshot(entity)</code>
     */
    @Override
    public ProjectionPosition save(ProjectionPosition position) {
        Objects.requireNonNull(position, "position must not be null");
        requireTransaction();
        String streamId = position.getStreamId();
        ProjectionPositionEntity entity = findEntity(streamId).orElse(null);
        if (Objects.isNull(entity)) {
            entity = new ProjectionPositionEntity(streamId, position.getNextEventNumber());
            entityManager.persist(entity);
        } else {
            // find 返回的实体已受管，直接更新，避免再次查询或 merge。
            entity.setNextEventNumber(position.getNextEventNumber());
        }
        entityManager.flush();
        return snapshot(entity);
    }

    /**
     * 删除指定事件流的投影检查点。
     *
     * <p>此实现调用 <code>requireTransaction()</code>。</p>
     *
     * @param streamId 投影流 ID
     */
    @Override
    public void deleteByStreamId(String streamId) {
        requireTransaction();
        findEntity(streamId).ifPresent(entityManager::remove);
        entityManager.flush();
    }

    /**
     * 将指定流的投影检查点重置为零。
     *
     * <p>此实现调用 <code>requireTransaction()</code>。</p>
     *
     * @param streamId 投影流 ID
     */
    @Override
    public void resetToZero(String streamId) {
        requireTransaction();
        // 先保留同事务未 flush 的业务变更，再执行批量更新；仅刷新目标行，避免清空整个上下文。
        entityManager.flush();
        int updated = entityManager.createQuery(
                        "update ProjectionPositionEntity p set p.nextEventNumber = 0 where p.streamId = :streamId")
                .setParameter("streamId", streamId)
                .executeUpdate();
        if (updated == 0) {
            // 部分驱动对已经为零的行也返回零，先确认是否真的缺行。
            save(new DefaultProjectionPosition(streamId, 0L));
        } else {
            findEntity(streamId).ifPresent(entityManager::refresh);
        }
    }

    /**
     * 数据库端自增已有流，并刷新该行保证读回最新值。
     *
     * @param streamId 已存在的流标识
     * @param delta    增量，保留旧入口接受零或负数的行为
     * @return 更新后位置
     * @throws IllegalArgumentException 流不存在
     */
    public long incrementBy(String streamId, long delta) {
        requireTransaction();
        entityManager.flush();
        int updated = entityManager.createQuery("update ProjectionPositionEntity p "
                        + "set p.nextEventNumber = p.nextEventNumber + :delta where p.streamId = :streamId")
                .setParameter("streamId", streamId).setParameter("delta", delta).executeUpdate();
        if (updated == 0) {
            throw new IllegalArgumentException("projection position not found: " + streamId);
        }
        ProjectionPositionEntity entity = findEntity(streamId).orElseThrow(
                () -> new IllegalStateException("projection position disappeared after increment: " + streamId));
        entityManager.refresh(entity);
        return entity.getNextEventNumber();
    }

    /**
     * 要求当前实体管理器已加入事务以安全写入检查点。
     *
     * @throws TransactionRequiredException 未加入调用方事务
     */
    private void requireTransaction() {
        if (!entityManager.isJoinedToTransaction()) {
            throw new TransactionRequiredException("an active caller-managed transaction is required");
        }
    }
}
