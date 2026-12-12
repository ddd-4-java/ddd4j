package io.ddd4j.data.r2dbc;

import java.util.stream.Collectors;
import lombok.val;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.kit.lang.MappingKit;
import io.ddd4j.annotation.orm.OnCreate;
import io.ddd4j.annotation.orm.OnUpdate;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.annotation.orm.TenantId;
import io.ddd4j.annotation.orm.DomainField;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.r2dbc.entity.TenantAwareEntity;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.ddd4j.data.r2dbc.transaction.R2dbcTransactions;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryOptions;
import javax.persistence.Column;
import javax.persistence.Id;
import javax.persistence.Transient;
import javax.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class OrderR2dbcTest {
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 0, 0);
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("db/catalog-trade/V1_0_0__catalog_trade.sql");


    @Test
    void emptyConfigurationRepositoryQueriesDeclaredCodeAndUpdatesOnlyCurrentTenant() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        Mono<String> result = transactions.execute(connection -> {
            val configs = BaseRepositoryImpl.bind(Configurations.class, connection, "cfg-a");
            val other = BaseRepositoryImpl.bind(Configurations.class, connection, "cfg-b");
            assertThat(MappingKit.<String, Class<?>>get("MODEL_NAME", "workRecord")).isEqualTo(WorkRecord.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", WorkRecord.class)).isEqualTo(WorkQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", WorkQuery.class)).isEqualTo(WorkRecord.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", WorkRecord.class)).isEqualTo(WorkRecord.class);
            assertThatThrownBy(() -> RepositoryRegistry.repository(WorkRecord.class)).isInstanceOf(BizRuntimeException.class);
            Mono<Configurations> lookup = BaseRepositoryImpl.repositoryForQuery(WorkQuery.class, Configurations.class);
            return lookup.contextWrite(other::withRepository)
                    .doOnNext(current -> assertThat(current).isSameAs(other))
                    .then(lookup).doOnNext(current -> assertThat(current).isSameAs(configs))
                    .then(configs.save(WorkRecord.record("unrelated", "default", null)))
                    .then(configs.save(WorkRecord.record("deleted", "default", null))).flatMap(row -> configs.removeById(row.id()))
                    .then(other.save(WorkRecord.record("dispatch", "untouched", null)))
                    .then(configs.save(WorkRecord.record("dispatch", "before", null)))
                    .then(configs.findFirst(WorkQuery.byCode("dispatch")))
                    .flatMap(config -> {
                        assertThat(config.getKind()).isEqualTo("before");
                        config.setKind("after");
                        return configs.updateById(config);
                    })
                    .then(configs.findFirst(WorkQuery.byCode("dispatch")))
                    .doOnNext(config -> assertThat(config.getKind()).isEqualTo("after"))
                    .then(configs.findFirst(WorkQuery.byCode("deleted")).hasElement())
                    .doOnNext(found -> assertThat(found).isFalse())
                    .then(other.findFirst(WorkQuery.byCode("dispatch"))).map(WorkRecord::getKind)
                    .contextWrite(configs::withRepository);
        });
        StepVerifier.create(result).expectNext("untouched").verifyComplete();
        StepVerifier.create(BaseRepositoryImpl.repositoryForQuery(WorkQuery.class, Configurations.class))
                .expectError(BizRuntimeException.class).verify();
    }

    @Test
    void conditionalUpdateUsesVisibleRowsInTheSameTransaction() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        val result = transactions.execute(connection -> {
            val configs = BaseRepositoryImpl.bind(Configurations.class, connection, "patch-a");
            val other = BaseRepositoryImpl.bind(Configurations.class, connection, "patch-b");
            val patch = WorkRecord.record(null, "updated", null);
            WorkQuery filter = new WorkQuery();
            filter.kind = "pending";
            filter.size(1);
            return configs.save(WorkRecord.record("first", "pending", 81L))
                    .then(configs.save(WorkRecord.record("second", "pending", 82L)))
                    .then(other.save(WorkRecord.record("first", "pending", 83L)))
                    .then(configs.update(patch, filter)).doOnNext(hit -> assertThat(hit).isTrue())
                    .then(configs.update(patch, filter)).doOnNext(hit -> assertThat(hit).isFalse())
                    .then(configs.findFirst(WorkQuery.byCode("first")))
                    .switchIfEmpty(Mono.error(new AssertionError("Missing patched row")))
                    .doOnNext(row -> {
                        assertThat(row.getAppointmentId()).isEqualTo(81L);
                        assertThat(row.getKind()).isEqualTo("updated");
                    })
                    .then(configs.findFirst(WorkQuery.byCode("second")))
                    .switchIfEmpty(Mono.error(new AssertionError("Missing second row")))
                    .doOnNext(row -> assertThat(row.getKind()).isEqualTo("updated"))
                    .then(other.findFirst(WorkQuery.byCode("first"))).map(WorkRecord::getKind);
        });
        StepVerifier.create(result).expectNext("pending").verifyComplete();
        StepVerifier.create(transactions.execute(connection -> BaseRepositoryImpl
                .bind(Configurations.class, connection, "patch-a")
                .update(WorkRecord.record(null, "wrong", null), new WorkQuery())))
                .expectError(IllegalArgumentException.class).verify();
        StepVerifier.create(transactions.execute(connection -> BaseRepositoryImpl
                .bind(Configurations.class, connection, "patch-a")
                .update(WorkRecord.record(null, "wrong", null), WorkQuery.statistics())))
                .expectError(IllegalArgumentException.class).verify();
    }

    @Test
    void projectsVisibleGroupsWithoutPagingOrFillingAndSupportsDefaultFill() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        val result = transactions.execute(connection -> {
            val techs = BaseRepositoryImpl.bind(Technicians.class, connection, "stat-a");
            val other = BaseRepositoryImpl.bind(Configurations.class, connection, "stat-b");
            return techs.save(WorkRecord.record("stat-a", "open", 11L))
                    .then(techs.save(WorkRecord.record("stat-b", "open", null)))
                    .then(techs.save(WorkRecord.record("stat-c", "paid", 22L)))
                    .then(techs.save(WorkRecord.record("exclude", "open", 100L)))
                    .then(other.save(WorkRecord.record("stat-other", "open", 200L)))
                    .then(techs.save(WorkRecord.record("stat-deleted", "open", 300L)))
                    .flatMap(deleted -> techs.removeById(deleted.id()))
                    .thenMany(techs.maps(WorkQuery.statistics())).collectList().doOnNext(OrderR2dbcTest::checkGroups)
                    .then(techs.map(WorkQuery.byCode("stat-a").selectSum(WorkRecord::getAppointmentId, "idTotal")))
                    .switchIfEmpty(Mono.error(new AssertionError("Missing summary")))
                    .doOnNext(total -> {
                        assertThat(((Number) total.get("idTotal")).longValue()).isEqualTo(11L);
                        assertThat(techs.fillCalls).isZero();
                    })
                    .then(techs.findFirst(new DefaultFillQuery())).map(record -> techs.fillCalls);
        });
        StepVerifier.create(result).expectNext(1).verifyComplete();
    }

    @Test
    void technicianPageFillsAppointmentsOnceForVisiblePageOnly() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        Mono<Void> result = transactions.execute(connection -> {
            val techs = BaseRepositoryImpl.bind(Technicians.class, connection, "tech-a");
            val other = BaseRepositoryImpl.bind(Configurations.class, connection, "tech-b");
            val localAppointments = BaseRepositoryImpl.bind(Appointments.class, connection, "tech-a");
            val foreignAppointments = BaseRepositoryImpl.bind(Appointments.class, connection, "tech-b");
            return localAppointments.save(Appointment.named("a-1")).flatMap(own ->
                    foreignAppointments.save(Appointment.named("a-2")).flatMap(foreign ->
                            other.save(WorkRecord.record("t-foreign", "technician", foreign.id()))
                                    .thenMany(Flux.range(1, 4).concatMap(i -> techs.save(
                                            WorkRecord.record("t-" + i, "technician", i == 4 ? foreign.id() : own.id()))))
                                    .then(techs.save(WorkRecord.record("t-0", "technician", own.id())))
                                    .flatMap(deleted -> techs.removeById(deleted.id()))))
                    .then(techs.findFirst(new WorkQuery()))
                    .switchIfEmpty(Mono.error(new AssertionError("Missing technician")))
                    .doOnNext(newest -> assertThat(newest.getConfigCode()).isEqualTo("t-4"))
                    .then(techs.page(WorkQuery.selectedTechnicians())).doOnNext(selected -> {
                        assertThat(selected.getTotal()).isEqualTo(2);
                        assertThat(selected.getRecords()).extracting(WorkRecord::getConfigCode).containsExactly("t-3", "t-1");
                    })
                    .then(techs.page(WorkQuery.pageOfTechnicians(false))).doOnNext(plain -> {
                        assertThat(plain.getTotal()).isEqualTo(4);
                        assertThat(plain.getRecords()).extracting(WorkRecord::getConfigCode).containsExactly("t-3", "t-4");
                        assertThat(techs.batches).isEmpty();
                    })
                    .then(techs.page(WorkQuery.pageOfTechnicians(true))).doOnNext(filled -> {
                        assertThat(filled.getRecords().get(0).getAppointment().getCode()).isEqualTo("a-1");
                        assertThat(filled.getRecords().get(1).getAppointment()).isNull();
                        assertThat(techs.batches).containsExactly(ImmutableList.of("t-3", "t-4"));
                    }).then();
        });
        StepVerifier.create(result).verifyComplete();
    }
    @Test
    void singleTableAggregateNeedsOnlyItsTypeAndTable() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        DirectOrder draft = new DirectOrder();
        draft.setNumber("model-only");
        val crud = transactions.execute(connection -> {
            AggregateOrders orders = new AggregateOrders(connection, "r2dbc-model");
            AggregateOrders other = new AggregateOrders(connection, "r2dbc-other");
            return orders.saveOrUpdate(draft).flatMap(saved -> {
                assertThat(saved.id()).isPositive();
                assertThat(saved).isSameAs(draft);
                saved.confirm();
                return orders.save(saved).thenReturn(false).onErrorReturn(IllegalStateException.class, true)
                        .doOnNext(rejected -> assertThat(rejected).isTrue())
                        .then(orders.updateById(saved))
                        .then(orders.getById(saved.id())).switchIfEmpty(Mono.error(new AssertionError("Missing order")))
                        .doOnNext(found -> assertThat(found.getState()).isEqualTo("CONFIRMED"))
                        .then(other.getById(saved.id()).hasElement()).doOnNext(found -> assertThat(found).isFalse())
                        .then(other.removeById(saved.id())).doOnNext(removed -> assertThat(removed).isFalse())
                        .then(orders.listByIds(ImmutableList.of(saved.id(), saved.id())).count())
                        .doOnNext(count -> assertThat(count).isOne())
                        .then(orders.removeById(saved.id())).doOnNext(removed -> assertThat(removed).isTrue())
                        .then(orders.removeById(saved.id())).doOnNext(removed -> assertThat(removed).isFalse())
                        .then(orders.getById(saved.id()).hasElement());
            });
        });
        StepVerifier.create(crud).expectNext(false).verifyComplete();
    }

    @Test
    void aggregateCanSupplyItsOwnIdentity() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        AssignedOrder draft = new AssignedOrder();
        draft.id = 9_000_001L;
        draft.setNumber("assigned");
        val write = transactions.execute(connection -> {
            AssignedOrders orders = new AssignedOrders(connection, "r2dbc-assigned");
            return orders.saveOrUpdate(draft).flatMap(saved -> {
                assertThat(saved.id()).isEqualTo(draft.id);
                saved.confirm();
                return orders.saveOrUpdateBatch(ImmutableList.of(saved)).doOnNext(count -> assertThat(count).isOne())
                        .then(orders.getById(saved.id())).map(AssignedOrder::getState);
            });
        });
        StepVerifier.create(write).expectNext("CONFIRMED").verifyComplete();
        StepVerifier.create(transactions.execute(connection ->
                        new AssignedOrders(connection, "other").saveOrUpdate(draft)))
                .expectError(io.r2dbc.spi.R2dbcDataIntegrityViolationException.class).verify();
    }

    @Test
    void workorderStyleRepositoryUsesMappedColumnsAndInheritedStringKey() {
        ConnectionFactory factory = connectionFactory();
        // 用订单表的可更新视图验证非标准列名。MySQL DDL 会隐式提交，须与业务事务分开。
        String view = "create view work_config as select order_no as config_key, tenant_id as org_key, "
                + "order_state as setting_val, created_time as filed_at, updated_time as changed_at, "
                + "deleted as closed_flag, shop_id as owning_shop from trade_order";
        Mono<Void> createView = Mono.usingWhen(factory.create(),
                connection -> Flux.from(connection.createStatement(view).execute())
                        .concatMap(result -> result.getRowsUpdated()).then(),
                connection -> Mono.from(connection.close()));
        Mono<Integer> result = new R2dbcTransactions(factory).execute(connection -> {
            Configs configs = BaseRepositoryImpl.bind(Configs.class, connection, "business-a");
            Configs other = BaseRepositoryImpl.bind(Configs.class, connection, "business-b");
            WorkConfig draft = new WorkConfig();
            draft.setKey("dispatch-mode");
            draft.setOwnerShop(123L);
            draft.setContent("CREATED");
            return configs.save(draft).single()
                    .doOnNext(saved -> assertThat(saved.id()).isEqualTo("dispatch-mode"))
                    .then(configs.getById(draft.id()).single())
                    .doOnNext(saved -> assertThat(saved.getContent()).isEqualTo("CREATED"))
                    .then(configs.findDataById(draft.id()).single())
                    .flatMap(row -> {
                        assertThat(row.getOrganization()).isEqualTo("business-a");
                        assertThat(row.getOwnerShop()).isNull();
                        assertThat(row.getCreatedAt()).isNotNull();
                        assertThat(row.getUpdatedAt()).isEqualTo(row.getCreatedAt());
                        draft.setContent("CONFIRMED");
                        return other.getById(draft.id()).hasElement()
                                .doOnNext(found -> assertThat(found).isFalse())
                                .then(other.updateById(draft).hasElement())
                                .doOnNext(updated -> assertThat(updated).isFalse())
                                .then(other.removeById(draft.id()).single())
                                .doOnNext(removed -> assertThat(removed).isFalse())
                                .then(configs.updateById(draft).single())
                                .doOnNext(saved -> assertThat(saved.getContent()).isEqualTo("CONFIRMED"))
                                .then(configs.findDataById(draft.id()).single())
                                .doOnNext(updated -> {
                                    assertThat(updated.getOwnerShop()).isNull();
                                    assertThat(updated.getCreatedAt()).isEqualTo(row.getCreatedAt());
                                    assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(row.getUpdatedAt());
                                });
                    })
                    .then(configs.removeById(draft.id()).single())
                    .doOnNext(removed -> assertThat(removed).isTrue())
                    .then(configs.getById(draft.id()).hasElement())
                    .doOnNext(found -> assertThat(found).isFalse())
                    .then(configs.updateById(draft).hasElement())
                    .doOnNext(updated -> assertThat(updated).isFalse())
                    .then(Mono.defer(() -> Flux.from(connection.createStatement(
                                    "select deleted from trade_order where tenant_id = ? and order_no = ?")
                            .bind(0, "business-a").bind(1, draft.id()).execute())
                            .concatMap(rows -> rows.map((row, meta) -> row.get(0, Integer.class))).single()));
        });
        StepVerifier.create(createView.then(result)).expectNext(1).verifyComplete();
    }

    @Test
    void constructorOnlySubclassSupportsAggregateAndDataCrud() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        Mono<Void> crud = transactions.execute(connection -> {
            SimpleOrders orders = new SimpleOrders(connection, "r2dbc-simple");
            SimpleOrders other = new SimpleOrders(connection, "other");
            SimpleOrder aggregate = new SimpleOrder();
            aggregate.setOrderNo("simple");
            aggregate.setOrderState("CREATED");
            OrderRow next = new OrderRow();
            next.setId(-1L);
            next.setOrderNo("simple");
            next.setCreatedTime(CREATED);
            next.setCreatedBy(99L);
            next.setUpdatedBy(72L);
            next.setTenantId("other");
            next.setDeleted((byte) 1);
            OrderRow second = new OrderRow();
            second.setOrderNo("simple-second");
            second.setDeleted((byte) 1);
            second.setTenantId("other");
            return orders.save(aggregate).flatMap(saved -> {
                long id = saved.id();
                return other.updateDataById(id, next).hasElement().doOnNext(found -> assertThat(found).isFalse())
                        .then(orders.updateDataById(id, next).switchIfEmpty(Mono.error(new AssertionError("Missing update"))))
                        .doOnNext(updated -> {
                            assertThat(updated.getId()).isEqualTo(id);
                            assertThat(updated.getTenantId()).isEqualTo("r2dbc-simple");
                            assertThat(updated.getCreatedBy()).isZero();
                            assertThat(updated.getCreatedTime()).isAfter(CREATED);
                            assertThat(updated.getUpdatedBy()).isEqualTo(72);
                            assertThat(updated.getUpdatedTime()).isNotNull();
                            assertThat(updated.getDeleted()).isZero();
                            assertThat(updated.getOrderState()).isNull();
                        }).then(orders.insertData(second)).flatMap(inserted -> {
                            long secondId = inserted.getId();
                            return orders.findByIds(ImmutableList.of(secondId, id, secondId)).map(SimpleOrder::id).collectList()
                                    .doOnNext(ids -> assertThat(ids).containsExactly(secondId, id))
                                    .then(orders.deleteByIds(ImmutableList.of(id, secondId, id)))
                                    .doOnNext(count -> assertThat(count).isEqualTo(2))
                                    .then(orders.findDataById(id).hasElement()).doOnNext(found -> assertThat(found).isFalse())
                                    .then(orders.updateDataById(id, next).hasElement())
                                    .doOnNext(found -> assertThat(found).isFalse()).then();
                        });
            });
        });
        StepVerifier.create(crud).expectComplete().verify(Duration.ofSeconds(15));
    }

    @Test
    void sharesOrderAuditTenantAndTransactionSemantics() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        Mono<List<Order>> created = transactions.execute(connection -> {
            Orders a = new Orders(connection, "tenant-a");
            return a.save(new Order(null, "one", "CREATED", 0)).flatMap(first ->
                    a.saveBatch(ImmutableList.of(new Order(null, "two", "CREATED", 0))).collectList().flatMap(batch ->
                            a.findDataById(first.id()).doOnNext(row -> {
                                assertThat(row.getCreatedTime()).isEqualTo(CREATED);
                                assertThat(row.getCreatedBy()).isEqualTo(11L);
                                assertThat(row.getUpdatedBy()).isZero();
                                assertThat(row.getUpdatedTime()).isNull();
                                assertThat(row.getDeleted()).isZero();
                            }).then(a.updateById(new Order(first.id(), "one", "CONFIRMED", 31)))
                                    .then(a.updateBatchById(ImmutableList.of(new Order(first.id(), "one", "CANCELLED", 41),
                                            new Order(batch.get(0).id(), "two", "CANCELLED", 42))))
                                    .doOnNext(count -> assertThat(count).isEqualTo(2))
                                    .thenReturn(ImmutableList.of(first, batch.get(0)))));
        });
        StepVerifier.create(created.flatMap(orders -> {
            long first = orders.get(0).id();
            long second = orders.get(1).id();
            return transactions.execute(connection -> {
                Orders b = new Orders(connection, "tenant-b");
                return b.findById(first).hasElement().doOnNext(found -> assertThat(found).isFalse())
                        .then(b.updateBatchById(ImmutableList.of(new Order(first, "one", "CREATED", 90))))
                        .doOnNext(count -> assertThat(count).isZero())
                        .then(b.deleteById(first)).doOnNext(count -> assertThat(count).isZero());
            }).then(transactions.execute(connection -> {
                Orders a = new Orders(connection, "tenant-a");
                return a.updateById(new Order(second, "two", "CLOSED", 99)).then(a.deleteById(first))
                        .then(Mono.error(new IllegalStateException("rollback")));
            }).onErrorResume(IllegalStateException.class, error -> {
                assertThat(error).hasMessage("rollback");
                return Mono.empty();
            })).then(transactions.execute(connection -> {
                Orders a = new Orders(connection, "tenant-a");
                return a.findById(second).doOnNext(row -> assertThat(row.state).isEqualTo("CANCELLED"))
                        .then(a.findDataById(first)).doOnNext(row -> {
                            assertThat(row.getCreatedTime()).isEqualTo(CREATED);
                            assertThat(row.getUpdatedTime()).isAfter(CREATED);
                            assertThat(row.getUpdatedBy()).isEqualTo(41);
                        }).then(a.deleteById(first)).doOnNext(count -> assertThat(count).isEqualTo(1))
                        .then(a.findById(first).hasElement()).doOnNext(found -> assertThat(found).isFalse())
                        .then(query(connection, "select deleted from trade_order where id = ?", first));
            }));
        })).expectNext(1).verifyComplete();
    }

    @Test
    void cancellationRollsBackTheInsertAndReleasesTheDatabaseLock() {
        R2dbcTransactions transactions = new R2dbcTransactions(connectionFactory());
        Sinks.One<Long> written = Sinks.one();
        val subscription = transactions.execute(connection -> new Orders(connection, "cancel-tenant")
                .save(new Order(null, "cancel-order", "CREATED", 0))
                .flatMap(order -> {
                    written.tryEmitValue(order.id());
                    return Mono.never();
                })).subscribe();
        try {
            StepVerifier.create(written.asMono().timeout(Duration.ofSeconds(10)).flatMap(id -> {
                subscription.dispose();
                // 相同唯一键能再次插入，证明前一事务已回滚并释放锁。
                return transactions.execute(connection -> new Orders(connection, "cancel-tenant")
                        .save(new Order(null, "cancel-order", "CREATED", 0))).map(order -> !order.id().equals(id));
            })).expectNext(true).expectComplete().verify(Duration.ofSeconds(15));
        } finally {
            subscription.dispose();
        }
    }

    private static ConnectionFactory connectionFactory() {
        return ConnectionFactories.get(ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "mysql")
                .option(ConnectionFactoryOptions.HOST, MYSQL.getHost())
                .option(ConnectionFactoryOptions.PORT, MYSQL.getMappedPort(3306))
                .option(ConnectionFactoryOptions.USER, MYSQL.getUsername())
                .option(ConnectionFactoryOptions.PASSWORD, MYSQL.getPassword())
                .option(ConnectionFactoryOptions.DATABASE, MYSQL.getDatabaseName()).build());
    }

    private static Mono<Integer> query(Connection connection, String sql, long id) {
        return Flux.from(connection.createStatement(sql).bind(0, id).execute())
                .flatMap(result -> result.map((row, meta) -> row.get(0, Integer.class))).single();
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
    }

    @Getter
    @Setter
    @Table(name = "trade_order")
    public static final class OrderRow extends TenantAwareEntity {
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
        AggregateOrders(Connection resource, String tenantId) {
            super(resource, tenantId);
        }
    }

    static final class AssignedOrders extends BaseRepositoryImpl<AssignedOrder, AssignedOrder, Query<AssignedOrder>, Long> {
        AssignedOrders(Connection resource, String tenantId) {
            super(resource, tenantId);
        }
    }

    static final class SimpleOrders extends BaseRepositoryImpl<SimpleOrder, OrderRow, Query<SimpleOrder>, Long> {
        SimpleOrders(Connection connection, String tenantId) {
            super(connection, tenantId);
        }
    }

    static final class Orders extends BaseRepositoryImpl<Order, OrderRow, Query<Order>, Long> {
        Orders(Connection connection, String tenantId) {
            super(connection, tenantId);
        }

        @Override
        public OrderRow toPersistenceObject(Order order) {
            OrderRow row = new OrderRow();
            row.setId(order.id());
            row.setOrderNo(order.number);
            row.setOrderState(order.state);
            row.setCreatedBy(Objects.isNull(order.id()) ? 11 : 99);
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
            WorkRecord record = new WorkRecord();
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
            WorkQuery query = new WorkQuery();
            query.keyword("configCodeLikeRight", "stat-").fills("appointment").size(1);
            return query.selectAs(WorkRecord::getKind, "orderKind")
                    .selectCount("rowCount")
                    .selectCount(WorkRecord::getAppointmentId, "assignedCount")
                    .selectSum(WorkRecord::getAppointmentId, "idTotal")
                    .groupBy(WorkRecord::getKind)
                    .orderByAsc(WorkRecord::getKind);
        }

        static WorkQuery selectedTechnicians() {
            WorkQuery query = new WorkQuery();
            query.kind = "technician";
            return query.ors("configCodeLikeLeft", "-1", "configCodeIn", ImmutableList.of("t-3", "t-foreign", "t-0"));
        }

        static WorkQuery byCode(String code) {
            WorkQuery query = new WorkQuery();
            query.configCode = code;
            return query;
        }

        static WorkQuery pageOfTechnicians(boolean withAppointments) {
            WorkQuery query = new WorkQuery();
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
            Appointment appointment = new Appointment();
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
        protected Mono<Void> fill(Query<WorkRecord> query, List<WorkRecord> technicians) {
            fillCalls++;
            if (!query.fill("appointment")) {
                return Mono.empty();
            }
            batches.add(technicians.stream().map(WorkRecord::getConfigCode).collect(Collectors.toList()));
            AppointmentQuery appointments = new AppointmentQuery();
            appointments.idIn = technicians.stream().map(WorkRecord::getAppointmentId).distinct().collect(Collectors.toList());
            val repository = BaseRepositoryImpl.bind(Appointments.class, connection, tenantId);
            return repository.findList(appointments).collectMap(Appointment::id).doOnNext(byId ->
                    technicians.forEach(technician -> technician.setAppointment(byId.get(technician.getAppointmentId())))).then();
        }
    }
}
