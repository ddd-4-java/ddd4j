package io.ddd4j.data.jdbi;

import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.annotation.orm.DomainField;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.annotation.orm.OnCreate;
import io.ddd4j.annotation.orm.OnUpdate;
import io.ddd4j.annotation.orm.TenantId;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.jdbi.entity.TenantAwareEntity;
import io.ddd4j.data.jdbi.repository.impl.BaseRepositoryImpl;
import io.ddd4j.kit.lang.MappingKit;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Getter;
import lombok.Setter;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class OrderJdbiTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 0, 0);
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");


    @Test
    void emptyConfigurationRepositoryQueriesDeclaredCodeAndUpdatesOnlyCurrentTenant() {
        var jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var configs = BaseRepositoryImpl.bind(Configurations.class, handle, "cfg-a");
            var other = BaseRepositoryImpl.bind(Configurations.class, handle, "cfg-b");
            assertThat(MappingKit.<String, Class<?>>get("MODEL_NAME", "workRecord")).isEqualTo(WorkRecord.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", WorkRecord.class)).isEqualTo(WorkQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", WorkQuery.class)).isEqualTo(WorkRecord.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", WorkRecord.class)).isEqualTo(WorkRecord.class);
            assertThatThrownBy(() -> RepositoryRegistry.repository(WorkRecord.class)).isInstanceOf(BizRuntimeException.class);
            assertThat(configs.withRepository(() -> {
                assertThat(RepositoryRegistry.repositoryForQuery(WorkQuery.class)).isSameAs(configs);
                assertThat(other.withRepository(() -> RepositoryRegistry.repository(WorkRecord.class))).isSameAs(other);
                return RepositoryRegistry.repository(WorkRecord.class);
            })).isSameAs(configs);
            assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(WorkQuery.class)).isInstanceOf(BizRuntimeException.class);
            configs.save(WorkRecord.record("unrelated", "default", null));
            var deleted = configs.save(WorkRecord.record("deleted", "default", null));
            configs.removeById(deleted.id());
            other.save(WorkRecord.record("dispatch", "untouched", null));
            configs.save(WorkRecord.record("dispatch", "before", null));

            configs.withRepository(() -> {
                var config = WorkQuery.byCode("dispatch").first();
                assertThat(config.getKind()).isEqualTo("before");
                config.setKind("after");
                config.update();
                assertThat(WorkQuery.byCode("dispatch").first().getKind()).isEqualTo("after");
                assertThat(WorkQuery.byCode("deleted").first()).isNull();
                return config;
            });
            assertThat(other.findFirst(WorkQuery.byCode("dispatch")).orElseThrow().getKind()).isEqualTo("untouched");
        });
    }

    @Test
    void conditionalUpdateOnlyPatchesMatchingVisibleRows() {
        var jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var configs = BaseRepositoryImpl.bind(Configurations.class, handle, "patch-a");
            var other = BaseRepositoryImpl.bind(Configurations.class, handle, "patch-b");
            var first = configs.save(WorkRecord.record("first", "pending", 81L));
            var second = configs.save(WorkRecord.record("second", "pending", 82L));
            var deleted = configs.save(WorkRecord.record("retired", "pending", 83L));
            configs.removeById(deleted.id());
            var foreign = other.save(WorkRecord.record("first", "pending", 84L));
            var patch = WorkRecord.record(null, "updated", null);
            var filter = new WorkQuery();
            filter.kind = "pending";
            filter.size(1);
            assertThat(configs.withRepository(() -> patch.update(filter))).isTrue();
            assertThat(configs.getById(first.id()).getAppointmentId()).isEqualTo(81L);
            assertThat(configs.getById(first.id()).getConfigCode()).isEqualTo("first");
            assertThat(configs.getById(second.id()).getKind()).isEqualTo("updated");
            assertThat(other.getById(foreign.id()).getKind()).isEqualTo("pending");
            assertThat(configs.update(patch, filter)).isFalse();
            assertThatThrownBy(() -> configs.update(patch, new WorkQuery())).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> configs.update(new WorkRecord(), filter)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> configs.update(patch, WorkQuery.statistics())).isInstanceOf(IllegalArgumentException.class);
            assertThat(handle.createQuery("select order_kind from trade_order where id = ?")
                    .bind(0, deleted.id()).mapTo(String.class).one()).isEqualTo("pending");
        });
    }

    @Test
    void projectsVisibleGroupsWithoutPagingOrFillingAndSupportsDefaultFill() {
        var jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var techs = BaseRepositoryImpl.bind(Technicians.class, handle, "stat-a");
            var other = BaseRepositoryImpl.bind(Configurations.class, handle, "stat-b");
            techs.save(WorkRecord.record("stat-a", "open", 11L));
            techs.save(WorkRecord.record("stat-b", "open", null));
            techs.save(WorkRecord.record("stat-c", "paid", 22L));
            techs.save(WorkRecord.record("exclude", "open", 100L));
            other.save(WorkRecord.record("stat-other", "open", 200L));
            var deleted = techs.save(WorkRecord.record("stat-deleted", "open", 300L));
            techs.removeById(deleted.id());

            checkGroups(techs.withRepository(() -> WorkQuery.statistics().maps()));
            var total = techs.withRepository(() -> WorkQuery.byCode("stat-a")
                    .selectSum(WorkRecord::getAppointmentId, "idTotal").map());
            assertThat(((Number) total.get("idTotal")).longValue()).isEqualTo(11L);
            assertThat(techs.fillCalls).isZero();
            techs.findFirst(new DefaultFillQuery());
            assertThat(techs.fillCalls).isOne();
        });
    }

    @Test
    void technicianPageFillsAppointmentsOnceForVisiblePageOnly() {
        var jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var techs = BaseRepositoryImpl.bind(Technicians.class, handle, "tech-a");
            var other = BaseRepositoryImpl.bind(Configurations.class, handle, "tech-b");
            var localAppointments = BaseRepositoryImpl.bind(Appointments.class, handle, "tech-a");
            var foreignAppointments = BaseRepositoryImpl.bind(Appointments.class, handle, "tech-b");
            long appointment = localAppointments.save(Appointment.named("a-1")).id();
            long foreign = foreignAppointments.save(Appointment.named("a-2")).id();
            other.save(WorkRecord.record("t-foreign", "technician", foreign));
            for (int i = 1; i <= 4; i++) {
                techs.save(WorkRecord.record("t-" + i, "technician", i == 4 ? foreign : appointment));
            }
            var deleted = techs.save(WorkRecord.record("t-0", "technician", appointment));
            techs.removeById(deleted.id());
            var newest = new WorkQuery();
            newest.kind = "technician";
            assertThat(techs.findFirst(newest).orElseThrow().getConfigCode()).isEqualTo("t-4");
            assertThat(newest.hasOrderBy()).isFalse();
            var selected = techs.page(WorkQuery.selectedTechnicians());
            assertThat(selected.getTotal()).isEqualTo(2);
            assertThat(selected.getRecords()).extracting(WorkRecord::getConfigCode).containsExactly("t-3", "t-1");
            var plain = techs.withRepository(() -> WorkQuery.pageOfTechnicians(false).page());
            assertThat(plain.getTotal()).isEqualTo(4);
            assertThat(plain.getRecords()).extracting(WorkRecord::getConfigCode).containsExactly("t-3", "t-4");
            assertThat(techs.batches).isEmpty();
            var filled = techs.withRepository(() -> WorkQuery.pageOfTechnicians(true).page());
            assertThat(filled.getRecords().get(0).getAppointment().getCode()).isEqualTo("a-1");
            assertThat(filled.getRecords().get(1).getAppointment()).isNull();
            assertThat(techs.batches).containsExactly(List.of("t-3", "t-4"));
        });
    }
    @Test
    void singleTableAggregateNeedsOnlyItsTypeAndTable() {
        Jdbi jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var orders = new AggregateOrders(handle, "jdbi-model");
            var other = new AggregateOrders(handle, "jdbi-other");
            var draft = new DirectOrder();
            draft.setNumber("model-only");
            DirectOrder saved = orders.withRepository(draft::save);
            assertThat(saved.id()).isPositive();
            assertThat(saved).isSameAs(draft);
            assertThatThrownBy(() -> orders.save(saved)).isInstanceOf(IllegalStateException.class);
            assertThat(orders.saveOrUpdate(saved).id()).isEqualTo(saved.id());
            orders.withRepository(() -> {
                assertThat(AggregateRoot.get(DirectOrder.class, saved.id())).isPresent();
                assertThat(other.withRepository(() -> AggregateRoot.get(DirectOrder.class, saved.id()))).isEmpty();
                saved.confirm();
                saved.update();
                return saved;
            });
            assertThat(orders.getById(saved.id()).getState()).isEqualTo("CONFIRMED");
            assertThat(other.getOptById(saved.id())).isEmpty();
            assertThat(other.removeById(saved.id())).isFalse();
            assertThat(orders.list()).extracting(DirectOrder::id).containsExactly(saved.id());
            assertThat(orders.listByIds(List.of(saved.id(), saved.id()))).hasSize(1);
            assertThat(orders.removeById(saved.id())).isTrue();
            assertThat(orders.removeById(saved.id())).isFalse();
            assertThat(orders.getById(saved.id())).isNull();
        });
    }

    @Test
    void aggregateCanSupplyItsOwnIdentity() {
        Jdbi jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        var draft = new AssignedOrder();
        draft.id = 9_000_001L;
        draft.setNumber("assigned");
        jdbi.useTransaction(handle -> {
            var orders = new AssignedOrders(handle, "jdbi-assigned");
            assertThat(orders.saveOrUpdate(draft).id()).isEqualTo(draft.id);
            draft.confirm();
            assertThat(orders.saveOrUpdateBatch(List.of(draft))).isOne();
            assertThat(orders.getById(draft.id).getState()).isEqualTo("CONFIRMED");
        });
        assertThatThrownBy(() -> jdbi.useTransaction(handle ->
                new AssignedOrders(handle, "other").saveOrUpdate(draft)))
                .hasRootCauseInstanceOf(java.sql.SQLIntegrityConstraintViolationException.class);
    }

    @Test
    void workorderStyleRepositoryUsesMappedColumnsAndInheritedStringKey() {
        Jdbi jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useHandle(handle -> handle.execute("""
                create view work_config as
                select order_no as config_key, tenant_id as org_key, order_state as setting_val,
                       created_time as filed_at, updated_time as changed_at, deleted as closed_flag, shop_id as owning_shop
                from trade_order
                """));
        jdbi.useTransaction(handle -> {
            var configs = new Configs(handle, "business-a");
            var other = new Configs(handle, "business-b");
            var draft = new WorkConfig();
            draft.setKey("dispatch-mode");
            draft.setOwnerShop(123L);
            draft.setContent("CREATED");

            assertThat(configs.save(draft).id()).isEqualTo("dispatch-mode");
            assertThat(configs.getById(draft.id()).getContent()).isEqualTo("CREATED");
            var row = configs.findDataById(draft.id()).orElseThrow();
            assertThat(row.getOrganization()).isEqualTo("business-a");
            assertThat(row.getOwnerShop()).isNull();
            assertThat(row.getCreatedAt()).isNotNull();
            assertThat(row.getUpdatedAt()).isEqualTo(row.getCreatedAt());

            draft.setContent("CONFIRMED");
            assertThat(other.getById(draft.id())).isNull();
            assertThat(other.updateById(draft)).isNull();
            assertThat(other.removeById(draft.id())).isFalse();
            assertThat(configs.updateById(draft).getContent()).isEqualTo("CONFIRMED");
            var updated = configs.findDataById(draft.id()).orElseThrow();
            assertThat(updated.getOwnerShop()).isNull();
            assertThat(updated.getCreatedAt()).isEqualTo(row.getCreatedAt());
            assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(row.getUpdatedAt());
            assertThat(configs.removeById(draft.id())).isTrue();
            assertThat(configs.getById(draft.id())).isNull();
            assertThat(configs.updateById(draft)).isNull();
            assertThat(handle.createQuery("select deleted from trade_order where tenant_id = ? and order_no = ?")
                    .bind(0, "business-a").bind(1, draft.id()).mapTo(Integer.class).one()).isOne();
        });
    }

    @Test
    void constructorOnlySubclassSupportsAggregateAndDataCrud() {
        Jdbi jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbi.useTransaction(handle -> {
            var orders = new SimpleOrders(handle, "jdbi-simple");
            var aggregate = new SimpleOrder();
            aggregate.setOrderNo("simple");
            aggregate.setOrderState("CREATED");
            long id = orders.save(aggregate).id();
            var next = new OrderRow();
            next.setId(-1L);
            next.setOrderNo("simple");
            next.setCreatedTime(CREATED);
            next.setCreatedBy(99L);
            next.setUpdatedBy(72L);
            next.setTenantId("other");
            next.setDeleted((byte) 1);
            assertThat(new SimpleOrders(handle, "other").updateDataById(id, next)).isEmpty();
            OrderRow updated = orders.updateDataById(id, next).orElseThrow();
            assertThat(updated.getId()).isEqualTo(id);
            assertThat(updated.getTenantId()).isEqualTo("jdbi-simple");
            assertThat(updated.getCreatedBy()).isZero();
            assertThat(updated.getCreatedTime()).isAfter(CREATED);
            assertThat(updated.getUpdatedBy()).isEqualTo(72);
            assertThat(updated.getUpdatedTime()).isNotNull();
            assertThat(updated.getDeleted()).isZero();
            assertThat(updated.getOrderState()).isNull();
            var second = new OrderRow();
            second.setOrderNo("simple-second");
            second.setDeleted((byte) 1);
            second.setTenantId("other");
            long secondId = orders.insertData(second).getId();
            assertThat(orders.findByIds(List.of(secondId, id, secondId))).extracting(SimpleOrder::id)
                    .containsExactly(secondId, id);
            assertThat(orders.deleteByIds(List.of(id, secondId, id))).isEqualTo(2);
            assertThat(orders.findDataById(id)).isEmpty();
            assertThat(orders.updateDataById(id, next)).isEmpty();
        });
    }

    @Test
    void sharesOrderAuditTenantAndTransactionSemantics() {
        Jdbi jdbi = Jdbi.create(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        List<Order> created = jdbi.inTransaction(handle -> {
            var a = new Orders(handle, "tenant-a");
            Order first = a.save(new Order(null, "one", "CREATED", 0));
            Order second = a.saveBatch(List.of(new Order(null, "two", "CREATED", 0))).get(0);
            OrderRow row = a.findDataById(first.id()).orElseThrow();
            assertThat(row.getCreatedTime()).isEqualTo(CREATED);
            assertThat(row.getCreatedBy()).isEqualTo(11L);
            assertThat(row.getUpdatedTime()).isNull();
            assertThat(row.getUpdatedBy()).isZero();
            assertThat(row.getDeleted()).isZero();
            a.updateById(new Order(first.id(), "one", "CONFIRMED", 31));
            assertThat(a.updateBatchById(List.of(new Order(first.id(), "one", "CANCELLED", 41),
                    new Order(second.id(), "two", "CANCELLED", 42)))).isEqualTo(2);
            return List.of(first, second);
        });
        long first = created.get(0).id();
        long second = created.get(1).id();
        jdbi.useTransaction(handle -> {
            var b = new Orders(handle, "tenant-b");
            assertThat(b.findById(first)).isEmpty();
            assertThat(b.updateBatchById(List.of(new Order(first, "one", "CREATED", 90)))).isZero();
            b.deleteById(first);
        });
        assertThatThrownBy(() -> jdbi.useTransaction(handle -> {
            var a = new Orders(handle, "tenant-a");
            a.updateById(new Order(second, "two", "CLOSED", 98));
            a.deleteById(first);
            throw new IllegalStateException("rollback");
        })).hasMessage("rollback");
        jdbi.useTransaction(handle -> {
            var a = new Orders(handle, "tenant-a");
            assertThat(a.findById(first).orElseThrow().actor).isEqualTo(41);
            assertThat(a.findById(second).orElseThrow().state).isEqualTo("CANCELLED");
            var row = a.findDataById(first).orElseThrow();
            assertThat(row.getCreatedTime()).isEqualTo(CREATED);
            assertThat(row.getUpdatedTime()).isAfter(CREATED);
            a.deleteById(first);
            assertThat(a.findById(first)).isEmpty();
            assertThat(handle.createQuery("select deleted from trade_order where id=:id").bind("id", first)
                    .mapTo(Integer.class).one()).isEqualTo(1);
        });
        jdbi.useHandle(handle -> assertThatThrownBy(() -> new Orders(handle, "tenant-a").deleteById(second))
                .isInstanceOf(IllegalStateException.class));
    }

    @Getter
    @Setter
    @Table(name = "trade_order")
    public static final class OrderRow extends TenantAwareEntity {
        @Id
        @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String orderNo;
        private String orderState;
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
        private String orderNo;
        private String orderState;

        @Override
        public Long id() {
            return id;
        }
    }

    @Getter
    @Setter
    static final class WorkConfig extends AggregateRoot<String> {
        private String key;
        private String content;
        private Long ownerShop;

        @Override
        public String id() {
            return key;
        }
    }

    @Getter
    @Setter
    static class WorkRow {
        @Id
        @Column(name = "config_key")
        private String key;
        @TenantId
        @Column(name = "org_key")
        private String organization;
        @OnCreate
        @Column(name = "filed_at")
        private LocalDateTime createdAt;
        @OnCreate
        @OnUpdate
        @Column(name = "changed_at")
        private LocalDateTime updatedAt;
    }

    @Getter
    @Setter
    static final class WorkConfigPO extends WorkRow {
        @Column(name = "setting_val")
        private String content;
        @Column(name = "owning_shop", insertable = false, updatable = false)
        private Long ownerShop;
        @Column(name = "closed_flag")
        private Integer deleted;
        @Transient
        private List<String> displayLabels;
    }

    static final class Configs extends BaseRepositoryImpl<WorkConfig, WorkConfigPO, Query<WorkConfig>, String> {
        Configs(Handle handle, String tenantId) {
            super(handle, tenantId);
        }
    }

    @Getter
    @Setter
    static abstract class OrderFields extends AggregateRoot<Long> {
        @DomainField(column = "order_no")
        private String number;
        @DomainField(column = "order_state")
        private String state;

        void confirm() {
            state = "CONFIRMED";
        }
    }

    @Table(name = "trade_order")
    static final class DirectOrder extends OrderFields {
        private Long id;

        @Override
        public Long id() {
            return id;
        }
    }

    @Table(name = "trade_order")
    static final class AssignedOrder extends OrderFields {
        @Id
        private Long id;

        @Override
        public Long id() {
            return id;
        }
    }

    static final class AggregateOrders extends BaseRepositoryImpl<DirectOrder, DirectOrder, Query<DirectOrder>, Long> {
        AggregateOrders(Handle resource, String tenantId) {
            super(resource, tenantId);
        }
    }

    static final class AssignedOrders extends BaseRepositoryImpl<AssignedOrder, AssignedOrder, Query<AssignedOrder>, Long> {
        AssignedOrders(Handle resource, String tenantId) {
            super(resource, tenantId);
        }
    }

    static final class SimpleOrders extends BaseRepositoryImpl<SimpleOrder, OrderRow, Query<SimpleOrder>, Long> {
        SimpleOrders(Handle handle, String tenantId) {
            super(handle, tenantId);
        }
    }

    static final class Orders extends BaseRepositoryImpl<Order, OrderRow, Query<Order>, Long> {
        Orders(Handle handle, String tenantId) {
            super(handle, tenantId);
        }

        @Override
        public OrderRow toPersistenceObject(Order order) {
            OrderRow row = new OrderRow();
            row.setId(order.id());
            row.setOrderNo(order.number);
            row.setOrderState(order.state);
            row.setCreatedBy(order.id() == null ? 11 : 99);
            row.setCreatedTime(CREATED);
            row.setUpdatedBy(order.actor);
            return row;
        }

        @Override
        public Order toModel(OrderRow row) {
            return new Order(row.getId(), row.getOrderNo(), row.getOrderState(), row.getUpdatedBy());
        }
    }
    @Getter
    @Setter
    @Table(name = "trade_order")
    @OrderBy("order_no_desc")
    static class WorkRecord extends AggregateRoot<Long> {
        private Long id;
        @DomainField(column = "order_no")
        private String configCode;
        @DomainField(column = "order_kind")
        private String kind;
        @DomainField(column = "shop_id")
        private Long appointmentId;
        private transient Appointment appointment;

        @Override
        public Long id() {
            return id;
        }

        static WorkRecord record(String code, String kind, Long appointmentId) {
            var record = new WorkRecord();
            record.setConfigCode(code);
            record.setKind(kind);
            record.setAppointmentId(appointmentId);
            return record;
        }
    }

    static class WorkQuery extends Query<WorkRecord> {
        private String configCode;
        private String kind;

        static WorkQuery statistics() {
            var query = new WorkQuery();
            query.keyword("configCodeLikeRight", "stat-").fills("appointment").size(1);
            return query.selectAs(WorkRecord::getKind, "orderKind")
                    .selectCount("rowCount")
                    .selectCount(WorkRecord::getAppointmentId, "assignedCount")
                    .selectSum(WorkRecord::getAppointmentId, "idTotal")
                    .groupBy(WorkRecord::getKind)
                    .orderByAsc(WorkRecord::getKind);
        }

        static WorkQuery selectedTechnicians() {
            var query = new WorkQuery();
            query.kind = "technician";
            return query.ors("configCodeLikeLeft", "-1", "configCodeIn", List.of("t-3", "t-foreign", "t-0"));
        }

        static WorkQuery byCode(String code) {
            var query = new WorkQuery();
            query.configCode = code;
            return query;
        }

        static WorkQuery pageOfTechnicians(boolean withAppointments) {
            var query = new WorkQuery();
            query.kind = "technician";
            query.orderByAsc(WorkRecord::getConfigCode);
            query.current(2).size(2);
            if (withAppointments) {
                query.fills("appointment");
            }
            return query;
        }
    }

    @Getter
    @Setter
    @Table(name = "goods_spu")
    static class Appointment extends AggregateRoot<Long> {
        private Long id;
        @DomainField(column = "spu_code")
        private String code;
        @DomainField(column = "spu_name")
        private String label;
        private String productKind;

        @Override
        public Long id() {
            return id;
        }

        static Appointment named(String code) {
            var appointment = new Appointment();
            appointment.code = code;
            appointment.label = code;
            appointment.productKind = "OTHER";
            return appointment;
        }
    }

    static final class AppointmentQuery extends Query<Appointment> {
        private List<Long> idIn;
    }

    static final class Appointments extends BaseRepositoryImpl<Appointment, Appointment, AppointmentQuery, Long> {
    }

    static final class DefaultFillQuery extends WorkQuery {
        @Override
        public boolean shouldFill() {
            return true;
        }
    }

    private static void checkGroups(List<Map<String, Object>> groups) {
        assertThat(groups).extracting(row -> row.get("orderKind")).containsExactly("open", "paid");
        assertThat(((Number) groups.get(0).get("rowCount")).longValue()).isEqualTo(2L);
        assertThat(((Number) groups.get(0).get("assignedCount")).longValue()).isEqualTo(1L);
        assertThat(((Number) groups.get(0).get("idTotal")).longValue()).isEqualTo(11L);
        assertThat(((Number) groups.get(1).get("idTotal")).longValue()).isEqualTo(22L);
    }

    static final class Configurations extends BaseRepositoryImpl<WorkRecord, WorkRecord, WorkQuery, Long> {
    }

    static final class Technicians extends BaseRepositoryImpl<WorkRecord, WorkRecord, WorkQuery, Long> {
        final List<List<String>> batches = new ArrayList<>();
        int fillCalls;

        @Override
        public void fill(Query<WorkRecord> query, List<WorkRecord> technicians) {
            fillCalls++;
            if (query.fill("appointment")) {
                batches.add(technicians.stream().map(WorkRecord::getConfigCode).toList());
                var appointments = new AppointmentQuery();
                appointments.idIn = technicians.stream().map(WorkRecord::getAppointmentId).distinct().toList();
                var repository = BaseRepositoryImpl.bind(Appointments.class, handle, tenantId);
                Map<Long, Appointment> byId = repository.findList(appointments).stream()
                        .collect(Collectors.toMap(Appointment::id, Function.identity()));
                technicians.forEach(technician -> technician.setAppointment(byId.get(technician.getAppointmentId())));
            }
        }
    }
}
