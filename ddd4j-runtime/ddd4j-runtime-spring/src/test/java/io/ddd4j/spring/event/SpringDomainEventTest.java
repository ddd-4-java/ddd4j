package io.ddd4j.spring.event;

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

class SpringDomainEventTest {
    @Test
    void listenersMatchTheCurrentTenantAndAnySupportedStrategy() {
        try (var context = new AnnotationConfigApplicationContext(Listener.class);
             var scope = ThreadContext.open(Map.of(ContextConstants.TENANT_ID, "shop-a"))) {
            context.publishEvent(new Payment("accepted", List.of("notify", "paid")));
            context.publishEvent(new Payment("different-strategy", "cancelled"));
            context.publishEvent(new Payment("empty", (Collection<?>) null));
            context.publishEvent(new Payment("missing", (Object) null));
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            context.publishEvent(new Payment("different-tenant", "paid"));
            assertEquals(List.of("accepted"), context.getBean(Listener.class).accepted);
        }
    }

    @Test
    void scheduledEventsCarryOnlyTheSubmittingTenantAndRestoreTheWorkerAfterFailure() throws Exception {
        Object previous = ReflectionTestUtils.getField(SpringContext.class, "APPLICATION_CONTEXT");
        try (var context = new AnnotationConfigApplicationContext();
             var scope = ThreadContext.open(Map.of())) {
            context.registerBean("taskScheduler", ThreadPoolTaskScheduler.class);
            context.registerBean(Listener.class);
            context.refresh();
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", context);
            var scheduler = context.getBean(ThreadPoolTaskScheduler.class);
            var failures = new ArrayList<Throwable>();
            scheduler.setErrorHandler(failures::add);
            scheduler.submit(() -> ThreadContext.set(ContextConstants.TENANT_ID, "worker")).get(5, TimeUnit.SECONDS);
            ThreadContext.set("request", "local");
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            new Payment("fail", "paid").publishIn(0);
            ThreadContext.remove(ContextConstants.TENANT_ID);
            new Payment("tenantless", "paid").publishAt(new Date());
            var worker = scheduler.submit(ThreadContext::getResources).get(5, TimeUnit.SECONDS);
            assertEquals(Map.of(ContextConstants.TENANT_ID, "worker"), worker);
            assertEquals(List.of("fail"), context.getBean(Listener.class).accepted);
            assertEquals(List.of(Map.of(ContextConstants.TENANT_ID, "shop-a"), Map.of()),
                    context.getBean(Listener.class).observed);
            assertEquals(List.of("dispatch failed"), failures.stream().map(Throwable::getMessage).toList());
            assertEquals(Map.of("request", "local"), ThreadContext.getResources());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", previous);
        }
    }

    @Test
    void publishAfterCommitUsesSubmittingTenantAndSkipsRollbacks() {
        Object previous = ReflectionTestUtils.getField(SpringContext.class, "APPLICATION_CONTEXT");
        try (var context = new AnnotationConfigApplicationContext(Listener.class);
             var scope = ThreadContext.open(Map.of(ContextConstants.TENANT_ID, "shop-a"))) {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", context);
            var source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:publishAfterCommit");
            var transaction = new TransactionTemplate(new DataSourceTransactionManager(source));
            var listener = context.getBean(Listener.class);

            new Payment("immediate", "paid").publishAfterCommit();
            assertEquals(List.of("immediate"), listener.accepted);
            transaction.executeWithoutResult(status -> {
                new Payment("rolled-back", "paid").publishAfterCommit();
                status.setRollbackOnly();
            });
            assertEquals(List.of("immediate"), listener.accepted);
            transaction.executeWithoutResult(status -> {
                new Payment("committed", "paid").publishAfterCommit();
                assertEquals(List.of("immediate"), listener.accepted);
                ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            });
            assertEquals(List.of("immediate", "committed"), listener.accepted);
            assertEquals(2, listener.observed.size());
            assertEquals(Map.of(ContextConstants.TENANT_ID, "shop-b"), ThreadContext.getResources());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "APPLICATION_CONTEXT", previous);
        }
    }

    static class Payment extends SpringDomainEvent<String> {
        Payment(String source, Collection<?> strategies) {
            super(source, strategies);
        }

        Payment(String source, Object strategy) {
            super(source, strategy);
        }
    }

    static class Listener {
        private final List<String> accepted = new ArrayList<>();
        private final List<Map<Object, Object>> observed = new ArrayList<>();

        @Order(1)
        @EventListener
        public void observe(Payment event) {
            observed.add(ThreadContext.getResources());
        }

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
