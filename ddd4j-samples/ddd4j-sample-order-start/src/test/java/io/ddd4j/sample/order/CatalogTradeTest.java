package io.ddd4j.sample.order;

import java.sql.PreparedStatement;
import java.sql.Connection;
import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.data.mybatis.context.Ddd4jTenantContext;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.core.ddd.event.NoopDomainEventPublisher;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.order.adapter.http.CatalogApi;
import io.ddd4j.sample.order.adapter.http.CatalogCqrs;
import io.ddd4j.sample.order.adapter.http.Reply;
import io.ddd4j.sample.order.domain.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.order.domain.exception.DuplicateTradeKey;
import io.ddd4j.sample.order.domain.model.GoodsSku;
import io.ddd4j.sample.order.domain.model.GoodsSpu;
import io.ddd4j.sample.order.infrastructure.CatalogDatabase;
import io.ddd4j.sample.order.start.CatalogRuntime;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
     * 验证 MyBatis 事务把业务租户传给 DDD4J，并在异常后恢复请求租户。
     */
    @Test
    void catalogTransactionScopesAndRestoresTenant() {
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        val transactions = CatalogDatabase.open(source);
        val context = new Ddd4jTenantContext();
        try (ThreadContext.Scope request = ThreadContext.open(); val ignored = context.open("request-tenant")) {
            ThreadContext.set(ContextConstants.PREPARING_SQL, "caller-sql");
            val failure = assertThrows(IllegalStateException.class, () -> transactions.execute("trade-tenant", session -> {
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
        try (Connection connection = source.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT TABLE_NAME, COLUMN_COMMENT\nFROM information_schema.COLUMNS\nWHERE TABLE_SCHEMA = DATABASE()\n");
             val result = statement.executeQuery()) {
            while (result.next()) {
                assertTrue(StrKit.hasText(result.getString("COLUMN_COMMENT")), result.getString("TABLE_NAME"));
                counts.merge(result.getString("TABLE_NAME"), 1, Integer::sum);
            }
        }
        assertEquals(ImmutableMap.of("goods_spu", 17, "goods_sku", 14, "trade_order", 20, "trade_order_item", 14), counts);
    }

    /**
     * 验证规格唯一键冲突会转成领域异常，并回滚同事务中的商品记录。
     */
    @Test
    void databaseTranslatesDuplicateSkuAndRollsBackItsParent() {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        val transactions = CatalogDatabase.open(source);
        val sku = GoodsSku.unlimited(tenant, "DUP", "Edition", 500L);
        val one = GoodsSpu.listPackage(tenant, "FIRST", "Book", 7L, sku);
        val duplicate = GoodsSpu.listPackage(tenant, "SECOND", "Another book", 7L, sku);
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
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        assertSchema(source);
        assertEquals(201, api.createGoods(tenant, "G1", goods).getStatus());
        assertEquals(409, api.createGoods(tenant, "another", goods).getStatus());
        assertEquals(404, api.goods(tenant, "another").getStatus());
        Reply missingGoods = api.goods(tenant + "x", "G1");
        assertEquals(404, missingGoods.getStatus());
        assertEquals("记录不存在或规格在此门店不可售", missingGoods.getPayload().path("error").asText());
        val product = api.goods(tenant, "G1").getPayload();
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
        try (Connection c = source.getConnection();
             PreparedStatement statement = c.prepareStatement("UPDATE goods_sku SET sale_price_cent=8 WHERE tenant_id=? AND sku_code='S1'")) {
            statement.setString(1, tenant);
            assertEquals(1, statement.executeUpdate());
        }
        CatalogApi restarted = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        val json = new ObjectMapper().readTree(restarted.order(tenant, "O1").getBody());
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
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        val cqrs = new CatalogCqrs(api, new DefaultCommandBus(ImmutableList.of(CatalogCqrs.executor(api))));
        assertEquals(201, cqrs.createGoods(tenant, "G1",
                "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
        assertEquals(201, cqrs.placeOrder(tenant, "O1", "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n").getStatus());
        Reply pending = cqrs.order(tenant, "O1");
        assertEquals(404, pending.getStatus());
        assertEquals("订单尚未投影", pending.getPayload().path("error").asText());
        assertEquals(404, cqrs.project(tenant + "x", "O1").getStatus());
        val projected = cqrs.project(tenant, "O1");
        assertEquals(200, projected.getStatus());
        assertEquals(api.order(tenant, "O1").getPayload(), projected.getPayload());
        assertEquals(2500, cqrs.order(tenant, "O1").getPayload().path("grossAmountCent").asInt());

        CatalogApi restarted = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        val rebuilt = new CatalogCqrs(restarted, new DefaultCommandBus(ImmutableList.of(CatalogCqrs.executor(restarted))));
        assertEquals(404, rebuilt.order(tenant, "O1").getStatus());
        assertEquals(200, rebuilt.project(tenant, "O1").getStatus());
        assertEquals(cqrs.order(tenant, "O1").getPayload(), rebuilt.order(tenant, "O1").getPayload());
    }

    /**
     * 验证<code>order.getOrderState()</code> 等于 <code>"CONFIRMED"</code>，<code>api.confirmPayment(tenant + "x", "O1", 2500L).getStatus()</code> 等于 <code>404</code>，<code>api.confirmPayment(tenant, "O1", 2499L).getStatus()</code> 等于 <code>409</code>。
     */
    @Test
    void paymentUpdatesTradeFactsAndPreservesTheOriginalSnapshot() {
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        val committed = CatalogDatabase.open(source);
        List<DomainEvent<?>> published = new ArrayList<>();
        CatalogApi api = CatalogRuntime.start(source, new DomainEventPublisher() {
            @Override
            public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                if (event instanceof TradeOrderPaymentConfirmed) {
                    TradeOrderPaymentConfirmed payment = (TradeOrderPaymentConfirmed) event;
                    val order = committed.execute(payment.getTenantId(),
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
        val result = api.confirmPayment(tenant, "O1", 2500L);
        assertEquals(200, result.getStatus());
        assertEquals("CONFIRMED", result.getPayload().path("orderState").asText());
        assertEquals(2500, result.getPayload().path("paidAmountCent").asLong());
        assertFalse(result.getPayload().path("paidTime").isNull());
        assertEquals(1250, result.getPayload().at("/items/0/unitPriceCent").asLong());
        assertEquals(result.getPayload(), api.confirmPayment(tenant, "O1", 2500L).getPayload());
        assertEquals(409, api.confirmPayment(tenant, "O1", 2501L).getStatus());
        assertEquals(2, published.size());
        assertEquals("TradeOrderPlaced", published.get(0).getClass().getSimpleName());
        val event = (TradeOrderPaymentConfirmed) published.get(1);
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
        val source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        CatalogApi api = CatalogRuntime.start(source, new NoopDomainEventPublisher());
        String tenant = UUID.randomUUID().toString().substring(0, 20);
        assertEquals(201, api.createGoods(tenant, "G1", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n").getStatus());
        String purchase = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":1}]}\n";
        assertEquals(201, api.placeOrder(tenant, "CANCEL", purchase).getStatus());
        assertEquals(409, api.fulfillOrder(tenant, "CANCEL").getStatus());
        val cancelled = api.cancelOrder(tenant, "CANCEL");
        assertEquals("CANCELLED", cancelled.getPayload().path("orderState").asText());
        assertEquals("NONE", cancelled.getPayload().path("refundState").asText());
        assertEquals(409, api.confirmPayment(tenant, "CANCEL", 1250L).getStatus());

        assertEquals(201, api.placeOrder(tenant, "FULFILL", purchase).getStatus());
        assertEquals(200, api.confirmPayment(tenant, "FULFILL", 1250L).getStatus());
        val fulfilled = api.fulfillOrder(tenant, "FULFILL");
        assertEquals("CONFIRMED", fulfilled.getPayload().path("orderState").asText());
        assertEquals("FULFILLED", fulfilled.getPayload().path("fulfillmentState").asText());
        assertEquals(409, api.cancelOrder(tenant, "FULFILL").getStatus());
        assertEquals(404, api.fulfillOrder(tenant + "x", "FULFILL").getStatus());
    }

}
