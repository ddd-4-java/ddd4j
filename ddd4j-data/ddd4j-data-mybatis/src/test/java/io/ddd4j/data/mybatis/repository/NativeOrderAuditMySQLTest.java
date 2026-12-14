package io.ddd4j.data.mybatis.repository;

import io.ddd4j.data.mybatis.repository.impl.AbstractMybatisAggregateRepository;
import java.util.NoSuchElementException;
import lombok.val;
import com.google.common.collect.ImmutableList;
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

/**
 * 对真实订单表验证仓储审计和删除行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class NativeOrderAuditMySQLTest {
    /**
     * 验证更新不会改变原有创建时间的基准值。
     */
    private static final LocalDateTime ORIGINAL = LocalDateTime.of(2020, 1, 2, 3, 4, 5, 123_000_000);
    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    private static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");

    /**
     * 单条和批量写入对订单应用相同的审计规则。
     *
     * @throws SQLException 无法访问当前测试数据库时
     */
    @Test
    void orderAuditUsesTheSameRulesForSingleAndBatchWrites() throws SQLException {
        Configuration configuration = new Configuration();
        configuration.setEnvironment(new Environment("trade-audit", new JdbcTransactionFactory(),
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", MYSQL.getJdbcUrl(),
                        MYSQL.getUsername(), MYSQL.getPassword())));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());

        configuration.addMapper(OrderMapper.class);
        Ddd4jTenantContext tenants = new Ddd4jTenantContext();
        org.apache.ibatis.session.SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(configuration);
        try (SqlSession session = factory.openSession(true)) {
            OrderRepository repository = new OrderRepository(session.getMapper(OrderMapper.class));
            Long first;
            Long second;
            try (val tenant = tenants.open("payment-store-a")) {
                first = repository.save(order(null, "CREATED", 0)).id();
                second = repository.saveBatch(ImmutableList.of(order(null, "CREATED", 0))).get(0).id();
                assertThat(first).isNotNull().isNotEqualTo(second);
                Order initial = repository.findById(first).orElseThrow(NoSuchElementException::new);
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
                Order generatedAudit = repository.findById(generated).orElseThrow(NoSuchElementException::new);
                assertThat(generatedAudit.getCreatedBy()).isZero();
                assertThat(generatedAudit.getCreatedTime()).isAfter(ORIGINAL);
                assertThat(generatedAudit.getCreatedTime().getNano() % 1_000_000).isZero();
                assertThat(generatedAudit.getUpdatedTime()).isNull();

                repository.updateById(order(first, "CONFIRMED", 31));
                Order updated = repository.findById(first).orElseThrow(NoSuchElementException::new);
                assertAudit(updated, "CONFIRMED", 31);
                assertThat(repository.updateBatchById(ImmutableList.of(
                        order(first, "CANCELLED", 41), order(second, "CANCELLED", 42)))).isEqualTo(2);
                assertAudit(repository.findById(first).orElseThrow(NoSuchElementException::new), "CANCELLED", 41);
                assertAudit(repository.findById(second).orElseThrow(NoSuchElementException::new), "CANCELLED", 42);
            }

            try (SqlSession transaction = factory.openSession(false); val tenant = tenants.open("payment-store-a")) {
                CrudOrders crud = new CrudOrders(transaction.getMapper(OrderMapper.class));
                OrderRow row = new OrderRow();
                row.setOrderNo("data-crud");
                row.setOrderState("CREATED");
                row.setCreatedTime(ORIGINAL);
                row.setCreatedBy(11L);
                Long id = crud.insertData(row).getId();
                assertThat(crud.getOptById(id)).isPresent();
                assertThat(crud.listByIds(ImmutableList.of(id))).extracting(Order::id).containsExactly(id);
                assertThat(id).isNotNull();
                assertThat(crud.findDataById(id).orElseThrow(NoSuchElementException::new).getOrderState()).isEqualTo("CREATED");

                OrderRow replacement = new OrderRow();
                replacement.setId(first);
                replacement.setOrderNo("data-crud");
                replacement.setCreatedBy(99L);
                replacement.setCreatedTime(ORIGINAL.plusDays(1));
                replacement.setUpdatedBy(51L);
                replacement.setDeleted((byte) 1);
                val updated = crud.updateDataById(id, replacement).orElseThrow(NoSuchElementException::new);
                assertThat(updated.getId()).isEqualTo(id);
                assertThat(replacement.getId()).isEqualTo(first);
                assertThat(updated.getOrderState()).isNull();
                assertThat(updated.getCreatedBy()).isEqualTo(11L);
                assertThat(updated.getCreatedTime()).isEqualTo(ORIGINAL);
                assertThat(updated.getUpdatedBy()).isEqualTo(51L);
                assertThat(updated.getUpdatedTime()).isAfter(ORIGINAL);
                assertThat(updated.getDeleted()).isZero();
                assertThat(crud.updateDataById(-1L, replacement)).isEmpty();
                assertThat(crud.findDataById(first).orElseThrow(NoSuchElementException::new).getOrderState()).isEqualTo("CANCELLED");
                try (val otherTenant = tenants.open("payment-store-b")) {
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

            try (SqlSession transaction = factory.openSession(false); val tenant = tenants.open("payment-store-a")) {
                OrderRepository transactional = new OrderRepository(transaction.getMapper(OrderMapper.class));
                transactional.updateById(order(second, "CLOSED", 71));
                transactional.deleteById(first);
                assertThat(transactional.findById(first)).isEmpty();
                transaction.rollback();
                session.clearCache();
            }
            try (val tenant = tenants.open("payment-store-a")) {
                assertAudit(repository.findById(first).orElseThrow(NoSuchElementException::new), "CANCELLED", 41);
                assertAudit(repository.findById(second).orElseThrow(NoSuchElementException::new), "CANCELLED", 42);
            }
            try (val tenant = tenants.open("payment-store-b")) {
                assertThat(repository.findById(first)).isEmpty();
                repository.updateById(order(first, "CREATED", 90));
                repository.deleteById(first);
            }
            try (val tenant = tenants.open("payment-store-a")) {
                assertAudit(repository.findById(first).orElseThrow(NoSuchElementException::new), "CANCELLED", 41);
                try (val connection = MYSQL.createConnection("");
                     val sql = connection.prepareStatement("UPDATE trade_order SET updated_time = ? WHERE id = ?")) {
                    sql.setObject(1, ORIGINAL);
                    sql.setLong(2, first);
                    assertThat(sql.executeUpdate()).isEqualTo(1);
                }
                repository.deleteById(first);
                assertThat(repository.findById(first)).isEmpty();
                repository.updateById(order(first, "CREATED", 90));
            }
            try (val connection = MYSQL.createConnection("");
                 val sql = connection.prepareStatement("SELECT deleted, order_state, updated_by, updated_time FROM trade_order WHERE id = ?\n")) {
                sql.setLong(1, first);
                try (val row = sql.executeQuery()) {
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

    /**
     * 核对订单状态和审计列与本次操作者是否一致。
     *
     * @param row        待核对的订单记录
     * @param orderState 预期的订单状态
     * @param actor      本次写入的操作者标识
     */
    private static void assertAudit(Order row, String orderState, long actor) {
        assertThat(row.getOrderState()).isEqualTo(orderState);
        assertThat(row.getCreatedBy()).isEqualTo(11L);
        assertThat(row.getCreatedTime()).isEqualTo(ORIGINAL);
        assertThat(row.getUpdatedBy()).isEqualTo(actor);
        assertThat(row.getUpdatedTime()).isAfter(ORIGINAL);
        assertThat(row.getUpdatedTime().getNano() % 1_000_000).isZero();
    }

    /**
     * 构造待写入或更新的测试订单。
     *
     * @param id         当前用例使用的记录标识
     * @param orderState 预期的订单状态
     * @param actor      本次写入的操作者标识
     * @return 指定标识和业务状态的订单
     */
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

    /**
     * 用于检验仓储读写、主键和租户边界的订单聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    public static class Order extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 当前测试记录的租户标识。
         */
        private String tenantId;
        /**
         * 关联业务订单与投影行的订单号。
         */
        private String orderNo;
        /**
         * 用于核对单条和批量写入的订单状态。
         */
        private String orderState;
        /**
         * 初次写入记录的操作者。
         */
        private long createdBy;
        /**
         * 记录首次写入时间。
         */
        private LocalDateTime createdTime;
        /**
         * 最近一次更新记录的操作者。
         */
        private long updatedBy;
        /**
         * 记录最近一次更新时间。
         */
        private LocalDateTime updatedTime;
        /**
         * 控制业务查询可见性的逻辑删除标记。
         */
        private byte deleted;

        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override
        public Long id() {
            return id;
        }
    }

    /**
     * 映射测试订单表，承载仓储读写和审计断言所需的列。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter

    public static class OrderRow extends TenantAwareEntity {

        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 关联业务订单与投影行的订单号。
         */
        private String orderNo;
        /**
         * 用于核对单条和批量写入的订单状态。
         */
        private String orderState;

    }

    /**
     * 使用订单表执行仓储契约所需的映射操作。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface OrderMapper extends MybatisCrudMapper<OrderRow> {
        /**
         * 通过 Mapper 写入订单行及其初始审计信息。
         *
         * @param row 本次读写使用的数据对象
         * @return 实际插入的行数
         */
        @Override
        @Insert("INSERT INTO trade_order (tenant_id, order_no, order_state, created_by, created_time, updated_by,\n                         updated_time, deleted)\nVALUES (#{tenantId}, #{orderNo}, #{orderState}, #{createdBy}, #{createdTime}, #{updatedBy},\n        #{updatedTime}, #{deleted})\n")
        @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
        int insert(OrderRow row);

        /**
         * 按主键执行 Mapper 的单行查询。
         *
         * @param id 要定位的主键
         * @return 符合映射限定条件的行
         */
        @Override
        @Select("SELECT * FROM trade_order WHERE id = #{id} AND deleted = 0")
        OrderRow selectById(java.io.Serializable id);

        /**
         * 由当前 Mapper 按主键更新已存在的业务行。
         *
         * @param row 本次读写使用的数据对象
         * @return 数据库实际更新的行数
         */
        @Override
        @Update("UPDATE trade_order SET order_state = #{orderState}, updated_by = #{updatedBy},\n                       updated_time = #{updatedTime}\nWHERE id = #{id} AND deleted = 0\n")
        int updateById(OrderRow row);

        /**
         * 按主键删除一条测试订单。
         *
         * @param id 当前用例使用的记录标识
         * @return 语句实际影响的行数
         */
        @Update("UPDATE trade_order SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3)\nWHERE id = #{id} AND deleted = 0\n")
        int deleteById(java.io.Serializable id);

        /**
         * 批量标记指定订单为逻辑删除。
         *
         * @param ids 待操作的主键集合
         * @return 实际标记的行数
         */
        @Update("<script>\nUPDATE trade_order SET deleted = 1, updated_time = CURRENT_TIMESTAMP(3)\nWHERE deleted = 0 AND id IN\n<foreach collection=\"ids\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>\n</script>\n")
        int softDeleteBatch(@Param("ids") Collection<Long> ids);

        /**
         * 按主键顺序查询未删除的订单。
         *
         * @return 未被逻辑删除的订单行
         */
        @Select("SELECT * FROM trade_order WHERE deleted = 0 ORDER BY id")
        List<OrderRow> visibleOrders();

        /**
         * 统计未删除的订单。
         *
         * @return 可见记录数
         */
        @Select("SELECT COUNT(*) FROM trade_order WHERE deleted = 0")
        long countVisible();
    }

    /**
     * 为订单列表、批量写入和租户隔离场景提供查询条件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderQuery extends Query<Order> {
    }

    /**
     * 使用通用行级读写方法访问订单的测试仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class CrudOrders extends BaseRepositoryImpl<OrderMapper, Order, OrderRow, OrderQuery, Long> {
        /**
         * 绑定用于验证通用订单读写的 Mapper。
         *
         * @param mapper 测试所用的订单 Mapper
         */
        CrudOrders(OrderMapper mapper) {
            super(mapper);
        }
    }

    /**
     * 将订单聚合读写委托给当前框架的订单 Mapper。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class OrderRepository
            extends AbstractMybatisAggregateRepository<OrderMapper, Order, OrderRow, OrderQuery, Long> {
        /**
         * 将订单操作委托给测试会话中的 Mapper。
         *
         * @param mapper 测试所用的订单 Mapper
         */
        OrderRepository(OrderMapper mapper) {
            super(mapper, Order.class, OrderRow.class);
        }
        /**
         * 通过订单 Mapper 读取可见记录以验证仓储复用。
         *
         * @param query  当前操作的查询条件
         * @param offset 通用查询接口传入的偏移量，当前测试 Mapper 读取全部可见行
         * @param limit  通用查询接口传入的条数限制，当前测试 Mapper 不分页
         * @return 已排除逻辑删除记录的订单行
         */
        @Override
        protected List<OrderRow> selectRows(Query<Order> query, long offset, long limit) {
            return baseMapper.visibleOrders();
        }

        /**
         * 复用订单 Mapper 的可见性计数。
         *
         * @param query 当前操作的查询条件
         * @return 未删除的订单总数
         */
        @Override
        protected long countRows(Query<Order> query) {
            return baseMapper.countVisible();
        }

        /**
         * 按主键删除可见记录。
         *
         * @param id 要定位的主键
         * @return 实际影响的行数
         */
        @Override
        protected int deleteRow(Long id) {
            return baseMapper.deleteById(id);
        }

        /**
         * 通过订单 Mapper 批量执行逻辑删除。
         *
         * @param ids 待处理的主键集合
         * @return 实际标记删除的订单数
         */
        @Override
        protected int deleteRows(Collection<Long> ids) {
            return baseMapper.softDeleteBatch(ids);
        }
    }
}
