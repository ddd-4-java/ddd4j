package io.ddd4j.sample.dropwizard.cqrs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.sample.order.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.order.domain.event.TradeOrderPaymentConfirmed;
import io.dropwizard.Application;
import io.dropwizard.server.DefaultServerFactory;
import io.dropwizard.jetty.HttpConnectorFactory;
import io.dropwizard.testing.DropwizardTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import io.ddd4j.sample.order.testkit.http.HttpClient;
import io.ddd4j.sample.order.testkit.http.HttpRequest;
import io.ddd4j.sample.order.testkit.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 通过 <code>application()</code>、<code>app.before()</code>、<code>expect()</code> 验证 <code>DropwizardCatalogCqrsHttp</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class DropwizardCatalogCqrsHttpTest {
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
     * 记录样例订单是否已经确认付款。
     */
    private final ConcurrentLinkedQueue<TradeOrderPaymentConfirmed> paid = new ConcurrentLinkedQueue<>();

    /**
     * 验证<code>paid.size()</code> 等于 <code>1</code>，<code>paid.element().getTenantId()</code> 等于 <code>tenant</code>。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void nativeServerRebuildsPaidOrderFromMySqlOnRestart() throws Exception {
        DropwizardTestSupport<io.ddd4j.sample.dropwizard.cqrs.DropwizardCqrsConfiguration> app = application();
        try {
            app.before();
            expect(app, "POST", "/goods/LUNCH", 201, "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n");
            expect(app, "POST", "/orders/T001", 201, "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n");
            expect(app, "GET", "/orders/T001", 404, "");
            expect(app, "POST", "/orders/T001/payment", 200, "{\"paidAmountCent\":2500}");
            expect(app, "POST", "/orders/T001/payment", 200, "{\"paidAmountCent\":2500}");
            assertEquals(1, paid.size());
            assertEquals(tenant, paid.element().getTenantId());
            projectAndCheck(app);
        } finally {
            app.after();
        }
        DropwizardTestSupport<io.ddd4j.sample.dropwizard.cqrs.DropwizardCqrsConfiguration> reopened = application();
        try {
            reopened.before();
            expect(reopened, "GET", "/orders/T001", 404, "");
            projectAndCheck(reopened);
        } finally {
            reopened.after();
        }
    }

    /**
     * 验证下单及明细字段经过 Jackson 往返，租户和订单编号由请求入口绑定。
     *
     * @throws Exception 请求 JSON 读写失败
     */
    @Test
    void catalogOrderRequestRoundTripsCurrentFields() throws Exception {
        String body = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}";
        PlaceTradeOrderCmd order = json.readValue(body, PlaceTradeOrderCmd.class);
        assertEquals(Long.valueOf(7), order.getShopId());
        assertEquals("S1", order.getItems().get(0).getSkuCode());
        assertEquals(Long.valueOf(2), order.getItems().get(0).getQuantity());

        order.setTenantId(tenant);
        order.setOrderNo("T001");
        assertEquals(json.readTree(body), json.readTree(json.writeValueAsString(order)));
    }

    /**
     * 用同一原生服务器和独立订单号验证下单请求边界。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Nested
    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    class NativeOrderRequests {
        /**
         * 在独立端口接收原生订单请求的测试应用。
         */
        private DropwizardTestSupport<DropwizardCqrsConfiguration> app;

        /**
         * 启动处理原生订单请求的测试服务。
         *
         * @throws Exception 原生订单服务启动或请求收发失败时
         */
        @BeforeAll
        void startServer() throws Exception {
            app = application();
            app.before();
            expect(app, "POST", "/goods/REQUESTS", 201,
                    "{\"spuName\":\"Lunch\",\"skuCode\":\"REQUEST-SKU\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}");
        }

        /**
         * 停止本次请求测试使用的服务。
         */
        @AfterAll
        void stopServer() {
            app.after();
        }

        /**
         * 原生订单入口从当前请求获取路径和租户。
         *
         * @throws Exception 原生订单服务启动或请求收发失败时
         */
        @Test
        void nativeOrderUsesRequestPathAndTenant() throws Exception {
            JsonNode order = json.readTree(expect(app, "POST", "/orders/PATH-ORDER", 201,
                    "{\"orderNo\":\"BODY-ORDER\",\"tenantId\":\"body-tenant\",\"shopId\":7,"
                            + "\"items\":[{\"skuCode\":\"REQUEST-SKU\",\"quantity\":2}]}"));
            assertEquals("PATH-ORDER", order.path("orderNo").asText());
            assertEquals(tenant, order.path("tenantId").asText());
            assertEquals(7, order.path("shopId").asLong());
        }

        /**
         * 原生订单入口持久化请求明细中的数量。
         *
         * @throws Exception 原生订单服务启动或请求收发失败时
         */
        @Test
        void nativeOrderPersistsInlineItemQuantity() throws Exception {
            expect(app, "POST", "/orders/LINE-ORDER", 201,
                    "{\"shopId\":7,\"items\":[{\"skuCode\":\"REQUEST-SKU\",\"quantity\":3}]}");
            expect(app, "POST", "/projections/orders/LINE-ORDER", 200, "");
            JsonNode order = json.readTree(expect(app, "GET", "/orders/LINE-ORDER", 200, ""));
            assertEquals("LINE-ORDER", order.path("orderNo").asText());
            assertEquals(3, order.at("/items/0/quantity").asLong());
        }

        /**
         * 写入前拒绝订单顶层的未声明字段。
         *
         * @throws Exception 原生订单服务启动或请求收发失败时
         */
        @Test
        void nativeOrderRejectsUnknownTopLevelFieldBeforeWriting() throws Exception {
            expect(app, "POST", "/orders/BAD-ORDER", 400,
                    "{\"shopId\":7,\"items\":[{\"skuCode\":\"REQUEST-SKU\",\"quantity\":2}],\"unexpected\":true}");
            expect(app, "POST", "/projections/orders/BAD-ORDER", 404, "");
        }

        /**
         * 写入前拒绝订单明细中的未声明字段。
         *
         * @throws Exception 原生订单服务启动或请求收发失败时
         */
        @Test
        void nativeOrderRejectsUnknownItemFieldBeforeWriting() throws Exception {
            expect(app, "POST", "/orders/BAD-ITEM", 400,
                    "{\"shopId\":7,\"items\":[{\"skuCode\":\"REQUEST-SKU\",\"quantity\":2,\"unexpected\":true}]}");
            expect(app, "POST", "/projections/orders/BAD-ITEM", 404, "");
        }
    }

    /**
     * 调用 <code>expect()</code>、<code>json.readTree()</code>、<code>order.path()</code> 执行当前夹具操作。
     *
     * @param app 传给 <code>expect()</code> 的 <code>DropwizardTestSupport&lt;DropwizardCqrsConfiguration&gt;</code> 输入
     * @throws Exception 处理测试数据的序列化时失败
     */
    private void projectAndCheck(DropwizardTestSupport<DropwizardCqrsConfiguration> app) throws Exception {
        expect(app, "POST", "/projections/orders/T001", 200, "");
        com.fasterxml.jackson.databind.JsonNode order = json.readTree(expect(app, "GET", "/orders/T001", 200, ""));
        assertEquals("CONFIRMED", order.path("orderState").asText());
        assertEquals(2500, order.path("paidAmountCent").asLong());
    }

    /**
     * 调用 <code>config.setCatalogJdbcUrl()</code>、<code>MYSQL.getJdbcUrl()</code>、<code>config.setCatalogDbUser()</code> 执行当前夹具操作。
     *
     * @return 提供给后续契约断言的 <code>DropwizardTestSupport&lt;DropwizardCqrsConfiguration&gt;</code> 结果
     */
    private DropwizardTestSupport<DropwizardCqrsConfiguration> application() {
        io.ddd4j.sample.dropwizard.cqrs.DropwizardCqrsConfiguration config = new DropwizardCqrsConfiguration();
        config.setCatalogJdbcUrl(MYSQL.getJdbcUrl());
        config.setCatalogDbUser(MYSQL.getUsername());
        config.setCatalogDbPassword(MYSQL.getPassword());
        DefaultServerFactory server = (DefaultServerFactory) config.getServerFactory();
        ((HttpConnectorFactory) server.getApplicationConnectors().get(0)).setPort(0);
        ((HttpConnectorFactory) server.getAdminConnectors().get(0)).setPort(0);
        return new DropwizardTestSupport<DropwizardCqrsConfiguration>(DropwizardCqrsApplication.class, config) {
            @Override
            public Application<DropwizardCqrsConfiguration> newApplication() {
                return new DropwizardCqrsApplication(event -> {
                    if (event instanceof TradeOrderPaymentConfirmed) {
                        TradeOrderPaymentConfirmed payment = (TradeOrderPaymentConfirmed) event;
                        paid.add(payment);
                    }
                });
            }
        };
    }

    /**
     * 通过 <code>response.body()</code> 取得当前测试需要的结果。
     *
     * @param app    传给 <code>HttpRequest.newBuilder()</code> 的 <code>DropwizardTestSupport&lt;DropwizardCqrsConfiguration&gt;</code> 输入
     * @param method 发给被测服务的 HTTP 方法
     * @param path   测试请求的资源路径或待访问文件路径
     * @param status 当前 HTTP 或业务流程的状态
     * @param body   当前请求或响应中要读取的正文
     * @return 当前测试使用的结果，取自 <code>response.body()</code>
     * @throws Exception 发起测试请求时失败
     */
    private String expect(DropwizardTestSupport<DropwizardCqrsConfiguration> app, String method,
                          String path, int status, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.getLocalPort() + "/orders/catalog" + path))
                .header("X-Tenant-Id", tenant).header("Idempotency-Key", path.endsWith("/payment") ? "checkout-confirmation" : "").header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build();
        HttpResponse<java.lang.String> response = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode(), response.body());
        return response.body();
    }
}
