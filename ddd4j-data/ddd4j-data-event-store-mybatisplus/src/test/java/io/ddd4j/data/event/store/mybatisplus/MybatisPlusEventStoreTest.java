package io.ddd4j.data.event.store.mybatisplus;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.ddd.event.AggregateRootId;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.EntityIdPath;
import io.ddd4j.core.ddd.event.EntityType;
import io.ddd4j.core.ddd.event.StringEntityType;
import io.ddd4j.data.projection.mybatisplus.MybatisPlusProjectionPositionRepository;
import lombok.Data;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MybatisPlusEventStoreTest {
    /** 同一连接工厂同时服务两个租户，按流读取仅返回当前租户，游标在表内唯一。 */
    @Test
    void tenantStreamsAreIndependentWithGlobalPositions() throws Exception {
        MybatisPlusEventStore eventStore = new MybatisPlusEventStore(factory());
        OrderId id = new OrderId();
        try (ThreadContext.Scope ignored = ThreadContext.open()) {
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            eventStore.append("Order", id, List.of(new Paid(id)), 0);
            long first = eventStore.readAll(0, 10).get(0).position();
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            assertTrue(eventStore.read("Order", id).isEmpty());
            assertTrue(eventStore.read("Order", id, 1, 2).isEmpty());
            assertTrue(eventStore.readAll(0, 10).isEmpty());
            eventStore.append("Order", id, List.of(new Paid(id)), 0);
            assertEquals(1, eventStore.readAll(0, 10).size());
            assertTrue(eventStore.read("Order", id, 1, 1).get(0).position() > first);
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            assertEquals(first, eventStore.readAll(0, 10).get(0).position());
        }
    }

    @Test
    void rollbackAndCommitWithTheBusinessMapper() throws Exception {
        SqlSessionFactory factory = factory();
        MybatisPlusEventStore reader = new MybatisPlusEventStore(factory);
        assertTrue(reader.readAll(0, 10).isEmpty());
        OrderId id = new OrderId();
        try (SqlSession session = factory.openSession(false);
             Statement ddl = session.getConnection().createStatement()) {
            ddl.execute("CREATE TABLE payment_receipt (id BIGINT PRIMARY KEY)");
            ddl.execute("CREATE TABLE ddd4j_projection_position (stream_id VARCHAR(250) PRIMARY KEY, "
                    + "next_event_number BIGINT NOT NULL)");
            PaymentMapper mapper = session.getMapper(PaymentMapper.class);
            MybatisPlusEventStore events = new MybatisPlusEventStore(mapper);
            MybatisPlusProjectionPositionRepository positions = new MybatisPlusProjectionPositionRepository(mapper);
            Payment payment = new Payment();
            payment.setId(1L);
            mapper.insert(payment);
            events.append("Order", id, List.of(new Paid(id)), 0);
            positions.save(new DefaultProjectionPosition("orders", 2));
            assertEquals(1, events.read("Order", id).size());
            assertTrue(reader.readAll(0, 10).isEmpty());
            session.rollback();
            assertNull(mapper.selectById(1L));
            assertTrue(positions.findByStreamId("orders").isEmpty());
            assertTrue(reader.readAll(0, 10).isEmpty());
            mapper.insert(payment);
            events.append("Order", id, List.of(new Paid(id), new Paid(id)), 0);
            positions.save(new DefaultProjectionPosition("orders", 3));
            session.commit();
        }
        assertEquals(3L, new MybatisPlusProjectionPositionRepository(factory)
                .findByStreamId("orders").orElseThrow().getNextEventNumber());
        assertEquals(2L, reader.read("Order", id, 2, 2).get(0).version());
        assertEquals(2, reader.readAll(1, 10).size());
        assertThrows(AggregateVersionConflictException.class, () ->
                reader.append("Order", id, List.of(new Paid(id)), 0));
    }

    static final class OrderId implements AggregateRootId {
        private static final long serialVersionUID = 1L;

        @Override
        public EntityType getType() {
            return new StringEntityType("Order");
        }

        @Override
        public String asString() {
            return "one";
        }

        @Override
        public String asTypedString() {
            return "Order:one";
        }
    }

    static final class Paid extends DomainEvent<OrderId> {
        Paid() {
            super();
        }

        Paid(OrderId id) {
            super(new EntityIdPath(id));
        }
    }

    @Data
    @TableName("payment_receipt")
    static class Payment {
        @TableId
        private Long id;
    }

    interface PaymentMapper extends BaseMapper<Payment> {
    }

    private SqlSessionFactory factory() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        MybatisConfiguration config = new MybatisConfiguration(new Environment(
                "orders", new JdbcTransactionFactory(), source));
        config.addMapper(PaymentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(config);
    }
}
