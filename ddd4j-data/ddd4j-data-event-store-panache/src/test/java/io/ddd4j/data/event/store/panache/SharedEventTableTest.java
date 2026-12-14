package io.ddd4j.data.event.store.panache;

import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.eventstore.EventStore;
import io.ddd4j.core.cqrs.eventstore.StoredEvent;
import io.ddd4j.core.ddd.event.EntityIdRegistry;
import io.ddd4j.data.event.store.jpa.JpaEventStore;
import io.ddd4j.data.event.store.jpa.entity.StoredEventEntity;
import io.ddd4j.data.event.store.mybatis.MybatisEventStore;
import io.ddd4j.data.event.store.mybatisplus.MybatisPlusEventStore;
import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.OrderCreatedEvent;
import io.ddd4j.data.event.store.panache.PanacheEventStoreTest.TestAggregateRootId;
import io.ddd4j.data.event.store.panache.entity.PanacheStoredEventEntity;
import io.ddd4j.data.event.store.r2dbc.R2dbcEventStore;
import io.r2dbc.h2.CloseableConnectionFactory;
import io.r2dbc.h2.H2ConnectionFactory;
import io.r2dbc.h2.H2ConnectionOption;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 在同一张真实 H2 表中交替写入，用另一种适配器续写并按全局位置重放。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SharedEventTableTest {

    /**
     * 五种适配器能接续同一条流且保持租户隔离。
     */
    @Test
    void fiveAdaptersContinueOneStreamWithoutCrossingTenants() {
        String database = "event_contract_" + System.nanoTime();
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1");
        source.setUser("sa");
        MybatisConfiguration configuration = new MybatisConfiguration(
                new Environment("events", new JdbcTransactionFactory(), source));
        SqlSessionFactory factory = new MybatisSqlSessionFactoryBuilder().build(configuration);
        CloseableConnectionFactory reactive = H2ConnectionFactory.inMemory(database, "sa", "",
                ImmutableMap.of(H2ConnectionOption.DB_CLOSE_DELAY, "-1"));
        EntityIdRegistry.register("Order", TestAggregateRootId::new);
        try (ThreadContext.Scope ignored = ThreadContext.open();
             SessionFactory orm = new Configuration()
                     .setProperty("hibernate.connection.url", source.getURL())
                     .setProperty("hibernate.connection.username", "sa")
                     .setProperty("hibernate.connection.password", "")
                     .setProperty("hibernate.hbm2ddl.auto", "none")
                     .addAnnotatedClass(StoredEventEntity.class)
                     .addAnnotatedClass(PanacheStoredEventEntity.class)
                     .buildSessionFactory();
             Session jpa = orm.openSession();
             Session panache = orm.openSession()) {
            List<EventStore> stores = ImmutableList.of(new MybatisEventStore(factory), new JpaEventStore(jpa),
                    new MybatisPlusEventStore(factory), new PanacheEventStore(panache), new R2dbcEventStore(reactive));
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            TestAggregateRootId id = new TestAggregateRootId("order:one");
            for (int i = 0; i < stores.size(); i++) {
                stores.get(i).append("Order", id, ImmutableList.of(new OrderCreatedEvent(id)), i);
            }
            for (EventStore store : stores) {
                assertThrows(IllegalArgumentException.class, () -> store.readAll(1, 0));
                assertEquals(5, store.read("Order", id).size());
                assertEquals(3, store.read("Order", id, 2, 4).size());
                List<StoredEvent> page = store.readAll(2, 3);
                assertEquals(ImmutableList.of(2L, 3L, 4L), page.stream().map(StoredEvent::position).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList)));
                for (StoredEvent event : page) {
                    assertEquals(id.asString(), event.aggregateId().asString());
                    assertEquals(id.asTypedString(), event.aggregateId().asTypedString());
                    assertTrue(event.payload() instanceof OrderCreatedEvent);
                }
                assertThrows(AggregateVersionConflictException.class,
                        () -> store.append("Order", id, ImmutableList.of(new OrderCreatedEvent(id)), 4));
            }
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            stores.get(4).append("Order", id, ImmutableList.of(new OrderCreatedEvent(id)), 0);
            for (EventStore store : stores) {
                assertEquals(1, store.read("Order", id).size());
                assertEquals(6L, store.readAll(0, 10).get(0).position());
            }
        } finally {
            EntityIdRegistry.unregister("Order");
            Mono.from(reactive.close()).block();
        }
    }
}
