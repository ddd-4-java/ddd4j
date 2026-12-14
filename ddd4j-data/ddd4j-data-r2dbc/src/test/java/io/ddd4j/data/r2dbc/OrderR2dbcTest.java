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

/**
 * 验证响应式订单仓储的行映射、租户隔离、批量读写和事务回滚。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class OrderR2dbcTest {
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
     * 空配置仓储按声明的编码筛选且只能更新当前租户。
     */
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

    /**
     * 条件更新限定为同一事务内的可见行。
     */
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

    /**
     * 分组投影限制可见性且不做分页和关联填充，普通查询保留默认填充。
     */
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

    /**
     * 技师列表只为当前页可见记录批量加载一次预约。
     */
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
    /**
     * 单表聚合只需指定聚合类型和表映射。
     */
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

    /**
     * 聚合能够提供自己的标识。
     */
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

    /**
     * 工单式仓储复用列映射和继承的字符串主键。
     */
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

    /**
     * 仅提供构造器的仓储子类可直接操作聚合和数据对象。
     */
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

    /**
     * 订单审计、租户隔离和事务边界遵循共用契约。
     */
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

    /**
     * 取消订阅时回滚新增记录并释放数据库锁。
     */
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

    /**
     * 使用订单测试数据库创建响应式连接工厂。
     *
     * @return 用于开启独立连接的工厂
     */
    private static ConnectionFactory connectionFactory() {
        return ConnectionFactories.get(ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "mysql")
                .option(ConnectionFactoryOptions.HOST, MYSQL.getHost())
                .option(ConnectionFactoryOptions.PORT, MYSQL.getMappedPort(3306))
                .option(ConnectionFactoryOptions.USER, MYSQL.getUsername())
                .option(ConnectionFactoryOptions.PASSWORD, MYSQL.getPassword())
                .option(ConnectionFactoryOptions.DATABASE, MYSQL.getDatabaseName()).build());
    }

    /**
     * 绑定订单标识并读取数据库中的数值。
     *
     * @param connection 本次操作使用的数据库连接
     * @param sql        要执行的参数化语句
     * @param id         当前用例使用的记录标识
     * @return 用于核对写入结果的整数信号
     */
    private static Mono<Integer> query(Connection connection, String sql, long id) {
        return Flux.from(connection.createStatement(sql).bind(0, id).execute())
                .flatMap(result -> result.map((row, meta) -> row.get(0, Integer.class))).single();
    }

    /**
     * 按字符串标识访问并绑定配置值的工单聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    static final class WorkConfig extends AggregateRoot<String> {
        /**
         * 工单配置继承的字符串主键。
         */
        private String key;
        /**
         * 配置写入后需要保持的正文。
         */
        private String content;
        /**
         * 配置所属门店的标识。
         */
        private Long ownerShop;

        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override
        public String id() {
            return key;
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
    static class WorkRow {
        /**
         * 工单配置继承的字符串主键。
         */
        @Id
        @Column(name = "config_key")
        private String key;
        /**
         * 持久化行所属的组织。
         */
        @TenantId
        @Column(name = "org_key")
        private String organization;
        /**
         * 记录的创建时间。
         */
        @OnCreate
        @Column(name = "filed_at")
        private LocalDateTime createdAt;
        /**
         * 记录最后一次更新的时间。
         */
        @OnCreate
        @OnUpdate
        @Column(name = "changed_at")
        private LocalDateTime updatedAt;
    }

    /**
     * 使用独立列名映射配置值的持久化对象。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    static final class WorkConfigPO extends WorkRow {
        /**
         * 配置写入后需要保持的正文。
         */
        @Column(name = "setting_val")
        private String content;
        /**
         * 配置所属门店的标识。
         */
        @Column(name = "owning_shop", insertable = false, updatable = false)
        private Long ownerShop;
        /**
         * 控制业务查询可见性的逻辑删除标记。
         */
        @Column(name = "closed_flag")
        private Integer deleted;
        /**
         * 需要在持久化映射中保留的展示标签。
         */
        @Transient
        private List<String> displayLabels;
    }

    /**
     * 按配置编码访问工单配置的单表仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Configs extends BaseRepositoryImpl<WorkConfig, WorkConfigPO, Query<WorkConfig>, String> {
    }

    /**
     * 映射测试订单表，承载仓储读写和审计断言所需的列。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    @Table(name = "trade_order")
    public static final class OrderRow extends TenantAwareEntity {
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
         * 用于核对单条和批量写入的订单状态。
         */
        private String orderState;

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
     * 供直接持久化和应用分配主键两类订单共用的字段。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    static abstract class OrderFields extends AggregateRoot<Long> {
        /**
         * 订单业务编号。
         */
        @DomainField(column = "order_no")
        private String number;
        /**
         * 当前业务状态。
         */
        @DomainField(column = "order_state")
        private String state;

        /**
         * 将测试订单的业务状态改为已确认。
         */
        void confirm() {
            state = "CONFIRMED";
        }
    }

    /**
     * 直接映射到订单表的聚合，用于验证无需独立持久化对象的读写。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Table(name = "trade_order")
    static final class DirectOrder extends OrderFields {
        /**
         * 当前测试记录的标识。
         */
        private Long id;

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
     * 使用应用指定主键写入的订单聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Table(name = "trade_order")
    static final class AssignedOrder extends OrderFields {
        /**
         * 当前测试记录的标识。
         */
        @Id
        private Long id;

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
     * 使用聚合本身作为行对象的响应式订单仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class AggregateOrders extends BaseRepositoryImpl<DirectOrder, DirectOrder, Query<DirectOrder>, Long> {
        /**
         * 使用指定连接和租户验证聚合的默认行映射。
         *
         * @param resource 当前事务使用的响应式连接
         * @param tenantId 订单所属的租户
         */
        AggregateOrders(Connection resource, String tenantId) {
            super(resource, tenantId);
        }
    }

    /**
     * 保存应用分配主键的订单并校验主键回读。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class AssignedOrders extends BaseRepositoryImpl<AssignedOrder, AssignedOrder, Query<AssignedOrder>, Long> {
        /**
         * 使用指定连接和租户验证聚合自行分配主键。
         *
         * @param resource 当前事务使用的响应式连接
         * @param tenantId 订单所属的租户
         */
        AssignedOrders(Connection resource, String tenantId) {
            super(resource, tenantId);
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
         * @param connection 本次操作使用的数据库连接
         * @param tenantId   订单所属的租户
         */
        SimpleOrders(Connection connection, String tenantId) {
            super(connection, tenantId);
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
         * @param connection 本次操作使用的数据库连接
         * @param tenantId   订单所属的租户
         */
        Orders(Connection connection, String tenantId) {
            super(connection, tenantId);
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
            row.setId(order.id());
            row.setOrderNo(order.number);
            row.setOrderState(order.state);
            row.setCreatedBy(Objects.isNull(order.id()) ? 11 : 99);
            row.setCreatedTime(CREATED);
            row.setUpdatedBy(order.actor);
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
            return new Order(row.getId(), row.getOrderNo(), row.getOrderState(), row.getUpdatedBy());
        }
    }
    /**
     * 供响应式配置查询和技师分页共用的业务记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    @Table(name = "trade_order")
    @OrderBy("order_no_desc")
    static class WorkRecord extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 工单配置的业务编码。
         */
        @DomainField(column = "order_no")
        private String configCode;
        /**
         * 用于分组和筛选的业务类别。
         */
        @DomainField(column = "order_kind")
        private String kind;
        /**
         * 当前业务行关联的预约标识。
         */
        @DomainField(column = "shop_id")
        private Long appointmentId;
        /**
         * 通过关联填充载入的预约。
         */
        private transient Appointment appointment;

        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override
        public Long id() {
            return id;
        }

        /**
         * 构造用于查询和关联填充的工单数据。
         *
         * @param code          工单业务编码
         * @param kind          工单分类
         * @param appointmentId 可选的预约标识
         * @return 具有指定业务编码与预约关联的记录
         */
        static WorkRecord record(String code, String kind, Long appointmentId) {
            WorkRecord record = new WorkRecord();
            record.setConfigCode(code);
            record.setKind(kind);
            record.setAppointmentId(appointmentId);
            return record;
        }
    }

    /**
     * 声明工单筛选条件并验证默认排序的查询。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class WorkQuery extends Query<WorkRecord> {
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
        /**
         * 用于分组和筛选的业务类别。
         */
        private String kind;

        /**
         * 配置工单查询的分组与汇总选项。
         *
         * @return 可继续组合条件的统计查询
         */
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

        /**
         * 选择技师列表需要返回的投影字段。
         *
         * @return 带列别名的技师查询
         */
        static WorkQuery selectedTechnicians() {
            WorkQuery query = new WorkQuery();
            query.kind = "technician";
            return query.ors("configCodeLikeLeft", "-1", "configCodeIn", ImmutableList.of("t-3", "t-foreign", "t-0"));
        }

        /**
         * 按业务编码构造配置查询。
         *
         * @param code 工单业务编码
         * @return 限定配置编码的查询对象
         */
        static WorkQuery byCode(String code) {
            WorkQuery query = new WorkQuery();
            query.configCode = code;
            return query;
        }

        /**
         * 配置技师分页范围和预约填充开关。
         *
         * @param withAppointments 是否为本页技师批量加载预约
         * @return 本页技师查询
         */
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

    /**
     * 用于验证技师与预约按标识批量关联的预约记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter
    @Setter
    @Table(name = "goods_spu")
    static class Appointment extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 区分预约记录的业务编码。
         */
        @DomainField(column = "spu_code")
        private String code;
        /**
         * 由业务名称列映射的展示文本。
         */
        @DomainField(column = "spu_name")
        private String label;
        /**
         * 供分组查询区分的产品类别。
         */
        private String productKind;

        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override
        public Long id() {
            return id;
        }

        /**
         * 为预约构造具名测试数据。
         *
         * @param code 工单业务编码
         * @return 带指定业务编码的预约
         */
        static Appointment named(String code) {
            Appointment appointment = new Appointment();
            appointment.code = code;
            appointment.label = code;
            appointment.productKind = "OTHER";
            return appointment;
        }
    }

    /**
     * 按技师标识筛选待批量加载的预约记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class AppointmentQuery extends Query<Appointment> {
        /**
         * 查询中允许命中的标识集合。
         */
        private List<Long> idIn;
    }

    /**
     * 在同一响应式事务中批量读取预约的仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Appointments extends BaseRepositoryImpl<Appointment, Appointment, AppointmentQuery, Long> {
    }

    /**
     * 验证默认关联加载请求在查询执行期间的处理。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class DefaultFillQuery extends WorkQuery {
        /**
         * 判断当前查询是否需要加载关联数据。
         *
         * @return 需要执行关联填充时为 {@code true}
         */
        @Override
        public boolean shouldFill() {
            return true;
        }
    }

    /**
     * 核对分组投影中的业务别名和统计值。
     *
     * @param groups 分组查询返回的投影行
     */
    private static void checkGroups(List<Map<String, Object>> groups) {
        assertThat(groups).extracting(row -> row.get("orderKind")).containsExactly("open", "paid");
        assertThat(((Number) groups.get(0).get("rowCount")).longValue()).isEqualTo(2L);
        assertThat(((Number) groups.get(0).get("assignedCount")).longValue()).isEqualTo(1L);
        assertThat(((Number) groups.get(0).get("idTotal")).longValue()).isEqualTo(11L);
        assertThat(((Number) groups.get(1).get("idTotal")).longValue()).isEqualTo(22L);
    }

    /**
     * 使用声明式查询按编码访问配置的测试仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Configurations extends BaseRepositoryImpl<WorkRecord, WorkRecord, WorkQuery, Long> {
    }

    /**
     * 分页查询技师并按请求批量补充预约信息的仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Technicians extends BaseRepositoryImpl<WorkRecord, WorkRecord, WorkQuery, Long> {
        /**
         * 每次关联填充所接收的标识集合。
         */
        final List<List<String>> batches = new ArrayList<>();
        /**
         * 关联填充回调的执行次数。
         */
        int fillCalls;

        /**
         * 按查询要求为当前页的技师批量补充预约。
         *
         * @param query       当前操作的查询条件
         * @param technicians 当前页需要补充预约信息的技师
         * @return 本页关联填充完成或失败的信号
         */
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
