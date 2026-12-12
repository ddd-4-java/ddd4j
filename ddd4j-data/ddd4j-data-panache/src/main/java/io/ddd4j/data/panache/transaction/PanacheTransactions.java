package io.ddd4j.data.panache.transaction;

import io.quarkus.arc.Unremovable;
import javax.enterprise.inject.spi.CDI;
import javax.enterprise.context.ApplicationScoped;
import javax.transaction.Transactional;
import javax.persistence.EntityManager;

import java.util.function.Supplier;

/** 宿主管理的 Panache 事务入口，不调用容器 EntityManager 的 getTransaction。 */
public final class PanacheTransactions {
    private PanacheTransactions() {
    }

    /**
     * @param entityManager 当前持久化上下文
     * @param message 未加入 JTA 事务时的诊断信息
     */
    public static void requireJoined(EntityManager entityManager, String message) {
        if (!entityManager.isJoinedToTransaction()) {
            throw new IllegalStateException(message);
        }
    }

    /**
     * 挂起外层事务，使用独立事务完成本次派发或事件流追加。
     * @param action 需独立提交的数据库操作
     * @param <T> 返回类型
     * @return 独立事务提交后的结果
     */
    public static <T> T requiringNew(Supplier<T> action) {
        return CDI.current().select(IndependentTransaction.class).get().execute(action);
    }

    /** Quarkus 1 通过 CDI 拦截器挂起当前事务。编程式查找的 Bean 需要保留。 */
    @ApplicationScoped
    @Unremovable
    static class IndependentTransaction {

        @Transactional(Transactional.TxType.REQUIRES_NEW)
        public <T> T execute(Supplier<T> action) {
            return action.get();
        }
    }
}
