package io.ddd4j.data.mybatis.repository;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;

import java.util.Collection;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.data.mybatis.config.Ddd4jMybatisConfigurer;
import io.ddd4j.data.mybatis.context.Ddd4jTenantContext;
import io.ddd4j.data.mybatis.entity.TenantAwareEntity;
import io.ddd4j.data.mybatis.repository.impl.BaseRepositoryImpl;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 对真实订单表验证仓储审计和删除行为。 */
@Testcontainers(disabledWithoutDocker = true)
class NativeOrderAuditMySQLTest {
    private static final LocalDateTime ORIGINAL = LocalDateTime.of(2020, 1, 2, 3, 4, 5, 123_000_000);
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");

    @Test
    void orderAuditUsesTheSameRulesForSingleAndBatchWrites() throws SQLException {
        var configuration = new Configuration();
        configuration.setEnvironment(new Environment("trade-audit", new JdbcTransactionFactory(),
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", MYSQL.getJdbcUrl(),
                        MYSQL.getUsername(), MYSQL.getPassword())));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());

        configuration.addMapper(OrderMapper.class);
        var tenants = new Ddd4jTenantContext();
        var factory = new SqlSessionFactoryBuilder().build(configuration);
        try (SqlSession session = factory.openSession(true)) {
            OrderRepository repository = new OrderRepository(session.getMapper(OrderMapper.class));
            Long first;
            Long second;
            try (var tenant = tenants.open("payment-store-a")) {
                first = repository.save(order(null, "CREATED", 0)).id();
                second = repository.saveBatch(List.of(order(null, "CREATED", 0))).get(0).id();
                assertThat(first).isNotNull().isNotEqualTo(second);
                Order initial = repository.findById(first).orElseThrow();
                assertThat(initial.getCreatedTime()).isEqualTo(ORIGINAL);
                assertThat(initial.getCreatedBy()).isEqualTo(11L);
                assertThat(initial.getUpdatedBy()).isZero();
                assertThat(initial.getUpdatedTime()).isNull();
                assertThat(initial.getDeleted()).isZero();
                assertThat(initial.getTenantId()).isEqualTo("payment-store-a");
                Order withoutCreationTime = order(null, "CREATED", 0);
                withoutCreationTime.setCreatedBy(0);
                withoutCreationTime.setCreatedTime(null);
                Long generated = repository.save(withoutCreationTime).id();
                Order generatedAudit = repository.findById(generated).orElseThrow();
                assertThat(generatedAudit.getCreatedBy()).isZero();
                assertThat(generatedAudit.getCreatedTime()).isAfter(ORIGINAL);
                assertThat(generatedAudit.getCreatedTime().getNano() % 1_000_000).isZero();
                assertThat(generatedAudit.getUpdatedTime()).isNull();

                repository.updateById(order(first, "CONFIRMED", 31));
                Order updated = repository.findById(first).orElseThrow();
                assertAudit(updated, "CONFIRMED", 31);
                assertThat(repository.updateBatchById(List.of(
                        order(first, "CANCELLED", 41), order(second, "CANCELLED", 42)))).isEqualTo(2);
                assertAudit(repository.findById(first).orElseThrow(), "CANCELLED", 41);
                assertAudit(repository.findById(second).orElseThrow(), "CANCELLED", 42);
            }

            try (SqlSession transaction = factory.openSession(false); var tenant = tenants.open("payment-store-a")) {
                var crud = new CrudOrders(transaction.getMapper(OrderMapper.class));
                var row = new OrderRow();
                row.setOrderNo("data-crud");
                row.setOrderState("CREATED");
                row.setCreatedTime(ORIGINAL);
                row.setCreatedBy(11L);
                Long id = crud.insertData(row).getId();
                assertThat(crud.getOptById(id)).isPresent();
                assertThat(crud.listByIds(List.of(id))).extracting(Order::id).containsExactly(id);
                assertThat(id).isNotNull();
                assertThat(crud.findDataById(id).orElseThrow().getOrderState()).isEqualTo("CREATED");

                var replacement = new OrderRow();
                replacement.setId(first);
                replacement.setOrderNo("data-crud");
                replacement.setCreatedBy(99L);
                replacement.setCreatedTime(ORIGINAL.plusDays(1));
                replacement.setUpdatedBy(51L);
                replacement.setDeleted((byte) 1);
                var updated = crud.updateDataById(id, replacement).orElseThrow();
                assertThat(updated.getId()).isEqualTo(id);
                assertThat(replacement.getId()).isEqualTo(first);
                assertThat(updated.getOrderState()).isNull();
                assertThat(updated.getCreatedBy()).isEqualTo(11L);
                assertThat(updated.getCreatedTime()).isEqualTo(ORIGINAL);
                assertThat(updated.getUpdatedBy()).isEqualTo(51L);
                assertThat(updated.getUpdatedTime()).isAfter(ORIGINAL);
                assertThat(updated.getDeleted()).isZero();
                assertThat(crud.updateDataById(-1L, replacement)).isEmpty();
                assertThat(crud.findDataById(first).orElseThrow().getOrderState()).isEqualTo("CANCELLED");
                try (var otherTenant = tenants.open("payment-store-b")) {
                    assertThat(crud.findDataById(id)).isEmpty();
                    assertThat(crud.updateDataById(id, replacement)).isEmpty();
                    assertThat(crud.deleteDataById(id)).isZero();
                }
                assertThat(crud.removeById(id)).isTrue();
                assertThat(crud.deleteDataById(id)).isZero();
                assertThat(crud.findDataById(id)).isEmpty();
                transaction.rollback();
                session.clearCache();
                assertThat(crud.findDataById(id)).isEmpty();
            }

            try (SqlSession transaction = factory.openSession(false); var tenant = tenants.open("payment-store-a")) {
                OrderRepository transactional = new OrderRepository(transaction.getMapper(OrderMapper.class));
                transactional.updateById(order(second, "CLOSED", 71));
                transactional.deleteById(first);
                assertThat(transactional.findById(first)).isEmpty();
                transaction.rollback();
                session.clearCache();
            }
            try (var tenant = tenants.open("payment-store-a")) {
                assertAudit(repository.findById(first).orElseThrow(), "CANCELLED", 41);
                assertAudit(repository.findById(second).orElseThrow(), "CANCELLED", 42);
            }
            try (var tenant = tenants.open("payment-store-b")) {
                assertThat(repository.findById(first)).isEmpty();
                repository.updateById(order(first, "CREATED", 90));
                repository.deleteById(first);
            }
            try (var tenant = tenants.open("payment-store-a")) {
                assertAudit(repository.findById(first).orElseThrow(), "CANCELLED", 41);
                try (var connection = MYSQL.createConnection("");
                     var sql = connection.prepareStatement("UPDATE trade_order SET updated_time = ? WHERE id = ?")) {
                    sql.setObject(1, ORIGINAL);
                    sql.setLong(2, first);
                    assertThat(sql.executeUpdate()).isEqualTo(1);
                }
                repository.deleteById(first);
                assertThat(repository.findById(first)).isEmpty();
                repository.updateById(order(first, "CREATED", 90));
            }
            try (var connection = MYSQL.createConnection("");
                 var sql = connection.prepareStatement("""
                         SELECT deleted, order_state, updated_by, updated_time FROM trade_order WHERE id = ?
                         """)) {
                sql.setLong(1, first);
                try (var row = sql.executeQuery()) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getByte("deleted")).isEqualTo((byte) 1);
                    assertThat(row.getString("order_state")).isEqualTo("CANCELLED");
                    assertThat(row.getLong("updated_by")).isEqualTo(41L);
                    assertThat(row.getObject("updated_time", LocalDateTime.class)).isAfter(ORIGINAL);
                }
            }
        } finally {
            RepositoryRegistry.unregister(Order.class);
            RepositoryRegistry.unregisterQuery(OrderQuery.class);
        }
    }

    private static void assertAudit(Order row, String orderState, long actor) {
        assertThat(row.getOrderState()).isEqualTo(orderState);
        assertThat(row.getCreatedBy()).isEqualTo(11L);
        assertThat(row.getCreatedTime()).isEqualTo(ORIGINAL);
        assertThat(row.getUpdatedBy()).isEqualTo(actor);
        assertThat(row.getUpdatedTime()).isAfter(ORIGINAL);
        assertThat(row.getUpdatedTime().getNano() % 1_000_000).isZero();
    }

    private static Order order(Long id, String orderState, long actor) {
        Order model = new Order();
        model.setId(id);
        model.setOrderNo(UUID.randomUUID().toString());
        model.setOrderState(orderState);
        model.setCreatedBy(Objects.isNull(id) ? 11L : 99L);
        model.setCreatedTime(Objects.isNull(id) ? ORIGINAL : ORIGINAL.plusDays(1));
        model.setUpdatedBy(actor);
        if (Objects.nonNull(id)) {
            model.setUpdatedTime(ORIGINAL);
        }
        return model;
    }

    @Getter
    @Setter
    public static class Order extends AggregateRoot<Long> {
        private Long id;
        private String tenantId;
        private String orderNo;
        private String orderState;
        private long createdBy;
        private LocalDateTime createdTime;
        private long updatedBy;
        private LocalDateTime updatedTime;
        private byte deleted;

        @Override
        public Long id() {
            return id;
        }
    }

    @Getter
    @Setter

    public static class OrderRow extends TenantAwareEntity {

        private Long id;
        private String orderNo;
        private String orderState;

    }

    interface OrderMapper extends MybatisCrudMapper<OrderRow> {
        @Override
        @Insert("""
                INSERT INTO trade_order (tenant_id, order_no, order_state, created_by, created_time, updated_by,
                                         updated_time, deleted)
                VALUES (#{tenantId}, #{orderNo}, #{orderState}, #{createdBy}, #{createdTime}, #{updatedBy},
                        #{updatedTime}, #{deleted})
                """)
        @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
        int insert(OrderRow row);

        @Override
        @Select("SELECT * FROM trade_order WHERE id = #{id} AND deleted = 0")
        OrderRow selectById(java.io.Serializable id);

        @Override
        @Update("""
                UPDATE trade_order SET order_state = #{orderState}, updated_by = #{updatedBy},
                                       updated_time = #{updatedTime}
                WHERE id = #{id} AND deleted = 0
                """)
        int updateById(OrderRow row);

        @Update("""
                UPDATE trade_order SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3)
                WHERE id = #{id} AND deleted = 0
                """)
        int deleteById(java.io.Serializable id);

        @Update("""
                <script>
                UPDATE trade_order SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3)
                WHERE deleted = 0 AND id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
                </script>
                """)
        int softDeleteBatch(@Param("ids") Collection<Long> ids);

        @Select("SELECT * FROM trade_order WHERE deleted = 0 ORDER BY id")
        List<OrderRow> visibleOrders();

        @Select("SELECT COUNT(*) FROM trade_order WHERE deleted = 0")
        long countVisible();
    }

    static final class OrderQuery extends Query<Order> {
    }

    static final class CrudOrders extends BaseRepositoryImpl<OrderMapper, Order, OrderRow, OrderQuery, Long> {
        CrudOrders(OrderMapper mapper) {
            super(mapper);
        }
    }

    static final class OrderRepository
            extends MybatisAggregateRepository<OrderMapper, Order, OrderRow, OrderQuery, Long> {
        OrderRepository(OrderMapper mapper) {
            super(mapper, Order.class, OrderRow.class);
        }
        @Override
        protected List<OrderRow> selectRows(Query<Order> query, long offset, long limit) {
            return baseMapper.visibleOrders();
        }

        @Override
        protected long countRows(Query<Order> query) {
            return baseMapper.countVisible();
        }

        @Override
        protected int deleteRow(Long id) {
            return baseMapper.deleteById(id);
        }

        @Override
        protected int deleteRows(Collection<Long> ids) {
            return baseMapper.softDeleteBatch(ids);
        }
    }
}
