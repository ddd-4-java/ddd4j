package io.ddd4j.data.jpa;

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
import io.ddd4j.data.jpa.entity.AuditEntityBase;
import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import io.ddd4j.kit.lang.MappingKit;
import javax.persistence.Column;
import javax.persistence.Entity;
import javax.persistence.EntityManager;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.TransactionRequiredException;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 在 MySQL 验证 JPA 订单仓储的审计填充、租户隔离、条件更新和关联查询。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class JpaOrderAuditMySQLTest {
    /**
     * 核对更新未覆盖创建时间的固定基准。
     */
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 0, 0);
    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");

    /**
     * 条件更新仅修改可见行并保留未提供的字段。
     */
    @Test
    void conditionalUpdatePatchesOnlyVisibleRowsAndPreservesUnspecifiedFields() {
        val factory = orderSessionFactory();
        try {
            val manager = factory.createEntityManager();
            try {
                manager.getTransaction().begin();
                val a = BaseRepositoryImpl.bind(Configs.class, manager, "patch-a");
                val b = BaseRepositoryImpl.bind(Configs.class, manager, "patch-b");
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
                manager.getTransaction().rollback();
            } finally {
                manager.close();
            }
        } finally {
            factory.close();
        }
    }

    /**
     * 其他租户无法迁移受管实体或恢复已删除的记录。
     */
    @Test
    void managedEntityCannotBeMovedOrRevivedByAnotherTenant() {
        val factory = orderSessionFactory();
        try {
            val manager = factory.createEntityManager();
            try {
                manager.getTransaction().begin();
                val a = BaseRepositoryImpl.bind(Configs.class, manager, "reinsert-a");
                val b = BaseRepositoryImpl.bind(Configs.class, manager, "reinsert-b");
                val original = b.save(record("managed-row", "CREATED", null));
                val managed = b.findDataById(original.id()).orElseThrow(NoSuchElementException::new);
                assertThat(manager.contains(managed)).isTrue();
                assertThat(b.removeById(original.id())).isTrue();

                assertThatThrownBy(() -> a.insertData(managed)).isInstanceOf(IllegalArgumentException.class);
                assertThat(managed.getOrganization()).isEqualTo("reinsert-b");
                assertThat(managed.getDeleted()).isEqualTo((byte) 1);
                manager.flush();
                manager.clear();
                val stored = manager.find(WorkRow.class, original.id());
                assertThat(stored.getOrganization()).isEqualTo("reinsert-b");
                assertThat(stored.getDeleted()).isEqualTo((byte) 1);
                assertThat(a.findDataById(original.id())).isEmpty();
                assertThat(b.findDataById(original.id())).isEmpty();
                manager.getTransaction().rollback();
            } finally {
                manager.close();
            }
        } finally {
            factory.close();
        }
    }

    /**
     * 空仓储支持按配置编码更新，技师分页可按需补全预约。
     */
    @Test
    void emptyConfigRepositoryAndOptionalTechnicianPageFill() {
        val factory = orderSessionFactory();
        try {
            val manager = factory.createEntityManager();
            try {
                manager.getTransaction().begin();
                RepositoryRegistry.registerDefaultQuery(Work.class, ConfigQuery.class);
                val configs = BaseRepositoryImpl.bind(Configs.class, manager, "work-a");
                val other = BaseRepositoryImpl.bind(Configs.class, manager, "work-b");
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
                val technicians = BaseRepositoryImpl.bind(Technicians.class, manager, "work-a");
                assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Work.class)).isEqualTo(ConfigQuery.class);
                assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", TechnicianQuery.class)).isEqualTo(Work.class);
                verifyWorkQueries(configs, other, technicians);
                manager.getTransaction().rollback();
            } finally {
                manager.close();
            }
        } finally {
            factory.close();
        }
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
        val projection = configs.withRepository(key::maps);
        assertThat(projection).containsExactly(ImmutableMap.of("id", saved.id(), "tenantId", "work-a"));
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
    @Entity(name = "JpaWorkQueryRow")
    @Table(name = "trade_order")
    @OrderBy("order_no_desc")
    public static class WorkRow extends AuditEntityBase {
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
        /**
         * 持久化行所属的组织。
         */
        @Column(name = "tenant_id", updatable = false)
        private String organization;
    }

    /**
     * 订单仓储落实审计、租户隔离、逻辑删除与事务回滚。
     */
    @Test
    void businessRepositoryAppliesOrderAuditTenantDeleteAndRollback() {
        val factory = orderSessionFactory();
        try {
            val manager = factory.createEntityManager();
            try {
                Orders a = new Orders(manager, "tenant-a");
                Orders b = new Orders(manager, "tenant-b");
                manager.getTransaction().begin();
                long first = a.save(new Order(null, "one", "CREATED", 0)).id();
                long second = a.saveBatch(ImmutableList.of(new Order(null, "two", "CREATED", 0))).get(0).id();
                val initial = a.activeRow(first).orElseThrow(NoSuchElementException::new);
                assertThat(initial.getCreatedBy()).isEqualTo(11);
                assertThat(initial.getCreatedTime()).isEqualTo(CREATED);
                assertThat(initial.getUpdatedBy()).isZero();
                assertThat(initial.getUpdatedTime()).isNull();
                assertThat(initial.getDeleted()).isZero();
                a.updateById(new Order(first, "one", "CONFIRMED", 31));
                assertThat(a.updateBatchById(ImmutableList.of(new Order(first, "one", "CANCELLED", 41),
                        new Order(second, "two", "CANCELLED", 42)))).isEqualTo(2);
                manager.getTransaction().commit();

                manager.getTransaction().begin();
                assertThat(b.findById(first)).isEmpty();
                assertThat(b.updateBatchById(ImmutableList.of(new Order(first, "one", "CREATED", 90)))).isZero();
                b.deleteById(first);
                manager.getTransaction().commit();
                manager.clear();

                manager.getTransaction().begin();
                a.updateById(new Order(second, "two", "CLOSED", 98));
                a.deleteById(first);
                assertThat(a.findById(first)).isEmpty();
                manager.getTransaction().rollback();
                manager.clear();

                manager.getTransaction().begin();
                assertThat(a.findById(first).orElseThrow(NoSuchElementException::new).actor).isEqualTo(41);
                assertThat(a.findById(second).orElseThrow(NoSuchElementException::new).state).isEqualTo("CANCELLED");
                val active = a.activeRow(first).orElseThrow(NoSuchElementException::new);
                assertThat(active.getCreatedTime()).isEqualTo(CREATED);
                assertThat(active.getUpdatedTime()).isAfter(CREATED);
                a.deleteById(first);
                assertThat(a.findById(first)).isEmpty();
                manager.getTransaction().commit();
                manager.clear();
                assertThat(manager.find(OrderRow.class, first).getDeleted()).isEqualTo((byte) 1);
            } finally {
                manager.close();
            }
        } finally {
            factory.close();
            RepositoryRegistry.unregister(Order.class);
        }
    }

    /**
     * 只声明构造器的仓储同时支持聚合和数据对象读写。
     */
    @Test
    void constructorOnlyRepositorySupportsAggregateAndDataCrud() {
        val factory = orderSessionFactory();
        try {
            val manager = factory.createEntityManager();
            try {
                SimpleOrders repository = new SimpleOrders(manager);
                manager.getTransaction().begin();
                SimpleOrder model = new SimpleOrder();
                model.setTenant("simple-tenant");
                model.setNumber("simple-aggregate");
                model.setState("CREATED");
                long aggregateId = repository.save(model).id();

                OrderRow row = new OrderRow();
                row.setTenant("simple-tenant");
                row.setNumber("simple-data");
                row.setState("CREATED");
                row.setAuditOnInsert(11, CREATED);
                long dataId = repository.insertData(row).getId();
                manager.getTransaction().commit();
                manager.clear();

                manager.getTransaction().begin();
                assertThat(repository.getById(aggregateId).getState()).isEqualTo("CREATED");
                assertThat(repository.findDataById(dataId).orElseThrow(NoSuchElementException::new).getNumber()).isEqualTo("simple-data");
                OrderRow change = new OrderRow();
                change.setId(aggregateId);
                change.setTenant("other-tenant");
                change.setNumber("simple-data");
                change.setAuditOnInsert(99, CREATED.plusDays(1));
                change.softDelete();
                val updated = repository.updateDataById(dataId, change).orElseThrow(NoSuchElementException::new);
                assertThat(updated.getId()).isEqualTo(dataId);
                assertThat(updated.getTenant()).isEqualTo("simple-tenant");
                assertThat(updated.getDeleted()).isZero();
                assertThat(updated.getState()).isNull();
                assertThat(repository.updateDataById(-1L, change)).isEmpty();
                SimpleOrder absent = new SimpleOrder();
                absent.setId(-1L);
                assertThat(repository.updateById(absent)).isNull();
                assertThat(repository.updateBatchById(ImmutableList.of(absent))).isZero();
                assertThat(repository.listByIds(ImmutableList.of(dataId))).extracting(SimpleOrder::id).containsExactly(dataId);
                assertThat(repository.list()).extracting(SimpleOrder::id).contains(aggregateId, dataId);
                manager.getTransaction().commit();
                manager.clear();

                val stored = repository.findDataById(dataId).orElseThrow(NoSuchElementException::new);
                assertThat(stored.getState()).isNull();
                assertThat(stored.getCreatedBy()).isEqualTo(11);
                assertThat(stored.getCreatedTime()).isEqualTo(CREATED);
                assertThat(stored.getUpdatedTime()).isAfter(CREATED);
                assertThatThrownBy(() -> repository.updateDataById(dataId, change))
                        .isInstanceOf(TransactionRequiredException.class);

                manager.getTransaction().begin();
                assertThat(repository.deleteDataById(dataId)).isEqualTo(1);
                assertThat(repository.deleteDataById(dataId)).isZero();
                manager.getTransaction().rollback();
                manager.clear();
                assertThat(repository.findDataById(dataId)).isPresent();

                manager.getTransaction().begin();
                repository.deleteById(dataId);
                manager.getTransaction().commit();
                manager.clear();
                assertThat(repository.findDataById(dataId)).isEmpty();
            } finally {
                manager.close();
            }
        } finally {
            factory.close();
            RepositoryRegistry.unregister(SimpleOrder.class);
        }
    }

    /**
     * 按订单实体和测试数据库配置会话工厂。
     *
     * @return 本轮订单事务使用的 Hibernate 会话工厂
     */
    private SessionFactory orderSessionFactory() {
        return new Configuration().addAnnotatedClass(OrderRow.class).addAnnotatedClass(WorkRow.class)
                .setProperty("hibernate.connection.url", MYSQL.getJdbcUrl())
                .setProperty("hibernate.connection.username", MYSQL.getUsername())
                .setProperty("hibernate.connection.password", MYSQL.getPassword())
                .setProperty("hibernate.hbm2ddl.auto", "none")
                .buildSessionFactory();
    }

    /**
     * 映射测试订单表，承载仓储读写和审计断言所需的列。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    @Entity(name = "JpaAuditOrderRow")
    @Table(name = "trade_order")
    public static class OrderRow extends AuditEntityBase {
        /**
         * 当前测试记录的标识。
         */
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        /**
         * 订单操作所属的租户。
         */
        @Column(name = "tenant_id", updatable = false)
        private String tenant;
        /**
         * 订单业务编号。
         */
        @Column(name = "order_no")
        private String number;
        /**
         * 当前业务状态。
         */
        @Column(name = "order_state")
        private String state;

        /**
         * 设置用来验证创建者和创建时间的初始值。
         *
         * @param creator 首次写入时的创建者
         * @param time    订单创建时间
         */
        void setAuditOnInsert(long creator, LocalDateTime time) {
            createdBy = creator;
            createdTime = time;
        }

        /**
         * 将订单当前的业务状态写入持久化行。
         *
         * @param order 提供业务状态和操作者的订单
         */
        void apply(Order order) {
            state = order.state;
            updatedBy = order.actor;
        }

        /**
         * 设置订单行的逻辑删除标记。
         */
        void softDelete() {
            deleted = 1;
        }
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
         * 订单操作所属的租户。
         */
        private String tenant;
        /**
         * 订单业务编号。
         */
        private String number;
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
         * @param manager 测试事务使用的实体管理器
         */
        SimpleOrders(EntityManager manager) {
            super(manager, SimpleOrder.class, OrderRow.class);
        }
    }

    /**
     * 业务仓储沿用 JPA 插入入口，为订单显式指定租户范围与删除策略。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Orders extends BaseRepositoryImpl<Order, OrderRow, Query<Order>, Long> {
        /**
         * 订单操作所属的租户。
         */
        private final String tenant;

        /**
         * 绑定当前租户的订单读写资源。
         *
         * @param manager 测试事务使用的实体管理器
         * @param tenant  当前仓储绑定的租户
         */
        Orders(EntityManager manager, String tenant) {
            super(manager, Order.class, OrderRow.class);
            this.tenant = tenant;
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
            row.tenant = tenant;
            row.number = order.number;
            row.apply(order);
            row.setAuditOnInsert(11, CREATED);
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
            return new Order(row.id, row.number, row.state, row.getUpdatedBy());
        }

        /**
         * 按标识加载当前租户的有效订单。
         *
         * @param id 要定位的主键
         * @return 未删除的订单，无法访问时为空
         */
        @Override
        public Optional<Order> findById(Long id) {
            return activeRow(id).map(this::toModel);
        }

        /**
         * 仅修改已存在且当前仓储可见的聚合。
         *
         * @param order 提供本次业务属性的订单
         * @return 按标识更新后的聚合，缺失时不新增
         */
        @Override
        public Order updateById(Order order) {
            return activeRow(order.id()).map(row -> {
                row.apply(order);
                return toModel(row);
            }).orElse(null);
        }

        /**
         * 逐项按标识更新当前租户的有效订单。
         *
         * @param orders 待批量更新的订单
         * @return 实际更新的订单数量
         */
        @Override
        public int updateBatchById(Collection<Order> orders) {
            return (int) orders.stream().map(order -> activeRow(order.id()).map(row -> {
                row.apply(order);
                return row;
            })).filter(Optional::isPresent).count();
        }

        /**
         * 按标识删除当前仓储可见的记录。
         *
         * @param id 要定位的主键
         * @return 实际删除了记录时为 {@code true}
         */
        @Override
        public boolean removeById(Long id) {
            val row = activeRow(id);
            row.ifPresent(OrderRow::softDelete);
            return row.isPresent();
        }

        /**
         * 按主键查找当前可见的订单行。
         *
         * @param id 当前用例使用的记录标识
         * @return 命中的有效订单行，缺失时为空
         */
        Optional<OrderRow> activeRow(Long id) {
            return entityManager.createQuery("from JpaAuditOrderRow where id = :id and tenant = :tenant and deleted = 0\n", OrderRow.class)
                    .setParameter("id", id).setParameter("tenant", tenant)
                    .getResultList().stream().findFirst();
        }
    }
}
