package io.ddd4j.sample.spring.webflux;

import io.ddd4j.core.cqrs.readmodel.ViewManager;
import io.ddd4j.core.ddd.event.NoopDomainEventPublisher;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.testkit.http.HttpClient;
import io.ddd4j.sample.testkit.http.HttpRequest;
import io.ddd4j.sample.testkit.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Import;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.netty.DisposableServer;

import java.net.URI;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 实际随机端口 WebFlux 验证默认订单契约及可选能力缺省边界。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class SpringWebFluxHttpTest {
    /**
     * 为当前集成测试提供独立 MySQL 服务的容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    private static AnnotationConfigApplicationContext start() {
        return ReactiveHttpFixture.start(LocaleObservation.class,
                "--CATALOG_JDBC_URL=" + MYSQL.getJdbcUrl(),
                "--CATALOG_DB_USER=" + MYSQL.getUsername(), "--CATALOG_DB_PASSWORD=" + MYSQL.getPassword());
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
    private static HttpResponse<String> request(AnnotationConfigApplicationContext server, String tenant, String method,
                                                String path, int status, String body, String... paymentKey) {
        int port = server.getBean(DisposableServer.class).port();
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

    /**
     * 通过真实 HTTP 校验交易、事件线程、租户隔离及重启复读。
     */
    @Test
    void webflux() {
        String tenantId = UUID.randomUUID().toString().substring(0, 20);
        try (AnnotationConfigApplicationContext server = start()) {
            ConfigurableApplicationContext context = server;
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.command.CommandExecutor.class).length);
            assertEquals(0, context.getBeanNamesForType(ViewManager.class).length);
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.cqrs.eventstore.EventStore.class).length);
            assertEquals(0, context.getBeanNamesForType(io.ddd4j.core.subject.SubjectProvider.class).length);
            org.junit.jupiter.api.Assertions.assertInstanceOf(
                    org.springframework.extension.web.server.i18n.XHeaderLocaleContextResolver.class,
                    context.getBean("localeContextResolver"));
            AtomicReference<Boolean> nonBlocking = new AtomicReference<>();
            AtomicReference<String> paymentThread = new AtomicReference<>();
            context.addApplicationListener(event -> {
                if (event instanceof PayloadApplicationEvent<?>
                        && ((PayloadApplicationEvent<?>) event).getPayload() instanceof TradeOrderPaymentConfirmed) {
                    paymentThread.set(Thread.currentThread().getName());
                    nonBlocking.set(reactor.core.scheduler.Schedulers.isInNonBlockingThread());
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
            request(server, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            request(server, tenantId, "POST", "/api/orders/T001/payment", 200, "{\"paidAmountCent\":2500}", "checkout-confirmation");
            assertEquals(1, context.getBeanNamesForType(ReactiveCatalogTradeController.class).length);
            assertTrue(context.getBeansOfType(Object.class).values().stream()
                    .noneMatch(bean -> bean.getClass().getSimpleName().equals("CatalogTradeController")));
            assertEquals(Boolean.TRUE, nonBlocking.get(), "WebFlux 支付不得切换到阻塞工作线程 " + paymentThread.get());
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
            assertEquals("fr-CA", request(server, tenantId, "GET", "/api/orders/T001", 200, "")
                    .headers().firstValue("X-Sample-Test-Locale").orElseThrow());
        }
        try (AnnotationConfigApplicationContext reopened = start()) {
            HttpResponse<String> result = request(reopened, tenantId, "GET", "/api/orders/T001", 200, "");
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
    @Import(ReactiveHttpFixture.class)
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
