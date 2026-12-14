package io.ddd4j.data.event.store.mybatisplus;

import com.google.common.collect.ImmutableList;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.eventstore.AggregateVersionConflictException;
import io.ddd4j.core.cqrs.readmodel.DefaultProjectionPosition;
import io.ddd4j.core.ddd.event.*;
import io.ddd4j.data.event.store.mybatisplus.repository.impl.MybatisPlusProjectionPositionRepository;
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

/**
 * 验证 Plus 事件存储与业务 Mapper 共用事务，并按租户隔离流版本。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MybatisPlusEventStoreTest {
    /**
     * 同一连接工厂同时服务两个租户，按流读取仅返回当前租户，游标在表内唯一。
     *
     * @throws Exception 打开会话或核对事件落库结果失败时
     */
    @Test
    void tenantStreamsAreIndependentWithGlobalPositions() throws Exception {
        MybatisPlusEventStore eventStore = new MybatisPlusEventStore(factory());
        OrderId id = new OrderId();
        try (ThreadContext.Scope ignored = ThreadContext.open()) {
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            eventStore.append("Order", id, ImmutableList.of(new Paid(id)), 0);
            long first = eventStore.readAll(0, 10).get(0).position();
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-b");
            assertTrue(eventStore.read("Order", id).isEmpty());
            assertTrue(eventStore.read("Order", id, 1, 2).isEmpty());
            assertTrue(eventStore.readAll(0, 10).isEmpty());
            eventStore.append("Order", id, ImmutableList.of(new Paid(id)), 0);
            assertEquals(1, eventStore.readAll(0, 10).size());
            assertTrue(eventStore.read("Order", id, 1, 1).get(0).position() > first);
            ThreadContext.set(ContextConstants.TENANT_ID, "shop-a");
            assertEquals(first, eventStore.readAll(0, 10).get(0).position());
        }
    }

    /**
     * 业务 Mapper 和事件追加一起提交或回滚。
     *
     * @throws Exception 打开会话或核对事件落库结果失败时
     */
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
            events.append("Order", id, ImmutableList.of(new Paid(id)), 0);
            positions.save(new DefaultProjectionPosition("orders", 2));
            assertEquals(1, events.read("Order", id).size());
            assertTrue(reader.readAll(0, 10).isEmpty());
            session.rollback();
            assertNull(mapper.selectById(1L));
            assertFalse(positions.findByStreamId("orders").isPresent());
            assertTrue(reader.readAll(0, 10).isEmpty());
            mapper.insert(payment);
            events.append("Order", id, ImmutableList.of(new Paid(id), new Paid(id)), 0);
            positions.save(new DefaultProjectionPosition("orders", 3));
            session.commit();
        }
        assertEquals(3L, new MybatisPlusProjectionPositionRepository(factory)
                .findByStreamId("orders").orElseThrow(java.util.NoSuchElementException::new).getNextEventNumber());
        assertEquals(2L, reader.read("Order", id, 2, 2).get(0).version());
        assertEquals(2, reader.readAll(1, 10).size());
        assertThrows(AggregateVersionConflictException.class, () ->
                reader.append("Order", id, ImmutableList.of(new Paid(id)), 0));
    }

    /**
     * 为当前用例建立独立的持久化工厂。
     *
     * @return 负责创建测试会话的工厂
     */
    private SqlSessionFactory factory() {
        JdbcDataSource source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        MybatisConfiguration config = new MybatisConfiguration(new Environment(
                "orders", new JdbcTransactionFactory(), source));
        config.addMapper(PaymentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(config);
    }

    /**
     * 提供支付记录的写入入口和当前业务会话。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface PaymentMapper extends BaseMapper<Payment> {
    }

    /**
     * 订单事件流的聚合标识，提供带类型前缀的持久化表示。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderId implements AggregateRootId {
        /**
         * Java 序列化兼容标识。
         */
        private static final long serialVersionUID = 1L;

        /**
         * 读取标识所属的实体类型。
         *
         * @return 用于区分不同实体的类型
         */
        @Override
        public EntityType getType() {
            return new StringEntityType("Order");
        }

        /**
         * 读取不含类型前缀的实体键。
         *
         * @return 标识的业务值
         */
        @Override
        public String asString() {
            return "one";
        }

        /**
         * 将实体类型和业务键组合为可持久化的标识。
         *
         * @return 带类型前缀的完整标识
         */
        @Override
        public String asTypedString() {
            return "Order:one";
        }
    }

    /**
     * 支付完成事件，用于核对业务写入和事件追加的提交边界。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Paid extends DomainEvent<OrderId> {
        /**
         * 为事件反序列化提供无参构造入口。
         */
        Paid() {
            super();
        }

        /**
         * 为支付事务测试构造已支付事件。
         *
         * @param id 当前用例使用的记录标识
         */
        Paid(OrderId id) {
            super(new EntityIdPath(id));
        }
    }

    /**
     * 支付记录，用于观察消息或事件写入与业务行的事务一致性。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @TableName("payment_receipt")
    static class Payment {
        /**
         * 当前测试记录的标识。
         */
        @TableId
        private Long id;
    }
}
