package io.ddd4j.sample;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.core.ddd.event.NoopDomainEventPublisher;
import io.ddd4j.data.mybatis.context.Ddd4jTenantContext;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.CatalogSchema;
import io.ddd4j.sample.testkit.CatalogPersistenceAssertions;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 使用真实 MySQL 验证商品交易的表结构、事务、租户隔离和状态流转。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class CatalogTradeTest {
    /**
     * 为商品交易集成测试提供隔离数据库的 MySQL 容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    /**
     * 查询数据库元数据并核对商品交易四张表的结构。
     *
     * @param source 指向隔离测试 MySQL 的数据源
     * @throws Exception 无法连接数据库或读取表结构
     */
    private static void assertSchema(UnpooledDataSource source) throws Exception {
        Map<String, Integer> counts = new HashMap<>();
        Set<String> orderColumns = new HashSet<>();
        try (Connection connection = source.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT TABLE_NAME, COLUMN_COMMENT, COLUMN_NAME\nFROM information_schema.COLUMNS\nWHERE TABLE_SCHEMA = DATABASE()\n");
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                assertTrue(StrKit.hasText(result.getString("COLUMN_COMMENT")), result.getString("TABLE_NAME"));
                if ("trade_order".equals(result.getString("TABLE_NAME"))) {
                    orderColumns.add(result.getString("COLUMN_NAME"));
                }
                counts.merge(result.getString("TABLE_NAME"), 1, Integer::sum);
            }
        }
        assertTrue(orderColumns.containsAll(ImmutableList.of("payment_confirmed_by", "payment_confirmed_time", "payment_key_hash")));
        assertEquals(ImmutableMap.of("goods_spu", 17, "goods_sku", 14, "trade_order", 23, "trade_order_item", 14), counts);
    }

    /**
     * 验证 MyBatis 事务把业务租户传给 DDD4J，并在异常后恢复请求租户。
     */
    @Test
    void connectsThroughHostJdbcDriver() {
        assertThrows(IllegalArgumentException.class, () -> CatalogDatabase.open("jdbc:h2:mem:other", "", ""));
        try (TradeSession.Transactions transactions =
                     CatalogDatabase.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())) {
            boolean missing = transactions.execute("jdbc-host", session ->
                    !session.goods().findById(Long.MAX_VALUE).isPresent());
            assertTrue(missing);
        }
    }

    @Test
    void catalogTransactionScopesAndRestoresTenant() {
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        TradeSession.Transactions transactions = CatalogDatabase.open(source);
        Ddd4jTenantContext context = new Ddd4jTenantContext();
        try (ThreadContext.Scope request = ThreadContext.open(); Ddd4jTenantContext.Scope ignored = context.open("request-tenant")) {
            ThreadContext.set(ContextConstants.PREPARING_SQL, "caller-sql");
            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> transactions.execute("trade-tenant", session -> {
                assertEquals("trade-tenant", context.getCurrentTenantId());
                assertTrue(!session.goods().findById(Long.MAX_VALUE).isPresent());
                assertNotEquals("caller-sql", ThreadContext.get(ContextConstants.PREPARING_SQL));
                throw new IllegalStateException("rollback");
            }));
            assertEquals("rollback", failure.getMessage());
            assertEquals("request-tenant", context.getCurrentTenantId());
            assertEquals("caller-sql", ThreadContext.get(ContextConstants.PREPARING_SQL));
        }
    }

    /**
     * 验证规格唯一键冲突会转成领域异常，并回滚同事务中的商品记录。
     */
    @Test
    void databaseTranslatesDuplicateSkuAndRollsBackItsParent() {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        TradeSession.Transactions transactions = CatalogDatabase.open(source);
        GoodsSku sku = GoodsSku.unlimited(tenant, "DUP", "Edition", 500L);
        GoodsSpu one = GoodsSpu.listPackage(tenant, "FIRST", "Book", 7L, sku);
        GoodsSpu duplicate = GoodsSpu.listPackage(tenant, "SECOND", "Another book", 7L, sku);
        transactions.execute(tenant, session -> session.goods().save(one));
        assertThrows(DuplicateTradeKey.class,
                () -> transactions.execute(tenant, session -> session.goods().save(duplicate)));
        assertThrows(NoSuchElementException.class,
                () -> transactions.execute(tenant, session -> session.goods().findByCode("SECOND")));
    }

    /**
     * 验证重复启动保留订单快照，且按租户隔离同业务编号的订单。
     *
     * @throws Exception 数据库表结构检查失败
     */
    @Test
    void startupAndRestartPreserveTenantScopedOrderSnapshots() throws Exception {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        String goods = "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n";
        String order = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2},{\"skuCode\":\"S1\",\"quantity\":1}]}\n";
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        assertSchema(source);
        assertEquals(201, api.createGoods(tenant, "G1", goods).getStatus());
        assertEquals(409, api.createGoods(tenant, "another", goods).getStatus());
        assertEquals(404, api.goods(tenant, "another").getStatus());
        Reply missingGoods = api.goods(tenant + "x", "G1");
        assertEquals(404, missingGoods.getStatus());
        assertEquals("记录不存在或规格在此门店不可售", missingGoods.getPayload().path("error").asText());
        JsonNode product = api.goods(tenant, "G1").getPayload();
        assertEquals(tenant, product.path("tenantId").asText());
        assertEquals("G1", product.path("spuCode").asText());
        assertEquals("PACKAGE", product.path("productKind").asText());
        assertEquals("APPROVED", product.path("reviewState").asText());
        assertEquals("UNLIMITED", product.at("/skus/0/stockMode").asText());
        assertEquals(1250, product.at("/skus/0/salePriceCent").asLong());
        assertEquals(404, api.placeOrder(tenant, "O1", order.replace(":7", ":8")).getStatus());
        assertEquals(404, api.order(tenant, "O1").getStatus());
        assertEquals(201, api.placeOrder(tenant, "O1", order).getStatus());
        assertEquals(409, api.placeOrder(tenant, "O1", order).getStatus());
        Reply adjusted = api.changePrices(tenant, "G1", "{\"prices\":{\"S1\":8}}");
        assertEquals(200, adjusted.getStatus());
        assertEquals(8, adjusted.getPayload().at("/skus/0/salePriceCent").asLong());
        CatalogApi restarted = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        JsonNode json = new ObjectMapper().readTree(restarted.order(tenant, "O1").getBody());
        assertEquals(3750, json.get("grossAmountCent").asLong());
        assertEquals("GROUP_BUY", json.path("orderKind").asText());
        assertEquals("AWAITING_PAYMENT", json.path("orderState").asText());
        assertEquals("PENDING", json.path("fulfillmentState").asText());
        assertEquals("NONE", json.path("refundState").asText());
        assertEquals("Lunch", json.at("/items/0/productNameSnapshot").asText());
        assertEquals(json.path("id").asLong(), json.at("/items/0/orderId").asLong());
        assertEquals(2, json.get("items").size());
        assertEquals(1250, json.at("/items/0/unitPriceCent").asLong());
        assertEquals(404, restarted.order(tenant + "x", "O1").getStatus());
    }

    /**
     * 验证写命令先提交交易事实，投影可直接从交易表重建快照。
     */
    @Test
    void catalogCommandsWriteBeforeProjectionAndProjectionRebuildsFromTradeTables() {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        CatalogCqrs cqrs = CatalogRuntime.cqrs(api, new DefaultCommandBus(ImmutableList.of(CatalogCqrs.executor(api))));
        assertEquals(201, cqrs.createGoods(tenant, "G1",
                "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
        assertEquals(201, cqrs.placeOrder(tenant, "O1", "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n").getStatus());
        Reply pending = cqrs.order(tenant, "O1");
        assertEquals(404, pending.getStatus());
        assertEquals("订单尚未投影", pending.getPayload().path("error").asText());
        assertEquals(404, cqrs.project(tenant + "x", "O1").getStatus());
        Reply projected = cqrs.project(tenant, "O1");
        assertEquals(200, projected.getStatus());
        assertEquals(api.order(tenant, "O1").getPayload(), projected.getPayload());
        assertEquals(2500, cqrs.order(tenant, "O1").getPayload().path("grossAmountCent").asInt());

        CatalogApi restarted = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        CatalogCqrs rebuilt = CatalogRuntime.cqrs(restarted, new DefaultCommandBus(ImmutableList.of(CatalogCqrs.executor(restarted))));
        assertEquals(404, rebuilt.order(tenant, "O1").getStatus());
        assertEquals(200, rebuilt.project(tenant, "O1").getStatus());
        assertEquals(cqrs.order(tenant, "O1").getPayload(), rebuilt.order(tenant, "O1").getPayload());
    }

    /**
     * 验证<code>order.getOrderState()</code> 等于 <code>"CONFIRMED"</code>，<code>api.confirmPayment(tenant + "x", "O1", 2500L).getStatus()</code> 等于 <code>404</code>，<code>api.confirmPayment(tenant, "O1", 2499L).getStatus()</code> 等于 <code>409</code>。
     */
    @Test
    void paymentUpdatesTradeFactsAndPreservesTheOriginalSnapshot() {
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        TradeSession.Transactions committed = CatalogDatabase.open(source);
        List<DomainEvent<?>> published = new ArrayList<>();
        CatalogApi api = CatalogRuntime.start(source, new DomainEventPublisher() {
            @Override
            public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                if (event instanceof TradeOrderPaymentConfirmed) {
                    TradeOrderPaymentConfirmed payment = (TradeOrderPaymentConfirmed) event;
                    TradeOrder order = committed.execute(payment.getTenantId(),
                            session -> session.orders().findByOrderNo(payment.getOrderNo()));
                    assertEquals("CONFIRMED", order.getOrderState());
                }
                published.add(event);
            }
        });
        String tenant = UUID.randomUUID().toString();
        tenant = tenant.substring(0, 24);
        assertEquals(201, api.createGoods(tenant, "G1", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
        assertEquals(201, api.placeOrder(tenant, "O1", "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n").getStatus());
        assertEquals(404, api.confirmPayment(tenant + "x", "O1", 2500L).getStatus());
        assertEquals(409, api.confirmPayment(tenant, "O1", 2499L).getStatus());
        assertEquals("AWAITING_PAYMENT", api.order(tenant, "O1").getPayload().path("orderState").asText());
        Reply result = api.confirmPayment(tenant, "O1", 2500L);
        assertEquals(200, result.getStatus());
        assertEquals("CONFIRMED", result.getPayload().path("orderState").asText());
        assertEquals(2500, result.getPayload().path("paidAmountCent").asLong());
        assertFalse(result.getPayload().path("paidTime").isNull());
        assertEquals(1250, result.getPayload().at("/items/0/unitPriceCent").asLong());
        assertEquals(result.getPayload(), api.confirmPayment(tenant, "O1", 2500L).getPayload());
        assertEquals(409, api.confirmPayment(tenant, "O1", 2501L).getStatus());
        assertEquals(2, published.size());
        assertEquals("TradeOrderPlaced", published.get(0).getClass().getSimpleName());
        TradeOrderPaymentConfirmed event = (TradeOrderPaymentConfirmed) published.get(1);
        assertEquals(tenant, event.getTenantId());
        assertEquals("O1", event.getOrderNo());
        assertEquals(2500, event.getPaidAmountCent());
    }

    /**
     * 支付已提交后通知失败，同金额重试读取已支付快照且不会再次发布支付事件。
     */
    @Test
    void paymentRetryAfterPostCommitPublicationFailureDoesNotPublishTwice() {
        String tenant = UUID.randomUUID().toString().substring(0, 24);
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        List<DomainEvent<?>> paymentNotifications = new ArrayList<>();
        CatalogApi api = CatalogRuntime.start(source, new DomainEventPublisher() {
            @Override
            public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                if (event instanceof TradeOrderPaymentConfirmed) {
                    paymentNotifications.add(event);
                    throw new IllegalStateException("payment notification failed after commit");
                }
            }
        });
        assertEquals(201, api.createGoods(tenant, "G1",
                        "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}")
                .getStatus());
        assertEquals(201, api.placeOrder(tenant, "O1",
                "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}").getStatus());

        assertEquals(409, api.confirmPayment(tenant, "O1", 2499L).getStatus());
        assertEquals("AWAITING_PAYMENT", api.order(tenant, "O1").getPayload().path("orderState").asText());
        assertEquals(0, paymentNotifications.size());
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> api.confirmPayment(tenant, "O1", 2500L));
        assertEquals("payment notification failed after commit", failure.getMessage());

        CatalogApi reader = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        assertEquals("CONFIRMED", reader.order(tenant, "O1").getPayload().path("orderState").asText());
        assertEquals(2500, reader.order(tenant, "O1").getPayload().path("paidAmountCent").asLong());
        assertEquals(200, api.confirmPayment(tenant, "O1", 2500L).getStatus());
        assertEquals(reader.order(tenant, "O1").getPayload(), api.confirmPayment(tenant, "O1", 2500L).getPayload());
        assertEquals(1, paymentNotifications.size());
    }

    /**
     * 验证取消和履约分别修改对应状态字段。
     */
    @Test
    void cancellationAndFulfillmentUseTheSeparateTradeStates() {
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        String tenant = UUID.randomUUID().toString().substring(0, 20);
        assertEquals(201, api.createGoods(tenant, "G1", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
        String purchase = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":1}]}\n";
        assertEquals(201, api.placeOrder(tenant, "CANCEL", purchase).getStatus());
        assertEquals(409, api.fulfillOrder(tenant, "CANCEL").getStatus());
        Reply cancelled = api.cancelOrder(tenant, "CANCEL");
        assertEquals("CANCELLED", cancelled.getPayload().path("orderState").asText());
        assertEquals("NONE", cancelled.getPayload().path("refundState").asText());
        assertEquals(409, api.confirmPayment(tenant, "CANCEL", 1250L).getStatus());

        assertEquals(201, api.placeOrder(tenant, "FULFILL", purchase).getStatus());
        assertEquals(200, api.confirmPayment(tenant, "FULFILL", 1250L).getStatus());
        Reply fulfilled = api.fulfillOrder(tenant, "FULFILL");
        assertEquals("CONFIRMED", fulfilled.getPayload().path("orderState").asText());
        assertEquals("FULFILLED", fulfilled.getPayload().path("fulfillmentState").asText());
        assertEquals(409, api.cancelOrder(tenant, "FULFILL").getStatus());
        assertEquals(404, api.fulfillOrder(tenant + "x", "FULFILL").getStatus());
    }


    /**
     * 交易筛选必须保留调用方的 OR 组，不能只执行租户和活动行筛选。
     */
    @Test
    void excludesRowsOutsideTheRequestedAlternatives() {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        CatalogDatabase.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
                .execute(tenant, session -> {
                    session.goods().save(GoodsSpu.listPackage(tenant, "P", "Lunch", 7L,
                            GoodsSku.unlimited(tenant, "S", "Pack", 500L)));
                    GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
                    query.ors("spuCode", "other", "spuName", "Dinner");
                    assertTrue(session.goods().findList(query).isEmpty());
                    query.ors("spuCode", "other", "spuName", "Lunch");
                    assertEquals(1, session.goods().findList(query).size());
                    return null;
                });
    }

    /**
     * 以当前宿主的真实适配器执行同一组聚合仓储契约。
     */
    @Test
    void verifiesAggregatePersistenceContract() {
        try (TradeSession.Transactions transactions = CatalogDatabase.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())) {
            CatalogPersistenceAssertions.verify(transactions);
        }
    }

    /**
     * 关闭首次处理入口，重启后仍能原样重放，且不回写履约或取消状态。
     */
    @Test
    void replaysOriginalPaymentAfterRestartAndSubsequentChanges() {
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        String tenant = UUID.randomUUID().toString().substring(0, 24);
        String body = "{\"paidAmountCent\":1250}";
        List<DomainEvent<?>> events = new ArrayList<>();
        DomainEventPublisher publisher = new DomainEventPublisher() {
            @Override
            public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                events.add(event);
            }
        };
        for (String number : ImmutableList.of("fulfilled", "cancelled")) {
            String key = "receipt-" + number;
            JsonNode first;
            try (CatalogApi api = CatalogRuntime.start(source, publisher)) {
                if ("fulfilled".equals(number)) {
                    assertEquals(201, api.createGoods(tenant, "G1", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
                }
                assertEquals(201, api.placeOrder(tenant, number, "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":1}]}\n").getStatus());
                first = api.confirmPayment(key, tenant, number, body).getPayload();
                assertEquals("CONFIRMED", first.path("orderState").asText());
                assertFalse(first.has("paymentKeyHash"));
                assertFalse(first.has("paymentConfirmedBy"));
                assertFalse(first.has("paymentConfirmedTime"));
                assertEquals(200, ("fulfilled".equals(number) ? api.fulfillOrder(tenant, number)
                        : api.cancelOrder(tenant, number)).getStatus());
            }
            int count = events.size();
            try (CatalogApi api = CatalogRuntime.start(source, publisher)) {
                JsonNode latest = api.order(tenant, number).getPayload();
                assertNotEquals(first, latest);
                assertEquals(first, api.confirmPayment(key, tenant, number, body).getPayload());
                assertEquals(409, api.confirmPayment(key + "-another", tenant, number, body).getStatus());
                assertEquals(409, api.confirmPayment(key, tenant, number, body.replace("1250", "1251")).getStatus());
                assertEquals(latest, api.order(tenant, number).getPayload());
                assertEquals(count, events.size());
            }
        }
    }

    /**
     * 迁移前已确认的记录不伪造支付请求键，列集不完整时不得继续启动。
     */
    @Test
    void distinguishesLegacyReceiptsFromAnIncompleteMigration() {
        assertEquals(1, CatalogSchema.paymentMigration(0).size());
        assertTrue(CatalogSchema.paymentMigration(3).isEmpty());
        assertThrows(IllegalStateException.class, () -> CatalogSchema.paymentMigration(1));
        assertThrows(IllegalStateException.class, () -> CatalogSchema.paymentMigration(2));
        assertThrows(IllegalStateException.class, () -> CatalogSchema.paymentMigration(-1));
        TradeOrderItem line = TradeOrderItem.builder().id(6L).orderId(1L).lineNo(1).skuId(4L)
                .tenantId("old").unitPriceCent(250L).quantity(1L).build();
        LocalDateTime paidAt = LocalDateTime.of(2026, 12, 1, 10, 0);
        TradeOrder confirmed = TradeOrder.restore(1L, "old", "O", "GROUP_BUY", "VOUCHER", 7L, null,
                "CONFIRMED", "PENDING", "NONE", null, paidAt, 250L, null,
                250L, null, null, null, 0L, null, 7L, paidAt, 0, ImmutableList.of(line));
        assertSame(confirmed, confirmed.confirmPayment(250L, paidAt.plusDays(1), "retry"));
        assertThrows(TradeOrderStateConflict.class, () -> confirmed.fulfill().confirmPayment(250L, paidAt, "retry"));
        assertThrows(TradeOrderStateConflict.class, () -> TradeOrder.restore(1L, "old", "O", "GROUP_BUY",
                "VOUCHER", 7L, null, "CONFIRMED", "PENDING", "NONE", null, paidAt, 250L, null, 250L,
                null, 7L, paidAt, 0L, null, 7L, paidAt, 0, ImmutableList.of(line)));
    }
}
