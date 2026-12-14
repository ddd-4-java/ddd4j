package io.ddd4j.spring.event;

import java.util.stream.Collectors;
import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.spring.context.SpringContext;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 验证 Spring 事件的租户匹配、异步线程上下文恢复及提交后发布。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringDomainEventTest {
    /**
     * 监听器按当前租户和任一受支持的策略匹配。
     */
    @Test
    void listenersMatchTheCurrentTenantAndAnySupportedStrategy() {
        try (val context = new AnnotationConfigApplicationContext(Listener.class);
             val scope = ThreadContext.open(ImmutableMap.of(ContextConstants.TENANT_ID, "shop-a"))) {
            context.publishEvent(new Payment("accepted", ImmutableList.of("notify", "paid")));
            context.publishEvent(new Payment("different-strategy", "cancelled"));
            context.publishEvent(new Payment("empty", (Collection<?>) null));
            context.publishEvent(new Payment("missing", (Object) null));
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            context.publishEvent(new Payment("different-tenant", "paid"));
            assertEquals(ImmutableList.of("accepted"), context.getBean(Listener.class).accepted);
        }
    }

    /**
     * 调度事件仅传递提交方租户，失败后恢复工作线程上下文。
     *
     * @throws Exception 等待调度线程执行事件失败时
     */
    @Test
    void scheduledEventsCarryOnlyTheSubmittingTenantAndRestoreTheWorkerAfterFailure() throws Exception {
        Object previous = ReflectionTestUtils.getField(SpringContext.class, "APPLICATION_CONTEXT");
        try (val context = new AnnotationConfigApplicationContext();
             val scope = ThreadContext.open(ImmutableMap.of())) {
            context.registerBean("taskScheduler", ThreadPoolTaskScheduler.class);
            context.registerBean(Listener.class);
            context.refresh();
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", context);
            val scheduler = context.getBean(ThreadPoolTaskScheduler.class);
            val failures = new ArrayList<Throwable>();
            scheduler.setErrorHandler(failures::add);
            scheduler.submit(() -> ThreadContext.set(ContextConstants.TENANT_ID, "worker")).get(5, TimeUnit.SECONDS);
            ThreadContext.set("request", "local");
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            new Payment("fail", "paid").publishIn(0);
            ThreadContext.remove(ContextConstants.TENANT_ID);
            new Payment("tenantless", "paid").publishAt(new Date());
            val worker = scheduler.submit(ThreadContext::getResources).get(5, TimeUnit.SECONDS);
            assertEquals(ImmutableMap.of(ContextConstants.TENANT_ID, "worker"), worker);
            assertEquals(ImmutableList.of("fail"), context.getBean(Listener.class).accepted);
            assertEquals(ImmutableList.of(ImmutableMap.of(ContextConstants.TENANT_ID, "shop-a"), ImmutableMap.of()),
                    context.getBean(Listener.class).observed);
            assertEquals(ImmutableList.of("dispatch failed"), failures.stream().map(Throwable::getMessage).collect(Collectors.toList()));
            assertEquals(ImmutableMap.of("request", "local"), ThreadContext.getResources());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", previous);
        }
    }

    /**
     * 提交后在提交方租户内发布，回滚时跳过发布。
     */
    @Test
    void publishAfterCommitUsesSubmittingTenantAndSkipsRollbacks() {
        Object previous = ReflectionTestUtils.getField(SpringContext.class, "APPLICATION_CONTEXT");
        try (val context = new AnnotationConfigApplicationContext(Listener.class);
             val scope = ThreadContext.open(ImmutableMap.of(ContextConstants.TENANT_ID, "shop-a"))) {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", context);
            val source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:publishAfterCommit");
            val transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
            val listener = context.getBean(Listener.class);

            new Payment("immediate", "paid").publishAfterCommit();
            assertEquals(ImmutableList.of("immediate"), listener.accepted);
            transaction.executeWithoutResult(status -> {
                new Payment("rolled-back", "paid").publishAfterCommit();
                status.setRollbackOnly();
            });
            assertEquals(ImmutableList.of("immediate"), listener.accepted);
            transaction.executeWithoutResult(status -> {
                new Payment("committed", "paid").publishAfterCommit();
                assertEquals(ImmutableList.of("immediate"), listener.accepted);
                ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            });
            assertEquals(ImmutableList.of("immediate", "committed"), listener.accepted);
            assertEquals(2, listener.observed.size());
            assertEquals(ImmutableMap.of(ContextConstants.TENANT_ID, "shop-b"), ThreadContext.getResources());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", previous);
        }
    }

    /**
     * 模拟付款事件的来源，供监听策略和租户路由用例使用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Payment extends SpringDomainEvent<String> {
        /**
         * 为监听器匹配测试指定事件来源和处理策略。
         *
         * @param source     触发支付事件的来源对象
         * @param strategies 该支付事件支持的处理策略集合
         */
        Payment(String source, Collection<?> strategies) {
            super(source, strategies);
        }

        /**
         * 为监听器匹配测试指定事件来源和处理策略。
         *
         * @param source   触发支付事件的来源对象
         * @param strategy 待匹配的处理策略
         */
        Payment(String source, Object strategy) {
            super(source, strategy);
        }
    }

    /**
     * 记录收到的支付事件，供测试校验监听策略和租户筛选。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Listener {
        /**
         * 通过租户和策略筛选后收到的事件记录。
         */
        private final List<String> accepted = new ArrayList<>();
        /**
         * 事件监听器执行时捕获的上下文快照。
         */
        private final List<Map<Object, Object>> observed = new ArrayList<>();

        /**
         * 记录监听器在当前事件分发中收到的事件。
         *
         * @param event 当前用例交给处理器的事件
         */
        @Order(1)
        @EventListener
        public void observe(Payment event) {
            observed.add(ThreadContext.getResources());
        }

        /**
         * 记录符合监听条件的事件以核对租户和处理策略。
         *
         * @param event 当前用例交给处理器的事件
         */
        @EventListener(condition = "#root.event.tenantIn('shop-a', 'shop-c') && #root.event.supports('paid', 'refund')")
        public void receive(Payment event) {
            accepted.add(event.source());
            if ("fail".equals(event.source())) {
                ThreadContext.set("failed", true);
                throw new IllegalStateException("dispatch failed");
            }
        }
    }
}
