package io.ddd4j.sample.spring.satoken;

import io.ddd4j.sample.testkit.http.ServletTestServer;
import io.ddd4j.sample.testkit.http.SpringAuthDriver;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.ConfigurableWebApplicationContext;
import org.springframework.web.context.request.RequestContextHolder;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 原生引擎通过真实 Servlet/HTTP/DI 执行鉴权；外层测试过滤器只观察，不清理上下文。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class SpringSatokenHttpTest {
    /**
     * 为当前集成测试提供独立 MySQL 服务的容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    /**
     * 核对<code>driver.call(method, path, token, body)</code> 抛出 <code>SecurityException.class</code>，<code>driver.lastStatus()</code> 等于 <code>403</code>。
     *
     * @param driver 传给 <code>assertThrows()</code> 的 <code>SpringAuthDriver</code> 输入
     * @param method 发给被测服务的 HTTP 方法
     * @param path   测试请求的资源路径或待访问文件路径
     * @param token  从测试登录获得的会话凭据
     * @param body   当前请求或响应中要读取的正文
     */
    private static void assertForbidden(SpringAuthDriver driver, String method, String path, String token, String body) {
        try {
            assertThrows(SecurityException.class, () -> driver.call(method, path, token, body));
            assertEquals(403, driver.lastStatus());
        } finally {
            assertEquals(Optional.empty(), driver.contextPrincipal(), "denied request server cleanup");
        }
    }

    /**
     * 验证 Sa-Token 在根路径下的真实 HTTP 认证及请求结束后的上下文清理。
     */
    @Test
    void nativeAuthAndRequestCleanup() {
        verify("");
    }

    /**
     * 验证 Sa-Token 在配置的上下文路径下仍完成认证和请求清理。
     */
    @Test
    void nativeAuthWithContextPathAndRequestCleanup() {
        verify("/sample");
    }

    /**
     * 通过 ServletTestServer 启动实际 Servlet 容器，连接本次测试的 MySQL 实例。
     *
     * @param contextPath 当前应用的 Servlet 上下文路径，空串表示根路径
     */
    private void verify(String contextPath) {
        Observation observations = new Observation();
        ServletTestServer server = ServletTestServer.start(contextPath, MYSQL.getJdbcUrl(), MYSQL.getUsername(),
                MYSQL.getPassword(), observations.requestObservation());
        ConfigurableWebApplicationContext context = server.context();
        try (server) {
            int port = server.port();
            SpringAuthDriver driver = new SpringAuthDriver("http://127.0.0.1:" + port + contextPath,
                    observations.values, "satoken", "");
            String suffix = contextPath.isEmpty() ? "" : "-sample";
            String product = "/orders/catalog/goods/LUNCH" + suffix;
            String orderPath = "/orders/catalog/orders/T001" + suffix;
            String price = "/api/goods/LUNCH" + suffix + "/skus/prices";
            String priceBody = "{\"prices\":{\"S1" + suffix + "\":1800}}";
            assertThrows(SecurityException.class, () -> driver.authenticatedPrincipal("invalid"));
            assertEquals(401, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            assertThrows(SecurityException.class, () -> driver.login("alice", "wrong"));
            assertEquals(401, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            String writer = driver.login("writer", "demo-password");
            assertEquals(Optional.empty(), driver.contextPrincipal());
            assertEquals("writer", driver.authenticatedPrincipal(writer));
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.call("POST", product, writer, """
                    {"spuName":"Lunch","skuCode":"S1","skuName":"Weekday","salePriceCent":1250,"shopId":7}
                    """.replace("S1", "S1" + suffix));
            assertEquals(201, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.call("POST", orderPath, writer, """
                    {"shopId":7,"items":[{"skuCode":"S1","quantity":2}]}
                    """.replace("S1", "S1" + suffix));
            assertEquals(201, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.call("PUT", price, writer, priceBody);
            assertEquals(200, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.assertOrderAudit(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword(), "T001" + suffix);
            assertForbidden(driver, "POST", orderPath + "/cancel", writer, "{}");
            assertThrows(SecurityException.class, () -> driver.call("GET", orderPath, writer, "", "outside"));
            assertEquals(403, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.logout(writer);
            assertEquals(Optional.empty(), driver.contextPrincipal());
            assertThrows(SecurityException.class, () -> driver.authenticatedPrincipal(writer));
            assertEquals(Optional.empty(), driver.contextPrincipal());

            String reader = driver.login("alice", "demo-password");
            assertEquals(Optional.empty(), driver.contextPrincipal());
            assertForbidden(driver, "PUT", price, reader, priceBody);
            assertForbidden(driver, "POST", orderPath + "/payment", reader, "{\"paidAmountCent\":2500}");
            String order = driver.call("GET", orderPath, reader, "");
            org.junit.jupiter.api.Assertions.assertTrue(order.contains("\"grossAmountCent\":2500"), order);
            assertEquals(Optional.empty(), driver.contextPrincipal());
            assertThrows(IllegalStateException.class, () -> driver.call("GET", "/orders/catalog/orders/missing", reader, ""));
            assertEquals(404, driver.lastStatus());
            assertEquals(Optional.empty(), driver.contextPrincipal());
            driver.logout(reader);
            assertEquals(Optional.empty(), driver.contextPrincipal());
            org.junit.jupiter.api.Assertions.assertEquals(1, observations.workers.size(), "same actual worker reused");
        }
        assertFalse(context.isActive());
    }

    /**
     * 在真实请求线程上记录所有过滤器返回后的上下文。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Observation {
        /**
         * 执行测试工作任务的线程或执行组件。
         */
        final java.util.Set<Long> workers = java.util.concurrent.ConcurrentHashMap.newKeySet();
        /**
         * 当前测试记录的属性值或批量输入集合。
         */
        final LinkedBlockingQueue<Optional<String>> values = new LinkedBlockingQueue<>();

        /**
         * 在外层过滤器检查线程复用时是否残留主体。
         *
         * @return 观察请求清理结果的过滤器
         */
        Filter requestObservation() {
            return (request, response, chain) -> {
                try {
                    chain.doFilter(request, response);
                } finally {
                    Object nativeContext = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
                    Object requestContext = RequestContextHolder.getRequestAttributes();
                    workers.add(Thread.currentThread().getId());
                    boolean ddd4jBound = !io.ddd4j.core.context.ThreadContext.getResources().isEmpty()
                            || !io.ddd4j.core.context.ThreadContext.getValues().isEmpty();
                    boolean nativeBound = cn.dev33.satoken.SaManager.getSaTokenContext().isValid();
                    values.add(nativeBound || ddd4jBound || Objects.nonNull(requestContext)
                            ? Optional.of("leaked-native-or-request-context") : Optional.empty());
                }
            };
        }
    }

}
