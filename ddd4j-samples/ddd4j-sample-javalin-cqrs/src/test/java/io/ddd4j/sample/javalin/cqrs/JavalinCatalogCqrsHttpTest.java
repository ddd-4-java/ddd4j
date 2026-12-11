package io.ddd4j.sample.javalin.cqrs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.eventbus.EventBus;
import com.google.common.eventbus.Subscribe;
import io.ddd4j.sample.order.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.order.domain.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.order.start.CatalogRuntime;
import io.javalin.Javalin;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import io.ddd4j.sample.order.testkit.http.HttpClient;
import io.ddd4j.sample.order.testkit.http.HttpRequest;
import io.ddd4j.sample.order.testkit.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** \u901a\u8fc7 <code>start()</code>\u3001<code>request()</code>\u3001<code>payments.size()</code> \u9a8c\u8bc1 <code>JavalinCatalogCqrsHttp</code> \u7684\u8fd0\u884c\u884c\u4e3a\u3002 */
@Testcontainers
class JavalinCatalogCqrsHttpTest {
    /** \u4e3a\u5f53\u524d\u96c6\u6210\u6d4b\u8bd5\u63d0\u4f9b\u72ec\u7acb MySQL \u670d\u52a1\u7684\u5bb9\u5668\u3002 */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    /** \u4fdd\u5b58\u5f53\u524d\u5939\u5177\u4e2d\u7684\u4ed8\u6b3e\u4e8b\u4ef6\u6216\u652f\u4ed8\u6570\u636e\u3002 */
    private final CopyOnWriteArrayList<TradeOrderPaymentConfirmed> payments = new CopyOnWriteArrayList<>();
    /** \u5f53\u524d\u4e1a\u52a1\u6570\u636e\u6240\u5c5e\u7684\u79df\u6237\u6807\u8bc6\u3002 */
    private final String tenantId = UUID.randomUUID().toString().substring(0, 20);
    /** \u53d1\u9001\u5408\u540c\u6d4b\u8bd5\u8bf7\u6c42\u7684 HTTP \u5ba2\u6237\u7aef\u3002 */
    private final HttpClient http = HttpClient.newHttpClient();
    /** \u8d1f\u8d23\u8f6c\u6362\u6d4b\u8bd5\u6216\u534f\u8bae\u6b63\u6587\u4e2d JSON \u6570\u636e\u7684 Jackson \u6620\u5c04\u5668\u3002 */
    private final ObjectMapper json = new ObjectMapper();

    /**
     * \u9a8c\u8bc1<code>payments.size()</code> \u7b49\u4e8e <code>1</code>\uff0c<code>payments.get(0).getTenantId()</code> \u7b49\u4e8e <code>tenantId</code>\u3002
     * @throws Exception \u6d4b\u8bd5\u670d\u52a1\u5668\u8bf7\u6c42\u3001\u4f1a\u8bdd\u64cd\u4f5c\u6216\u54cd\u5e94\u89e3\u6790\u5931\u8d25
     */
    @Test
    void nativeServerRebuildsPaymentSnapshotAfterRestart() throws Exception {
        JsonNode projected;
        Javalin server = start();
        try {
            request(server, "POST", "/goods/LUNCH", 201, "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n");
            PlaceTradeOrderCmd command = json.readValue("{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n", PlaceTradeOrderCmd.class);
            String body = json.writeValueAsString(command);
            PlaceTradeOrderCmd restored = json.readValue(body, PlaceTradeOrderCmd.class);
            assertEquals(command, restored);
            assertEquals(command.hashCode(), restored.hashCode());
            JsonNode placed = json.readTree(request(server, "POST", "/orders/T001", 201, body));
            assertEquals("T001", placed.path("orderNo").asText());
            assertEquals("AWAITING_PAYMENT", placed.path("orderState").asText());
            assertEquals(2, placed.at("/items/0/quantity").asLong());
            request(server, "GET", "/orders/T001", 404, "");
            request(server, "POST", "/orders/T001/payment", 200, "{\"paidAmountCent\":2500}");
            request(server, "POST", "/orders/T001/payment", 200, "{\"paidAmountCent\":2500}");
            assertEquals(1, payments.size());
            assertEquals(tenantId, payments.get(0).getTenantId());
            projected = verifyProjection(server);
        } finally {
            server.stop();
        }
        Javalin reopened = start();
        try {
            request(reopened, "GET", "/orders/T001", 404, "");
            assertEquals(projected, verifyProjection(reopened));
        } finally {
            reopened.stop();
        }
    }

    /**
     * 验证商品及投影订单缺失时，现行 HTTP 入口返回 404 和文本诊断。
     *
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void missingCatalogQueriesReturnNotFoundWithTextDiagnostic() throws Exception {
        Javalin server = start();
        try {
            assertEquals("记录不存在或规格在此门店不可售",
                    json.readTree(request(server, "GET", "/goods/not-found", 404, "")).path("error").asText());
            assertEquals("订单尚未投影",
                    json.readTree(request(server, "GET", "/orders/not-found", 404, "")).path("error").asText());
        } finally {
            server.stop();
        }
    }

    /**
     * 重建并查询订单投影，校验订单标识、支付分值和购买明细。
     *
     * @param server 当前运行的 Javalin 服务器
     * @return HTTP 查询的订单快照
     * @throws Exception 请求或响应解析失败
     */
    private JsonNode verifyProjection(Javalin server) throws Exception {
        request(server, "POST", "/projections/orders/T001", 200, "");
        JsonNode order = json.readTree(request(server, "GET", "/orders/T001", 200, ""));
        assertEquals("T001", order.path("orderNo").asText());
        assertEquals(tenantId, order.path("tenantId").asText());
        assertEquals("CONFIRMED", order.path("orderState").asText());
        assertTrue(order.path("paidAmountCent").isIntegralNumber());
        assertEquals(2500, order.path("paidAmountCent").asLong());
        assertTrue(order.at("/items/0/unitPriceCent").isIntegralNumber());
        assertEquals(1250, order.at("/items/0/unitPriceCent").asLong());
        assertEquals(2, order.at("/items/0/quantity").asLong());
        return order;
    }

    /**
     * \u901a\u8fc7 <code>JavalinCqrsApplication.startCatalog()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
     * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>JavalinCqrsApplication.startCatalog(0, (publisher)-&gt;CatalogRuntime.start(source, publisher), events)</code>
     */
    private Javalin start() {
        UnpooledDataSource source = new UnpooledDataSource(MYSQL.getDriverClassName(), MYSQL.getJdbcUrl(),
                MYSQL.getUsername(), MYSQL.getPassword());
        EventBus events = new EventBus();
        events.register(this);
        return JavalinCqrsApplication.startCatalog(0, publisher -> CatalogRuntime.start(source, publisher), events);
    }

    /**
     * \u8c03\u7528 <code>payments.add()</code> \u6267\u884c\u5f53\u524d\u5939\u5177\u64cd\u4f5c\u3002
     * @param event \u4ea4\u7ed9\u88ab\u6d4b\u5165\u53e3\u5904\u7406\u7684\u6d4b\u8bd5\u9886\u57df\u4e8b\u4ef6
     */
    @Subscribe
    public void observedPayment(TradeOrderPaymentConfirmed event) {
        payments.add(event);
    }

    /**
     * \u901a\u8fc7 <code>response.body()</code> \u53d6\u5f97\u5f53\u524d\u6d4b\u8bd5\u9700\u8981\u7684\u7ed3\u679c\u3002
     * @param server \u4f20\u7ed9 <code>HttpRequest.newBuilder()</code> \u7684 <code>Javalin</code> \u8f93\u5165
     * @param method \u53d1\u7ed9\u88ab\u6d4b\u670d\u52a1\u7684 HTTP \u65b9\u6cd5
     * @param path \u6d4b\u8bd5\u8bf7\u6c42\u7684\u8d44\u6e90\u8def\u5f84\u6216\u5f85\u8bbf\u95ee\u6587\u4ef6\u8def\u5f84
     * @param status \u5f53\u524d HTTP \u6216\u4e1a\u52a1\u6d41\u7a0b\u7684\u72b6\u6001
     * @param body \u5f53\u524d\u8bf7\u6c42\u6216\u54cd\u5e94\u4e2d\u8981\u8bfb\u53d6\u7684\u6b63\u6587
     * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>response.body()</code>
     * @throws Exception \u53d1\u8d77\u6d4b\u8bd5\u8bf7\u6c42\u65f6\u5931\u8d25
     */
    private String request(Javalin server, String method, String path,
                           int status, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/orders/catalog" + path))
                .header("X-Tenant-Id", tenantId).header("Idempotency-Key", path.endsWith("/payment") ? "checkout-confirmation" : "").header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<java.lang.String> response = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode(), response.body());
        return response.body();
    }
}
