package io.ddd4j.sample.spring.cqrs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.metrics.OpenTelemetryProjectionMetrics;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.spring.cqrs.projection.SpringOrderProjection;
import io.ddd4j.sample.testkit.http.HttpClient;
import io.ddd4j.sample.testkit.http.HttpRequest;
import io.ddd4j.sample.testkit.http.HttpResponse;
import io.ddd4j.sample.testkit.http.ServletTestServer;
import io.ddd4j.spring.command.SpringCommandBus;
import org.junit.jupiter.api.Test;
import org.springframework.context.PayloadApplicationEvent;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过 <code>start()</code>、<code>app.context().addApplicationListener()</code>、<code>payload.getPayload()</code> 验证 <code>SpringCatalogCqrsHttp</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class SpringCatalogCqrsHttpTest {
    /**
     * 为当前集成测试提供独立 MySQL 服务的容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    /**
     * 发送合同测试请求的 HTTP 客户端。
     */
    private final HttpClient http = HttpClient.newHttpClient();
    /**
     * 负责转换测试或协议正文中 JSON 数据的 Jackson 映射器。
     */
    private final ObjectMapper json = new ObjectMapper();
    /**
     * 业务数据或认证请求所属的测试租户。
     */
    private final String tenant = UUID.randomUUID().toString().substring(0, 20);

    /**
     * 验证<code>app.context().getBeansOfType(CommandBus.class).size()</code> 等于 <code>1</code>，<code>events.size()</code> 等于 <code>1</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void nativeBusCommitsPaymentAndReopenedViewRebuildsFromFourTables() throws Exception {
        try (ServletTestServer app = start()) {
            CopyOnWriteArrayList<TradeOrderPaymentConfirmed> events = new CopyOnWriteArrayList<>();
            app.context().addApplicationListener(event -> {
                if (event instanceof PayloadApplicationEvent<?>
                        && ((PayloadApplicationEvent<?>) event).getPayload() instanceof TradeOrderPaymentConfirmed) {
                    TradeOrderPaymentConfirmed confirmed = (TradeOrderPaymentConfirmed) ((PayloadApplicationEvent<?>) event).getPayload();
                    events.add(confirmed);
                }
            });
            assertEquals(1, app.context().getBeansOfType(CommandBus.class).size());
            assertInstanceOf(SpringCommandBus.class, app.context().getBean(CommandBus.class));
            expect(app, "POST", "/orders", "{}", 404);
            expect(app, "POST", "/orders/catalog/goods/LUNCH", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n", 201);
            expect(app, "POST", "/orders/catalog/orders/T001", "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n", 201);
            expect(app, "GET", "/orders/catalog/orders/T001", null, 404);
            expect(app, "POST", "/orders/catalog/orders/T001/payment", "{\"paidAmountCent\":2499}", 409);
            expect(app, "POST", "/orders/catalog/orders/T001/payment", "{\"paidAmountCent\":2500}", 200);
            expect(app, "POST", "/orders/catalog/orders/T001/payment", "{\"paidAmountCent\":2500}", 200);
            assertEquals(1, events.size());
            assertEquals(2500, events.get(0).getPaidAmountCent());
            verifyProjection(app);
            assertEquals(2, app.context().getBean(SpringOrderProjection.class).position(tenant, "T001"));
        }
        try (ServletTestServer reopened = start()) {
            expect(reopened, "GET", "/orders/catalog/orders/T001", null, 404);
            verifyProjection(reopened);
            assertEquals(0, reopened.context().getBean(SpringOrderProjection.class).position(tenant, "T001"));
        }
    }

    /**
     * 检查提交前后查询与投影的可见性，拒绝错误金额，按订单独立推进检查点。
     *
     * @throws Exception 若启动容器或调用 HTTP 失败
     */
    @Test
    void committedChangesAdvanceOnlyTheRequestedOrder() throws Exception {
        try (ServletTestServer app = start()) {
            SpringOrderProjection projection = app.context().getBean(SpringOrderProjection.class);
            assertEquals(1, app.context().getBeansOfType(OpenTelemetryProjectionMetrics.class).size());
            expect(app, "POST", "/orders/catalog/goods/LUNCH", "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n", 201);
            for (String number : ImmutableList.of("T001", "T002")) {
                expect(app, "POST", "/orders/catalog/orders/" + number, "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n", 201);
                assertEquals(0, projection.position(tenant, number));
            }
            expect(app, "POST", "/orders/catalog/projections/orders/T001", null, 200);
            assertEquals(1, projection.position(tenant, "T001"));
            assertEquals(0, projection.position(tenant, "T002"));
            assertEquals(0, projection.position(tenant + "-other", "T001"));
            expect(app, "GET", "/orders/catalog/orders/T002", null, 404);
            expect(app, "POST", "/orders/catalog/orders/T001/payment", "{\"paidAmountCent\":2499}", 409);
            expect(app, "POST", "/orders/catalog/orders/T001/payment", "{\"paidAmountCent\":2500}", 200);
            JsonNode stale = json.readTree(expect(app, "GET", "/orders/catalog/orders/T001", null, 200));
            assertEquals("AWAITING_PAYMENT", stale.at("/data/orderState").asText());
            verifyProjection(app);
            assertEquals(2, projection.position(tenant, "T001"));
            verifyProjection(app);
            assertEquals(2, projection.position(tenant, "T001"));
        }
    }

    /**
     * 验证缺失订单的支付和快照重建都返回 404，且读取仍然没有投影。
     *
     * @throws Exception 测试服务器请求或响应解析失败
     */
    @Test
    void missingOrderCommandsDoNotCreateAProjection() throws Exception {
        try (ServletTestServer app = start()) {
            expect(app, "POST", "/orders/catalog/orders/ABSENT/payment", "{\"paidAmountCent\":2500}", 404);
            expect(app, "POST", "/orders/catalog/projections/orders/ABSENT", null, 404);
            String response = expect(app, "GET", "/orders/catalog/orders/ABSENT", null, 404);
            assertEquals("订单尚未投影", json.readTree(response).path("msg").asText());
        }
    }

    /**
     * 调用 <code>expect()</code>、<code>json.readTree()</code>、<code>order.path()</code> 执行当前夹具操作。
     *
     * @param app 传给 <code>expect()</code> 的 <code>ServletTestServer</code> 输入
     * @throws Exception 处理测试数据的序列化时失败
     */
    private void verifyProjection(ServletTestServer app) throws Exception {
        expect(app, "POST", "/orders/catalog/projections/orders/T001", null, 200);
        JsonNode order = json.readTree(expect(app, "GET", "/orders/catalog/orders/T001", null, 200)).path("data");
        assertEquals("CONFIRMED", order.path("orderState").asText());
        assertEquals(2500, order.path("paidAmountCent").asLong());
        assertEquals(1250, order.at("/items/0/unitPriceCent").asLong());
    }

    /**
     * 通过 ServletTestServer 启动实际 Servlet 容器，连接本次测试的 MySQL 实例。
     *
     * @return 提供给后续契约断言的 <code>ServletTestServer</code> 结果
     */
    private ServletTestServer start() {
        return ServletTestServer.start("", MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword(), null);
    }

    /**
     * 通过 <code>response.body()</code> 取得当前测试需要的结果。
     *
     * @param app    传给 <code>HttpRequest.newBuilder()</code> 的 <code>ServletTestServer</code> 输入
     * @param method 发给被测服务的 HTTP 方法
     * @param path   测试请求的资源路径或待访问文件路径
     * @param body   当前请求或响应中要读取的正文
     * @param status 当前 HTTP 或业务流程的状态
     * @return 当前测试使用的结果，取自 <code>response.body()</code>
     * @throws Exception 发起测试请求时失败
     */
    private String expect(ServletTestServer app, String method, String path,
                          String body, int status) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + path))
                .header("X-Tenant-Id", tenant).header("Idempotency-Key", path.endsWith("/payment") ? "checkout-confirmation" : "")
                .header("Content-Type", "application/json")
                .method(method, Objects.isNull(body) ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode(), response.body());
        if (path.startsWith("/orders/catalog/")) {
            JsonNode envelope = json.readTree(response.body());
            assertEquals(status < 400 ? 200 : status, envelope.path("code").asInt(), response.body());
            if (status < 400) {
                assertTrue(envelope.path("data").isObject(), response.body());
            }
        }
        return response.body();
    }
}
