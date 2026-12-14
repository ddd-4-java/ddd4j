package io.ddd4j.data.panache;

import java.util.NoSuchElementException;
import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.annotation.orm.DomainField;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.panache.entity.TenantAwareEntity;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import io.ddd4j.kit.lang.MappingKit;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import javax.transaction.UserTransaction;
import java.util.function.Supplier;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import io.quarkus.test.junit.QuarkusTest;
import javax.enterprise.context.ApplicationScoped;
import javax.inject.Inject;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 在 Quarkus 中验证 Panache 订单仓储的事务、审计、租户隔离及批量查询。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
@QuarkusTestResource(value = OrderPanacheTest.OrderSchema.class, restrictToAnnotatedClass = true)
class OrderPanacheTest {
    /**
     * 核对更新未覆盖创建时间的固定基准。
     */
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 0, 0);

    /**
     * Panache 用于访问订单表的行仓储。
     */
    @Inject
    OrderRows rows;

    /**
     * 条件更新仅修改可见行并保留未提供的字段。
     */
    @Test
    void conditionalUpdatePatchesOnlyVisibleRowsAndPreservesUnspecifiedFields() {
        inTransaction(() -> {
            val manager = workRows.getEntityManager();
            val a = BaseRepositoryImpl.bind(Configs.class, workRows, "patch-a");
            val b = BaseRepositoryImpl.bind(Configs.class, workRows, "patch-b");
            val first = a.save(record("first", "CREATED", 7L));
            val second = a.save(record("second", "CREATED", 7L));
            val retired = a.save(record("retired", "CREATED", 7L));
            val unrelated = a.save(record("other", "CREATED", 8L));
            val foreign = b.save(record("foreign", "CREATED", 7L));
            assertThat(a.removeById(retired.id())).isTrue();

            Work changes = new Work();
            changes.setId(unrelated.id());
            changes.setState("CONFIRMED");
            ConfigQuery filter = new ConfigQuery();
            filter.eq(Work::getAppointmentId, 7L).size(1);
            assertThat(a.withRepository(() -> changes.update(filter))).isTrue();
            manager.flush();
            manager.clear();

            assertThat(a.getById(first.id()).getConfigCode()).isEqualTo("first");
            assertThat(a.getById(first.id()).getAppointmentId()).isEqualTo(7L);
            assertThat(a.getById(first.id()).getState()).isEqualTo("CONFIRMED");
            assertThat(a.getById(second.id()).getState()).isEqualTo("CONFIRMED");
            assertThat(a.findDataById(first.id()).orElseThrow(NoSuchElementException::new).getUpdatedTime()).isNotNull();
            assertThat(manager.find(WorkRow.class, retired.id()).getState()).isEqualTo("CREATED");
            assertThat(a.getById(unrelated.id()).getState()).isEqualTo("CREATED");
            assertThat(b.getById(foreign.id()).getState()).isEqualTo("CREATED");
            assertThat(a.update(changes, new ConfigQuery().eq(Work::getId, foreign.id()))).isFalse();
            assertThatThrownBy(() -> a.update(changes, new ConfigQuery())).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> a.update(new Work(), filter)).isInstanceOf(IllegalArgumentException.class);
        });
    }

    /**
     * 其他租户无法迁移受管实体或恢复已删除的记录。
     */
    @Test
    void managedEntityCannotBeMovedOrRevivedByAnotherTenant() {
        inTransaction(() -> {
            val manager = workRows.getEntityManager();
            val a = BaseRepositoryImpl.bind(Configs.class, workRows, "reinsert-a");
            val b = BaseRepositoryImpl.bind(Configs.class, workRows, "reinsert-b");
            val original = b.save(record("managed-row", "CREATED", null));
            val managed = b.findDataById(original.id()).orElseThrow(NoSuchElementException::new);
            assertThat(manager.contains(managed)).isTrue();
            assertThat(b.removeById(original.id())).isTrue();

            assertThatThrownBy(() -> a.insertData(managed)).isInstanceOf(IllegalArgumentException.class);
            assertThat(managed.getTenantId()).isEqualTo("reinsert-b");
            assertThat(managed.getDeleted()).isEqualTo((byte) 1);
            manager.flush();
            manager.clear();
            val stored = manager.find(WorkRow.class, original.id());
            assertThat(stored.getTenantId()).isEqualTo("reinsert-b");
            assertThat(stored.getDeleted()).isEqualTo((byte) 1);
            assertThat(a.findDataById(original.id())).isEmpty();
            assertThat(b.findDataById(original.id())).isEmpty();
        });
    }

    /**
     * 空仓储支持按配置编码更新，技师分页可按需补全预约。
     */
    @Test
    void emptyConfigRepositoryAndOptionalTechnicianPageFill() {
        inTransaction(() -> {
            RepositoryRegistry.registerDefaultQuery(Work.class, ConfigQuery.class);
            val configs = BaseRepositoryImpl.bind(Configs.class, workRows, "work-a");
            val other = BaseRepositoryImpl.bind(Configs.class, workRows, "work-b");
            assertThat(MappingKit.<String, Class<?>>get("MODEL_NAME", "work")).isEqualTo(Work.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Work.class)).isEqualTo(ConfigQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", ConfigQuery.class)).isEqualTo(Work.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", Work.class)).isEqualTo(WorkRow.class);
            assertThatThrownBy(() -> RepositoryRegistry.repository(Work.class)).isInstanceOf(BizRuntimeException.class);
            assertThat(configs.withRepository(() -> {
                assertThat(RepositoryRegistry.repositoryForQuery(ConfigQuery.class)).isSameAs(configs);
                assertThat(other.withRepository(() -> RepositoryRegistry.repository(Work.class))).isSameAs(other);
                return RepositoryRegistry.repository(Work.class);
            })).isSameAs(configs);
            assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(ConfigQuery.class)).isInstanceOf(BizRuntimeException.class);
            val technicians = BaseRepositoryImpl.bind(Technicians.class, workRows, "work-a");
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Work.class)).isEqualTo(ConfigQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", TechnicianQuery.class)).isEqualTo(Work.class);
            verifyWorkQueries(configs, other, technicians);
        });
    }

    /**
     * Panache 用于工单查询和预约填充的行仓储。
     */
    @Inject
    WorkRows workRows;

    /**
     * 供 Panache 工单仓储访问持久化行的原生接口。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @ApplicationScoped
    public static class WorkRows implements PanacheRepositoryBase<WorkRow, Long> {
    }

    /**
     * 验证按配置编码更新和按页批量补充技师预约的边界。
     *
     * @param configs     当前租户的配置仓储
     * @param other       对照租户的配置仓储
     * @param technicians 支持分页及预约填充的技师仓储
     */
    private void verifyWorkQueries(Configs configs, Configs other, Technicians technicians) {
        configs.save(record("other-config", "CREATED", null));
        val foreign = other.save(record("dispatch", "CREATED", null));
        val saved = configs.save(record("dispatch", "CREATED", null));
        ConfigQuery key = new ConfigQuery();
        key.configCode = "dispatch";
        configs.withRepository(() -> {
            val match = key.first();
            assertThat(match.id()).isEqualTo(saved.id());
            match.setState("CONFIRMED");
            return match.update();
        });
        assertThat(configs.getById(saved.id()).getState()).isEqualTo("CONFIRMED");
        assertThat(configs.getById(foreign.id())).isNull();
        assertThat(other.updateById(saved)).isNull();
        assertThat(other.removeById(saved.id())).isFalse();

        CodeSuffixQuery suffix = new CodeSuffixQuery();
        suffix.referenceLikeLeft = "patch";
        assertThat(configs.findList(suffix)).extracting(Work::id).containsExactly(saved.id());
        ConfigQuery prefix = new ConfigQuery();
        prefix.likeRight(Work::getReference, "other-");
        assertThat(configs.findList(prefix)).extracting(Work::getConfigCode).containsExactly("other-config");
        assertThat(other.getById(foreign.id()).getState()).isEqualTo("CREATED");

        val appointment = configs.save(record("appointment-a", "CREATED", null));
        for (int i = 0; i < 4; i++) {
            configs.save(record("technician-" + i, "CANCELLED", appointment.id()));
        }
        val retired = configs.save(record("retired", "CANCELLED", appointment.id()));
        assertThat(configs.removeById(retired.id())).isTrue();
        other.save(record("foreign-technician", "CANCELLED", appointment.id()));

        TechnicianQuery grouped = new TechnicianQuery();
        grouped.includeAppointment = true;
        grouped.current(2).size(1)
                .in(Work::getState, ImmutableList.of("CANCELLED", "CREATED"))
                .selectAs(Work::getState, "orderState")
                .selectCount("total")
                .selectCount(Work::getAppointmentId, "assigned")
                .selectSum(Work::getAppointmentId, "sumIds")
                .groupBy(Work::getState)
                .orderByAsc(Work::getState);
        val summary = technicians.withRepository(grouped::maps);
        assertThat(summary).hasSize(2);
        assertThat(summary.get(0)).containsEntry("orderState", "CANCELLED")
                .containsEntry("total", 4L).containsEntry("assigned", 4L)
                .containsEntry("sumIds", appointment.id() * 4L);
        assertThat(summary.get(1)).containsEntry("orderState", "CREATED")
                .containsEntry("total", 2L).containsEntry("assigned", 0L);
        assertThat(grouped.batches).isEmpty();
        assertThatThrownBy(() -> technicians.findList(grouped)).isInstanceOf(IllegalArgumentException.class);
        ConfigQuery totals = new ConfigQuery();
        totals.likeRight(Work::getReference, "technician-").selectSum(Work::getAppointmentId, "total");
        assertThat(configs.withRepository(totals::map)).containsEntry("total", appointment.id() * 4L);

        TechnicianQuery newest = new TechnicianQuery();
        newest.state = "CANCELLED";
        assertThat(technicians.findFirst(newest).orElseThrow(NoSuchElementException::new).getConfigCode()).isEqualTo("technician-3");
        assertThat(newest.hasOrderBy()).isFalse();
        newest.ors("configCode", "technician-1", "configCodeIn",
                ImmutableList.of("other-config", "retired", "foreign-technician", "technician-3"));
        assertThat(technicians.page(newest).getTotal()).isEqualTo(2);
        assertThat(technicians.findList(newest)).extracting(Work::getConfigCode)
                .containsExactly("technician-3", "technician-1");
        TechnicianQuery query = new TechnicianQuery();
        query.state = "CANCELLED";
        query.setCurrent(2);
        query.setSize(2);
        query.orderByAsc(Work::getState);
        val plain = technicians.withRepository(query::page);
        assertThat(plain.getTotal()).isEqualTo(4);
        assertThat(query.batches).isEmpty();
        TechnicianQuery flagged = new TechnicianQuery();
        flagged.state = "CANCELLED";
        flagged.includeAppointment = true;
        assertThat(technicians.findFirst(flagged).orElseThrow(NoSuchElementException::new).getAppointmentName()).isEqualTo("appointment-a");
        flagged.state = "MISSING";
        assertThat(technicians.findList(flagged)).isEmpty();
        assertThat(flagged.batches).containsExactly(ImmutableList.of("technician-3"));
        assertThat(plain.getRecords()).extracting(Work::getAppointmentName).containsOnlyNulls();
        query.fills("appointment");
        val filled = technicians.withRepository(query::page);
        assertThat(filled.getRecords()).extracting(Work::getConfigCode)
                .containsExactly("technician-2", "technician-3");
        assertThat(query.batches).containsExactly(ImmutableList.of("technician-2", "technician-3"));
        assertThat(filled.getRecords()).extracting(Work::getAppointmentName).containsOnly("appointment-a");
    }

    /**
     * 构造用于查询和关联填充的工单数据。
     *
     * @param code          工单业务编码
     * @param state         预设的业务状态
     * @param appointmentId 可选的预约标识
     * @return 具有指定业务编码与预约关联的记录
     */
    private static Work record(String code, String state, Long appointmentId) {
        Work work = new Work();
        work.configCode = code;
        work.state = state;
        work.appointmentId = appointmentId;
        return work;
    }

    /**
     * 按配置编码访问工单配置的单表仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Configs extends BaseRepositoryImpl<Work, WorkRow, ConfigQuery, Long> {
    }

    /**
     * 分页查询技师并按请求批量补充预约信息的仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Technicians extends BaseRepositoryImpl<Work, WorkRow, TechnicianQuery, Long> {
        /**
         * 按查询要求为当前页的技师批量补充预约。
         *
         * @param query 当前操作的查询条件
         * @param page  当前页的技师列表
         */
        @Override
        public void fill(Query<Work> query, List<Work> page) {
            if (query instanceof TechnicianQuery && ((TechnicianQuery) query).shouldFill()) {
                TechnicianQuery requested = (TechnicianQuery) query;
                requested.batches.add(page.stream().map(Work::getConfigCode).collect(Collectors.toList()));
                AppointmentQuery filter = new AppointmentQuery();
                filter.idIn = page.stream().map(Work::getAppointmentId).distinct().collect(Collectors.toList());
                Map<Long, Work> appointments = findList(filter).stream()
                        .collect(Collectors.toMap(Work::id, Function.identity()));
                page.forEach(tech -> tech.setAppointmentName(appointments.get(tech.appointmentId).configCode));
            }
        }
    }

    /**
     * 根据配置编码筛选工单配置。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class ConfigQuery extends Query<Work> {
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
    }

    /**
     * 按业务引用的后缀匹配工单记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class CodeSuffixQuery extends Query<Work> {
        /**
         * 用于验证按业务引用后缀匹配的搜索值。
         */
        private String referenceLikeLeft;
    }

    /**
     * 控制技师列表的筛选、分页及预约关联加载。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class TechnicianQuery extends Query<Work> {
        /**
         * 技师列表限定的业务状态。
         */
        private String state;
        /**
         * 本次查询是否需要补充预约信息。
         */
        private boolean includeAppointment;
        /**
         * 每次关联填充所接收的标识集合。
         */
        private final transient List<List<String>> batches = new ArrayList<>();

        /**
         * 判断当前查询是否需要加载关联数据。
         *
         * @return 需要执行关联填充时为 {@code true}
         */
        @Override
        public boolean shouldFill() {
            return includeAppointment || super.shouldFill();
        }
    }

    /**
     * 按技师标识筛选待批量加载的预约记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class AppointmentQuery extends Query<Work> {
        /**
         * 查询中允许命中的标识集合。
         */
        private List<Long> idIn;
    }

    /**
     * 用于工单配置和技师关联查询的业务模型。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    public static class Work extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
        /**
         * 当前业务状态。
         */
        private String state;
        /**
         * 当前业务行关联的预约标识。
         */
        private Long appointmentId;
        /**
         * 填充后可供业务读取的预约名称。
         */
        private String appointmentName;
        /**
         * 供后缀匹配查询使用的业务引用。
         */
        @DomainField(column = "order_no")
        private String reference;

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
     * 供工单查询与更新使用的持久化字段映射。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    @Entity(name = "PanacheWorkQueryRow")
    @Table(name = "trade_order")
    @OrderBy("order_no_desc")
    public static class WorkRow extends TenantAwareEntity {
        /**
         * 当前测试记录的标识。
         */
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        /**
         * 工单配置的业务编码。
         */
        @Column(name = "order_no")
        private String configCode;
        /**
         * 当前业务状态。
         */
        @Column(name = "order_state")
        private String state;
        /**
         * 当前业务行关联的预约标识。
         */
        @Column(name = "shop_id")
        private Long appointmentId;
    }

    /**
     * 仅提供构造器的仓储子类可直接操作聚合和数据对象。
     */
    @Test
    void constructorOnlySubclassSupportsAggregateAndDataCrud() {
        SimpleOrders orders = new SimpleOrders(rows, "panache-simple");
        long id = inTransaction(() -> {
            SimpleOrder aggregate = new SimpleOrder();
            aggregate.setOrderNo("simple");
            aggregate.setState("CREATED");
            return orders.saveOrUpdate(aggregate).id();
        });
        inTransaction(() -> {
            OrderRow next = new OrderRow();
            next.id = -1L;
            next.orderNo = "simple";
            next.state = null;
            next.setCreatedTime(CREATED);
            next.setCreatedBy(99L);
            next.setUpdatedBy(72L);
            next.setTenantId("other");
            next.setDeleted((byte) 1);
            assertThat(new SimpleOrders(rows, "other").updateDataById(id, next)).isEmpty();
            OrderRow updated = orders.updateDataById(id, next).orElseThrow(NoSuchElementException::new);
            assertThat(updated.id).isEqualTo(id);
            assertThat(updated.getTenantId()).isEqualTo("panache-simple");
            assertThat(updated.getCreatedBy()).isZero();
            assertThat(updated.getCreatedTime()).isAfter(CREATED);
            assertThat(updated.getUpdatedBy()).isEqualTo(72);
            assertThat(updated.getUpdatedTime()).isNotNull();
            assertThat(updated.getDeleted()).isZero();
            assertThat(updated.state).isNull();
            OrderRow second = new OrderRow();
            second.orderNo = "simple-second";
            second.setDeleted((byte) 1);
            second.setTenantId("other");
            long secondId = orders.insertData(second).id;
            assertThat(orders.findByIds(ImmutableList.of(secondId, id, secondId))).extracting(SimpleOrder::id)
                    .containsExactly(secondId, id);
            assertThat(orders.deleteByIds(ImmutableList.of(id, secondId, id))).isEqualTo(2);
            assertThat(orders.findDataById(id)).isEmpty();
            assertThat(orders.updateDataById(id, next)).isEmpty();
        });
    }

    /**
     * 订单审计、租户隔离和事务边界遵循共用契约。
     */
    @Test
    void sharesOrderAuditTenantAndTransactionSemantics() {
        Orders a = new Orders(rows, "tenant-a");
        Orders b = new Orders(rows, "tenant-b");
        long first = inTransaction(() -> a.save(new Order(null, "one", "CREATED", 0)).id());
        long second = inTransaction(() ->
                a.saveBatch(ImmutableList.of(new Order(null, "two", "CREATED", 0))).get(0).id());
        inTransaction(() -> {
            OrderRow created = rows.findById(first);
            assertThat(created.getCreatedBy()).isEqualTo(11L);
            assertThat(created.getCreatedTime()).isEqualTo(CREATED);
            assertThat(created.getUpdatedBy()).isZero();
            assertThat(created.getUpdatedTime()).isNull();
            assertThat(created.getDeleted()).isZero();
            assertThat(created.getTenantId()).isEqualTo("tenant-a");
            a.updateById(new Order(first, "one", "CONFIRMED", 31));
            assertThat(a.updateBatchById(ImmutableList.of(new Order(first, "one", "CANCELLED", 41),
                    new Order(second, "two", "CANCELLED", 42)))).isEqualTo(2);
        });
        inTransaction(() -> {
            assertThat(b.findById(first)).isEmpty();
            assertThat(b.updateBatchById(ImmutableList.of(new Order(first, "one", "CREATED", 98)))).isZero();
            b.deleteById(first);
        });
        assertThatThrownBy(() -> inTransaction(() -> {
            a.updateById(new Order(second, "two", "CLOSED", 90));
            a.deleteById(first);
            throw new IllegalStateException("rollback");
        })).hasMessageContaining("rollback");
        inTransaction(() -> {
            assertThat(a.findById(second).orElseThrow(NoSuchElementException::new).state).isEqualTo("CANCELLED");
            assertThat(a.findById(first).orElseThrow(NoSuchElementException::new).actor).isEqualTo(41);
            assertThat(rows.findById(first).getCreatedTime()).isEqualTo(CREATED);
            assertThat(rows.findById(first).getUpdatedTime()).isAfter(CREATED);
            a.deleteById(first);
        });
        inTransaction(() -> {
            assertThat(a.findById(first)).isEmpty();
            assertThat(rows.findById(first).getDeleted()).isEqualTo((byte) 1);
        });
    }

    /**
     * 管理 Quarkus 订单测试所用数据库的启动、表结构和释放。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class OrderSchema implements QuarkusTestResourceLifecycleManager {
        /**
         * 测试连接实际使用的 MySQL 容器。
         */
        private final MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4")
                .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");

        /**
         * 启动订单测试数据库并提供 Quarkus 数据源配置。
         *
         * @return 覆盖测试数据源的属性
         */
        @Override
        public Map<String, String> start() {
            mysql.start();
            return ImmutableMap.of("quarkus.datasource.jdbc.url", mysql.getJdbcUrl(),
                    "quarkus.datasource.username", mysql.getUsername(),
                    "quarkus.datasource.password", mysql.getPassword());
        }

        /**
         * 停止当前订单用例持有的数据库容器。
         */
        @Override
        public void stop() {
            mysql.stop();
        }
    }

    /**
     * 映射测试订单表，承载仓储读写和审计断言所需的列。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Entity(name = "PanacheAuditOrderRow")
    @Table(name = "trade_order")
    public static class OrderRow extends TenantAwareEntity {
        /**
         * 当前测试记录的标识。
         */
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        public Long id;

        /**
         * 关联业务订单与投影行的订单号。
         */
        @Column(name = "order_no")
        public String orderNo;

        /**
         * 当前业务状态。
         */
        @Column(name = "order_state")
        public String state;
    }

    /**
     * 供订单仓储调用的 Panache 原生行级操作。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @ApplicationScoped
    public static class OrderRows implements PanacheRepositoryBase<OrderRow, Long> {
    }

    /**
     * 用于检验仓储读写、主键和租户边界的订单聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Order extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private final Long id;
        /**
         * 订单业务编号。
         */
        private final String number;
        /**
         * 当前业务状态。
         */
        private final String state;
        /**
         * 本次订单写入的操作者。
         */
        private final long actor;

        /**
         * 指定订单的标识、业务编号、初始状态和操作者。
         *
         * @param id     当前用例使用的记录标识
         * @param number 订单业务编号
         * @param state  预设的业务状态
         * @param actor  本次写入的操作者标识
         */
        Order(Long id, String number, String state, long actor) {
            this.id = id;
            this.number = number;
            this.state = state;
            this.actor = actor;
        }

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
     * 采用默认字段映射的单表订单聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    static final class SimpleOrder extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 关联业务订单与投影行的订单号。
         */
        private String orderNo;
        /**
         * 当前业务状态。
         */
        private String state;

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
     * 只声明泛型的订单仓储，用于验证父类提供的默认读写能力。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class SimpleOrders extends BaseRepositoryImpl<SimpleOrder, OrderRow, Query<SimpleOrder>, Long> {
        /**
         * 仅向父类提供订单仓储所需的持久化资源。
         *
         * @param rows     由测试宿主提供的订单行仓储
         * @param tenantId 订单所属的租户
         */
        SimpleOrders(OrderRows rows, String tenantId) {
            super(rows, "id", tenantId, SimpleOrder.class, OrderRow.class);
        }
    }

    /**
     * 验证订单聚合与持久化行之间映射和 CRUD 契约的仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Orders extends BaseRepositoryImpl<Order, OrderRow, Query<Order>, Long> {
        /**
         * 绑定当前租户的订单读写资源。
         *
         * @param rows     由测试宿主提供的订单行仓储
         * @param tenantId 订单所属的租户
         */
        Orders(OrderRows rows, String tenantId) {
            super(rows, "id", tenantId, Order.class, OrderRow.class);
        }

        /**
         * 复制聚合的业务属性以供仓储写入。
         *
         * @param order 提供本次业务属性的订单
         * @return 供当前仓储写入的行对象
         */
        @Override
        public OrderRow toPersistenceObject(Order order) {
            OrderRow row = new OrderRow();
            row.orderNo = order.number;
            row.state = order.state;
            row.setCreatedBy(Objects.isNull(order.id()) ? 11L : 99L);
            row.setUpdatedBy(order.actor);
            row.setCreatedTime(CREATED);
            return row;
        }

        /**
         * 将持久化行恢复为业务聚合。
         *
         * @param row 本次读写使用的数据对象
         * @return 承载该行数据的聚合
         */
        @Override
        public Order toModel(OrderRow row) {
            return new Order(row.id, row.orderNo, row.state, row.getUpdatedBy());
        }
    }

    @Inject
    UserTransaction transaction;

    private void inTransaction(Runnable operation) {
        inTransaction(() -> {
            operation.run();
            return null;
        });
    }

    private <T> T inTransaction(Supplier<T> operation) {
        try {
            transaction.begin();
            T result;
            try {
                result = operation.get();
            } catch (RuntimeException | Error failure) {
                transaction.rollback();
                throw failure;
            }
            transaction.commit();
            return result;
        } catch (RuntimeException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }
}
