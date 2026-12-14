package io.ddd4j.sample.spring;

import java.util.NoSuchElementException;
import io.ddd4j.core.cqrs.readmodel.ViewManager;
import io.ddd4j.sample.order.domain.event.TradeOrderPaymentConfirmed;
import org.springframework.context.PayloadApplicationEvent;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import io.ddd4j.sample.order.testkit.http.HttpClient;
import io.ddd4j.sample.order.testkit.http.HttpRequest;
import io.ddd4j.sample.order.testkit.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import io.ddd4j.core.ddd.event.NoopDomainEventPublisher;
import io.ddd4j.sample.order.app.CatalogService;
import io.ddd4j.sample.order.client.query.GoodsSpuQuery;
import io.ddd4j.sample.order.client.query.TradeOrderQuery;
import io.ddd4j.sample.order.domain.model.GoodsSpu;
import io.ddd4j.sample.order.domain.model.TradeOrder;
import io.ddd4j.sample.order.infrastructure.CatalogDatabase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实际随机端口 MVC/WebFlux 验证默认订单契约及可选能力缺省边界。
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

    /**
     * 调用 <code>application.setWebApplicationType()</code>、<code>application.run()</code>、<code>MYSQL.getJdbcUrl()</code> 执行当前夹具操作。
     *
     * @param type 用来解析、检查或构造测试对象的 Java 类型
     * @return 提供给后续契约断言的 <code>ConfigurableApplicationContext</code> 结果
     */
    private static ConfigurableApplicationContext start(WebApplicationType type) {
        SpringApplication application = new SpringApplication(SpringSampleApplication.class);
        application.setWebApplicationType(type);
        String profile = type == WebApplicationType.REACTIVE ? "catalog-trade,catalog-reactive" : "catalog-trade";
        return application.run("--spring.profiles.active=" + profile, "--server.port=0",
                "--CATALOG_JDBC_URL=" + MYSQL.getJdbcUrl(), "--CATALOG_DB_USER=" + MYSQL.getUsername(),
                "--CATALOG_DB_PASSWORD=" + MYSQL.getPassword());
    }

    /**
     * 读取 <code>response</code> 供当前测试使用。
     *
     * @param context    当前框架保存请求或运行时状态的上下文
     * @param tenant     当前请求的数据租户
     * @param method     发给被测服务的 HTTP 方法
     * @param path       测试请求的资源路径或待访问文件路径
     * @param status     当前 HTTP 或业务流程的状态
     * @param paymentKey 支付请求携带的幂等键，留空时省略请求头
     * @param body       当前请求或响应中要读取的正文
     * @return 当前测试使用的结果，取自 <code>response</code>
     */
    private static HttpResponse<String> request(ConfigurableApplicationContext context, String tenant, String method,
                                                String path, int status, String body, String... paymentKey) {
        int port = ((WebServerApplicationContext) context).getWebServer().getPort();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json").header("X-Tenant-Id", tenant).header("X-Language", "fr-CA")
                .method(method, HttpRequest.BodyPublishers.ofString(body));
        if (paymentKey.length > 0) {
            builder.header("Idempotency-Key", paymentKey[0]);
        }
        HttpRequest req = builder.build();
        try {
            HttpResponse<java.lang.String> response = HttpClient.newHttpClient().send(req, HttpResponse.BodyHandlers.ofString());
            assertEquals(status, response.statusCode(), response.body());
            return response;
        } catch (java.io.IOException failure) {
            throw new AssertionError(failure);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    /**
     * 在 Servlet 应用下验证商品交易 HTTP 合同。
     */
    @Test
    void mvc() {
        verify(WebApplicationType.SERVLET);
    }

    /**
     * 在响应式应用下验证商品交易 HTTP 合同。
     */
    @Test
    void webflux() {
        verify(WebApplicationType.REACTIVE);
    }

    /**
     * 调用 <code>UUID.randomUUID()</code>、<code>start()</code>、<code>context.getBeanNamesForType()</code> 执行当前夹具操作。
     *
     * @param type 用来解析、检查或构造测试对象的 Java 类型
     */
    private void verify(WebApplicationType type) {
        String tenantId = UUID.randomUUID().toString().substring(0, 20);
        try (ConfigurableApplicationContext context = start(type)) {
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.command.CommandExecutor.class).length);
            assertEquals(0, context.getBeanNamesForType(ViewManager.class).length);
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.eventstore.EventStore.class).length);
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.subject.SubjectProvider.class).length);
            if (type == WebApplicationType.REACTIVE) {
                org.junit.jupiter.api.Assertions.assertInstanceOf(
                        org.springframework.extension.web.server.i18n.XHeaderLocaleContextResolver.class,
                        context.getBean("localeContextResolver"));
            }
            AtomicReference<String> paymentThread = new AtomicReference<>();
            context.addApplicationListener(event -> {
                if (event instanceof PayloadApplicationEvent<?>
                        && ((PayloadApplicationEvent<?>) event).getPayload() instanceof TradeOrderPaymentConfirmed) {
                    paymentThread.set(Thread.currentThread().getName());
                }
            });
            request(context, tenantId, "POST", "/api/goods/LUNCH", 201, "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n");
            request(context, tenantId, "GET", "/api/goods/LUNCH", 200, "");
            request(context, tenantId, "POST", "/api/orders/T001", 201, "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n");
            request(context, tenantId, "POST", "/api/orders/T001/payment", 400, "{\"paidAmountCent\":2500}");
            request(context, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            request(context, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            assertTrue(String.valueOf(paymentThread.get()).startsWith("boundedElastic"),
                    "支付应在 Reactor 阻塞工作线程执行，实际线程为 " + paymentThread.get());
            assertTrue(request(context, tenantId, "POST", "/api/orders/T001/fulfill", 200, "{}")
                    .body().contains("FULFILLED"));
            request(context, tenantId, "POST", "/api/orders/T002", 201, "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n");
            assertTrue(request(context, tenantId, "POST", "/api/orders/T002/cancel", 200, "{}")
                    .body().contains("CANCELLED"));
            CatalogService catalog = new CatalogService(CatalogDatabase.open(MYSQL.getJdbcUrl(),
                    MYSQL.getUsername(), MYSQL.getPassword()), NoopDomainEventPublisher.INSTANCE, java.time.Clock.systemUTC());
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
            request(context, tenantId, "POST", "/orders", 404, "{}");
            if (type == WebApplicationType.REACTIVE) {
                assertEquals("fr-CA", request(context, tenantId, "GET", "/api/orders/T001", 200, "")
                        .headers().firstValue("X-Sample-Test-Locale").orElseThrow(NoSuchElementException::new));
            }
        }
        try (ConfigurableApplicationContext reopened = start(type)) {
            HttpResponse<java.lang.String> result = request(reopened, tenantId, "GET", "/api/orders/T001", 200, "");
            org.junit.jupiter.api.Assertions.assertTrue(result.body().contains("\"paidAmountCent\":2500"), result.body());
        }
    }

    /**
     * 提供 <code>localeObservation()</code> 等供当前测试使用的独立操作。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    @org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication(type = org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type.REACTIVE)
    static class LocaleObservation {
        /**
         * 通过 <code>chain.filter()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>chain.filter(exchange)</code>
         */
        @org.springframework.context.annotation.Bean
        org.springframework.web.server.WebFilter localeObservation() {
            return (exchange, chain) -> {
                exchange.getResponse().getHeaders().set("X-Sample-Test-Locale", exchange.getLocaleContext().getLocale().toLanguageTag());
                return chain.filter(exchange);
            };
        }
    }
}
