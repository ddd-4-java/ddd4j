package io.ddd4j.sample.spring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.annotation.BusinessType;
import io.ddd4j.core.cqrs.readmodel.ViewManager;
import io.ddd4j.core.ddd.event.NoopDomainEventPublisher;
import io.ddd4j.sample.adapter.http.spring.TradeOperationInterceptor;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.spring.adapter.web.controller.CatalogTradeController;
import io.ddd4j.sample.testkit.http.HttpClient;
import io.ddd4j.sample.testkit.http.HttpRequest;
import io.ddd4j.sample.testkit.http.HttpResponse;
import io.ddd4j.sample.testkit.http.ServletTestServer;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实际随机端口 MVC 验证默认订单契约及可选能力缺省边界。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class SpringOrderHttpTest {
    /**
     * 为当前集成测试提供独立 MySQL 服务的容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    private static ServletTestServer start() {
        return ServletTestServer.start("", MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword(), null);
    }

    /**
     * 读取 <code>response</code> 供当前测试使用。
     *
     * @param server     当前框架保存请求或运行时状态的上下文
     * @param tenant     当前请求的数据租户
     * @param method     发给被测服务的 HTTP 方法
     * @param path       测试请求的资源路径或待访问文件路径
     * @param status     当前 HTTP 或业务流程的状态
     * @param body       当前请求或响应中要读取的正文
     * @param paymentKey 支付请求携带的幂等键，留空时省略请求头
     * @return 当前测试使用的结果，取自 <code>response</code>
     */
    private static HttpResponse<String> request(ServletTestServer server, String tenant, String method,
                                                String path, int status, String body, String... paymentKey) {
        int port = server.port();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header("X-Tenant-Id", tenant).header("X-Language", "fr-CA")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (paymentKey.length > 0) {
            builder.header("Idempotency-Key", paymentKey[0]);
        }
        HttpRequest req = builder.build();
        try {
            HttpResponse<String> response = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            assertEquals(status, response.statusCode(), response.body());
            return response;
        } catch (java.io.IOException failure) {
            throw new AssertionError(failure);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static JsonNode check(ServletTestServer server, String tenant, String method, String path,
                                  int status, String body, String... key) throws Exception {
        String text = request(server, tenant, method, path, status, body, key).body();
        JsonNode result = new ObjectMapper().readTree(text);
        assertEquals(status < 400 ? 200 : status, result.path("code").asInt(), text);
        assertTrue(result.has("msg"), text);
        return result.path("data");
    }

    /**
     * 通过真实 HTTP 校验交易、事件线程、租户隔离及重启复读。
     */
    @Test
    void mvc() throws Exception {
        JsonNode receipt;
        String tenantId = UUID.randomUUID().toString().substring(0, 20);
        try (ServletTestServer server = start()) {
            ConfigurableApplicationContext context = server.context();
            assertEquals(context, server.mvc().getParent());
            assertEquals(0, context.getBeanNamesForType(CatalogTradeController.class).length);
            assertTrue(!server.mvc().containsLocalBean("catalogApi"));
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.command.CommandExecutor.class).length);
            assertEquals(0, context.getBeanNamesForType(ViewManager.class).length);
            assertTrue(!context.containsBean("nativeWebFluxLocaleContextResolver"));
            assertTrue(!context.containsBean("sampleReactiveConfiguration"));
            request(server, tenantId, "GET", "/auth/me", 404, "");
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.eventstore.EventStore.class).length);
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.subject.SubjectProvider.class).length);
            AtomicReference<String> paymentThread = new AtomicReference<>();
            context.addApplicationListener(event -> {
                if (event instanceof PayloadApplicationEvent<?>
                        && ((PayloadApplicationEvent<?>) event).getPayload() instanceof TradeOrderPaymentConfirmed) {
                    paymentThread.set(Thread.currentThread().getName());
                }
            });
            request(server, tenantId, "POST", "/api/goods/LUNCH", 201, """
                    {"spuName":"Lunch","skuCode":"S1","skuName":"Weekday","salePriceCent":1250,"shopId":7}
                    """);
            request(server, tenantId, "GET", "/api/goods/LUNCH", 200, "");
            request(server, tenantId, "POST", "/api/orders/T001", 201, """
                    {"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}
                    """);
            request(server, tenantId, "POST", "/api/orders/T001/payment", 400, "{\"paidAmountCent\":2500}");
            receipt = check(server, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            request(server, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            assertTrue(server.mvc().getBeansOfType(Object.class).values().stream()
                    .noneMatch(bean -> bean.getClass().getSimpleName().equals("ReactiveCatalogTradeController")));
            assertEquals(1, server.mvc().getBeanNamesForType(CatalogTradeController.class).length);
            assertTrue(String.valueOf(paymentThread.get()).contains("http-"),
                    "MVC 的同步 JPA 调用须使用 Servlet 工作线程，实际线程为 " + paymentThread.get());
            assertTrue(request(server, tenantId, "POST", "/api/orders/T001/fulfill", 200, "{}")
                    .body().contains("FULFILLED"));
            request(server, tenantId, "POST", "/api/orders/T002", 201, """
                    {"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}
                    """);
            assertTrue(request(server, tenantId, "POST", "/api/orders/T002/cancel", 200, "{}")
                    .body().contains("CANCELLED"));
            // 另开 JPA 工厂复读同一套四表，验证两种宿主写出的数据可互读。
            try (CatalogService catalog = new CatalogService(CatalogDatabase.open(MYSQL.getJdbcUrl(),
                    MYSQL.getUsername(), MYSQL.getPassword()), NoopDomainEventPublisher.INSTANCE, java.time.Clock.systemUTC())) {
                TradeOrderQuery orders = new TradeOrderQuery(tenantId, null);
                orders.eq(TradeOrder::getShopId, 7L);
                orders.in(TradeOrder::getOrderNo, java.util.Arrays.asList("T001", "T002"));
                orders.orderByDesc(TradeOrder::getOrderNo);
                assertEquals(java.util.Arrays.asList("T002", "T001"), catalog.listOrders(orders).stream()
                        .map(TradeOrder::getOrderNo).collect(java.util.stream.Collectors.toList()));
                TradeOrderQuery excluded = new TradeOrderQuery(tenantId, "T002");
                excluded.eq(TradeOrder::getOrderNo, "T001");
                org.junit.jupiter.api.Assertions.assertThrows(java.util.NoSuchElementException.class,
                        () -> catalog.order(excluded));
                GoodsSpuQuery goods = new GoodsSpuQuery(tenantId, null);
                goods.likeRight(GoodsSpu::getSpuName, "Lun");
                goods.orderByAsc(GoodsSpu::getSpuCode);
                assertEquals("LUNCH", catalog.listGoods(goods).get(0).getSpuCode());
                GoodsSpuQuery outside = new GoodsSpuQuery(tenantId + "-other", null);
                outside.ignoreTenantId();
                assertTrue(catalog.listGoods(outside).isEmpty());
            }
            request(server, tenantId + "-outside", "GET", "/api/orders/T001", 404, "");
            request(server, tenantId, "POST", "/orders", 404, "{}");
        }
        try (ServletTestServer reopened = start()) {
            assertEquals(receipt, check(reopened, tenantId, "POST", "/api/orders/T001/payment",
                    200, "{\"paidAmountCent\":2500}", "checkout-confirmation"));
            check(reopened, tenantId, "POST", "/api/orders/T001/payment",
                    409, "{\"paidAmountCent\":2500}", "other-key");
            assertEquals("FULFILLED", check(reopened, tenantId, "GET", "/api/orders/T001", 200, "")
                    .path("fulfillmentState").asText());
            HttpResponse<String> result = request(reopened, tenantId, "GET", "/api/orders/T001", 200, "");
            org.junit.jupiter.api.Assertions.assertTrue(result.body().contains("\"paidAmountCent\":2500"), result.body());
        }
    }

    /**
     * 通过真实 HTTP 调整规格，验证事务、缓存、分页以及订单成交快照。
     */
    @Test
    void managesCatalogThroughTypedMvcResponses() throws Exception {
        String tenant = "shop-test";
        String create = """
                {"spuName":"Lunch","skuCode":"S1","skuName":"Monday","salePriceCent":1250,"shopId":7}
                """;
        String order = """
                {"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}
                """;
        String goods = "/api/goods/G";
        try (ServletTestServer server = start()) {
            BlockingQueue<TradeOperationInterceptor.Operation> prices = new LinkedBlockingQueue<>();
            server.context().addApplicationListener(event -> {
                if (event instanceof PayloadApplicationEvent<?>) {
                    Object payload = ((PayloadApplicationEvent<?>) event).getPayload();
                    if (payload instanceof TradeOperationInterceptor.Operation) {
                        TradeOperationInterceptor.Operation operation = (TradeOperationInterceptor.Operation) payload;
                        if ("规格调价".equals(operation.getBusiness())) {
                            prices.add(operation);
                        }
                    }
                }
            });
            check(server, tenant, "POST", goods, 201, create, "new-goods");
            check(server, tenant, "POST", goods, 409, create, "new-goods");
            check(server, "other", "POST", goods, 201, create, "new-goods");
            check(server, tenant, "POST", "/api/orders/OLD", 201, order);
            assertEquals("Lunch", check(server, tenant, "GET", goods, 200, "").path("spuName").asText());
            check(server, tenant, "PUT", goods, 200, "{\"spuName\":\"New lunch\"}");
            check(server, tenant, "PUT", "/api/goods/missing", 404, "{\"spuName\":\"X\"}");
            check(server, tenant, "POST", goods + "/skus", 200, """
                    {"skus":[{"skuCode":"S2","skuName":"Tuesday","salePriceCent":900}]}
                    """);
            check(server, tenant, "PUT", goods + "/skus/prices", 200, "{\"prices\":{\"S1\":1600,\"S2\":800}}");
            TradeOperationInterceptor.Operation logged = prices.poll(5, TimeUnit.SECONDS);
            assertEquals("catalog", logged.getModule());
            assertEquals("规格调价", logged.getBusiness());
            assertEquals(BusinessType.UPDATE, logged.getType());
            assertEquals(tenant, logged.getTenantId());
            assertEquals(200, logged.getStatus());
            check(server, tenant, "PUT", goods + "/skus/prices", 404, "{\"prices\":{\"S1\":20,\"missing\":50}}");
            assertEquals(404, prices.poll(5, TimeUnit.SECONDS).getStatus());
            JsonNode detail = check(server, tenant, "GET", goods, 200, "");
            assertEquals(2, detail.path("skus").size());
            assertEquals("New lunch", detail.path("spuName").asText());
            assertEquals("Lunch", check(server, "other", "GET", goods, 200, "").path("spuName").asText());
            assertEquals(1, check(server, tenant, "POST", "/api/goods/query/batch", 200, "[\"G\",\"missing\"]").size());
            assertEquals(1, check(server, tenant, "GET", "/api/goods?name=lunch&page=1&size=1", 200, "").path("total").asInt());
            check(server, tenant, "GET", "/api/goods?size=0", 400, "");
            check(server, tenant, "POST", "/api/orders/NEW", 201, order);
            assertEquals(3200, check(server, tenant, "GET", "/api/orders/NEW", 200, "").path("grossAmountCent").asInt());
            JsonNode old = check(server, tenant, "GET", "/api/orders/OLD", 200, "");
            assertEquals(2500, old.path("grossAmountCent").asInt());
            assertEquals("Lunch", old.at("/items/0/productNameSnapshot").asText());
            JsonNode page = check(server, tenant, "GET", "/api/orders?state=AWAITING_PAYMENT&page=2&size=1", 200, "");
            assertEquals(2, page.path("total").asInt());
            assertEquals(1, page.at("/records/0/items").size());
            check(server, tenant, "DELETE", goods + "/skus/S2", 200, "");
            check(server, tenant, "PUT", goods + "/sale", 200, "{\"onSale\":false}");
            check(server, tenant, "POST", "/api/orders/NO", 404, order);
            check(server, tenant, "PUT", goods + "/sale", 200, "{\"onSale\":true}");
            check(server, tenant, "DELETE", goods, 200, "");
            check(server, tenant, "GET", goods, 404, "");
            check(server, tenant, "GET", "/api/orders/OLD", 200, "");
            check(server, "other", "GET", goods, 200, "");
        }
    }
}
