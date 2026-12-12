package io.ddd4j.data.jpa.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;

import java.util.Objects;
import java.util.function.Supplier;

/** 共享实体管理器和资源本地事务边界。宿主始终负责关闭实体管理器。 */
public abstract class JpaStore {

    /** 当前存储绑定的实体管理器。 */
    protected final EntityManager entityManager;

    /** @param entityManager 调用方提供的实体管理器 */
    protected JpaStore(EntityManager entityManager) {
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager must not be null");
    }

    /**
     * 兼容资源本地事务与容器代理。只使用 JTA 的适配器可以限定为已加入的事务。
     * @param message 缺少调用方事务时的操作提示
     */
    protected void requireBusinessTransaction(String message) {
        if (!hasActiveBusinessTransaction()) {
            throw new IllegalStateException(message);
        }
    }

    private boolean hasActiveBusinessTransaction() {
        if (entityManager.isJoinedToTransaction()) {
            return true;
        }
        try {
            return entityManager.getTransaction().isActive();
        } catch (IllegalStateException exception) {
            return false;
        }
    }

    /**
     * 只提交自己开启的事务。检测到宿主事务时，在执行任何写入之前拒绝操作。
     * @param conflict 活动事务与当前操作冲突时的诊断信息
     * @param action 本次独立操作
     * @param <T> 返回类型
     * @return 提交成功后的结果
     */
    protected final <T> T inLocalTransaction(String conflict, Supplier<T> action) {
        EntityTransaction transaction = entityManager.getTransaction();
        if (transaction.isActive()) {
            throw new IllegalStateException(conflict);
        }
        try {
            transaction.begin();
            T result = action.get();
            transaction.commit();
            return result;
        } catch (RuntimeException | Error failure) {
            try {
                if (transaction.isActive()) {
                    transaction.rollback();
                }
            } catch (RuntimeException | Error cleanup) {
                if (failure != cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }
}
