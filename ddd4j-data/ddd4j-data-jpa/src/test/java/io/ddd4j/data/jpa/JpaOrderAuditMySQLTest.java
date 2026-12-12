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

@Testcontainers(disabledWithoutDocker = true)
class JpaOrderAuditMySQLTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 0, 0);
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");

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

    private static Work record(String code, String state, Long appointmentId) {
        Work work = new Work();
        work.configCode = code;
        work.state = state;
        work.appointmentId = appointmentId;
        return work;
    }

    static final class Configs extends BaseRepositoryImpl<Work, WorkRow, ConfigQuery, Long> {
    }

    static final class Technicians extends BaseRepositoryImpl<Work, WorkRow, TechnicianQuery, Long> {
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

    static final class ConfigQuery extends Query<Work> {
        private String configCode;
    }

    static final class CodeSuffixQuery extends Query<Work> {
        private String referenceLikeLeft;
    }

    static final class TechnicianQuery extends Query<Work> {
        private String state;
        private boolean includeAppointment;
        private final transient List<List<String>> batches = new ArrayList<>();

        @Override
        public boolean shouldFill() {
            return includeAppointment || super.shouldFill();
        }
    }

    static final class AppointmentQuery extends Query<Work> {
        private List<Long> idIn;
    }

    @Getter
    @Setter
    public static class Work extends AggregateRoot<Long> {
        private Long id;
        private String configCode;
        private String state;
        private Long appointmentId;
        private String appointmentName;
        @DomainField(column = "order_no")
        private String reference;

        @Override
        public Long id() {
            return id;
        }
    }

    @Getter
    @Setter
    @Entity(name = "JpaWorkQueryRow")
    @Table(name = "trade_order")
    @OrderBy("order_no_desc")
    public static class WorkRow extends AuditEntityBase {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "order_no")
        private String configCode;
        @Column(name = "order_state")
        private String state;
        @Column(name = "shop_id")
        private Long appointmentId;
        @Column(name = "tenant_id", updatable = false)
        private String organization;
    }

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

    private SessionFactory orderSessionFactory() {
        return new Configuration().addAnnotatedClass(OrderRow.class).addAnnotatedClass(WorkRow.class)
                .setProperty("hibernate.connection.url", MYSQL.getJdbcUrl())
                .setProperty("hibernate.connection.username", MYSQL.getUsername())
                .setProperty("hibernate.connection.password", MYSQL.getPassword())
                .setProperty("hibernate.hbm2ddl.auto", "none")
                .buildSessionFactory();
    }

    @Getter
    @Setter
    @Entity(name = "JpaAuditOrderRow")
    @Table(name = "trade_order")
    public static class OrderRow extends AuditEntityBase {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        @Column(name = "tenant_id", updatable = false)
        private String tenant;
        @Column(name = "order_no")
        private String number;
        @Column(name = "order_state")
        private String state;

        void setAuditOnInsert(long creator, LocalDateTime time) {
            createdBy = creator;
            createdTime = time;
        }

        void apply(Order order) {
            state = order.state;
            updatedBy = order.actor;
        }

        void softDelete() {
            deleted = 1;
        }
    }

    static final class Order extends AggregateRoot<Long> {
        private final Long id;
        private final String number;
        private final String state;
        private final long actor;

        Order(Long id, String number, String state, long actor) {
            this.id = id;
            this.number = number;
            this.state = state;
            this.actor = actor;
        }

        @Override
        public Long id() {
            return id;
        }
    }

    @Getter
    @Setter
    static final class SimpleOrder extends AggregateRoot<Long> {
        private Long id;
        private String tenant;
        private String number;
        private String state;

        @Override
        public Long id() {
            return id;
        }
    }

    static final class SimpleOrders extends BaseRepositoryImpl<SimpleOrder, OrderRow, Query<SimpleOrder>, Long> {
        SimpleOrders(EntityManager manager) {
            super(manager, SimpleOrder.class, OrderRow.class);
        }
    }

    /** 业务仓储沿用 JPA 插入入口，为订单显式指定租户范围与删除策略。 */
    static final class Orders extends JpaAggregateRepository<Order, OrderRow, Query<Order>, Long> {
        private final String tenant;

        Orders(EntityManager manager, String tenant) {
            super(manager, Order.class, OrderRow.class);
            this.tenant = tenant;
        }

        @Override
        public OrderRow toPersistenceObject(Order order) {
            OrderRow row = new OrderRow();
            row.tenant = tenant;
            row.number = order.number;
            row.apply(order);
            row.setAuditOnInsert(11, CREATED);
            return row;
        }

        @Override
        public Order toModel(OrderRow row) {
            return new Order(row.id, row.number, row.state, row.getUpdatedBy());
        }

        @Override
        public Optional<Order> findById(Long id) {
            return activeRow(id).map(this::toModel);
        }

        @Override
        public Order updateById(Order order) {
            return activeRow(order.id()).map(row -> {
                row.apply(order);
                return toModel(row);
            }).orElse(null);
        }

        @Override
        public int updateBatchById(Collection<Order> orders) {
            return (int) orders.stream().map(order -> activeRow(order.id()).map(row -> {
                row.apply(order);
                return row;
            })).filter(Optional::isPresent).count();
        }

        @Override
        public boolean removeById(Long id) {
            val row = activeRow(id);
            row.ifPresent(OrderRow::softDelete);
            return row.isPresent();
        }

        Optional<OrderRow> activeRow(Long id) {
            return entityManager.createQuery("from JpaAuditOrderRow where id = :id and tenant = :tenant and deleted = 0\n", OrderRow.class)
                    .setParameter("id", id).setParameter("tenant", tenant)
                    .getResultList().stream().findFirst();
        }
    }
}
