package io.ddd4j.data.mq.store.panache;

import io.ddd4j.data.mq.store.jpa.JpaMQOutboxStore;
import javax.transaction.Transactional;
import javax.inject.Singleton;
import javax.inject.Inject;
import javax.persistence.EntityManager;

import java.util.function.Supplier;

/** 追加使用 Panache 的当前持久化上下文，派发由 Narayana 挂起外层事务并独立提交。 */
@Singleton
public class PanacheMQOutboxStore extends JpaMQOutboxStore {

    /** @param entityManager Quarkus 管理的事务作用域实体管理器代理 */
    @Inject
    public PanacheMQOutboxStore(EntityManager entityManager) {
        super(entityManager);
    }

    @Inject
    DispatchTransaction dispatch;

    /** Quarkus 1 由独立 CDI Bean 触发事务拦截器，保证挂起外层事务。 */
    @Singleton
    static class DispatchTransaction {
        @Transactional(Transactional.TxType.REQUIRES_NEW)
        public <T> T execute(Supplier<T> action) {
            return action.get();
        }
    }

    @Override
    protected <T> T independent(String operation, Supplier<T> action) {
        return dispatch.execute(action);
    }
}
