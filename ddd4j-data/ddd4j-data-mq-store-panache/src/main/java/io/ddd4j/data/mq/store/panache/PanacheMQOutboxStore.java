package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import io.ddd4j.data.mq.store.panache.repository.impl.PanacheOutboxRecordRepositoryImpl;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;

import java.util.function.Supplier;

/**
 * 追加使用 Panache 的当前持久化上下文，派发由 Narayana 挂起外层事务并独立提交。
 *
 * <p>通过 {@link PanacheOutboxRecordRepositoryImpl} 复用 JPA 条件操作。业务追加和独立派发共享实体管理器代理，由 JTA 决定当前事务。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Singleton
public class PanacheMQOutboxStore extends JpaMQOutboxStore {

    /**
     * 绑定用于登记发件箱消息的持久化组件。
     *
     * @param entityManager Quarkus 管理的事务作用域实体管理器代理
     */
    @Inject
    public PanacheMQOutboxStore(EntityManager entityManager) {
        super(entityManager, new PanacheOutboxRecordRepositoryImpl(entityManager));
    }

    /**
     * 通过 Panache 校验实体管理器已加入当前 JTA 事务。
     *
     * @param message 未加入业务事务时的异常提示
     */
    @Override
    protected void requireBusinessTransaction(String message) {
        PanacheTransactions.requireJoined(entityManager, message);
    }

    /**
     * 在独立的 JTA 事务中执行发件箱派发操作。
     *
     * @param <T>       独立操作返回的结果类型
     * @param operation 独立事务的操作名称
     * @param action    新事务中需要执行的操作
     * @return 独立事务中产生的操作结果
     */
    @Override
    protected <T> T independent(String operation, Supplier<T> action) {
        return PanacheTransactions.requiringNew(action);
    }
}
