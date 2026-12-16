package io.ddd4j.sample.javalin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.testkit.CatalogPersistenceAssertions;
import io.ddd4j.sample.testkit.SampleHttpTransport;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.BindException;
import java.net.ServerSocket;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 通过 <code>JavalinSample.start()</code>、<code>catalog()</code>、<code>request()</code> 验证 <code>JavalinEntryContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
public class JavalinEntryContractTest {
    /**
     * 商品测试所使用的路由或业务编码。
     */
    public static final String GOODS = "{\"spuName\":\"Book\",\"skuCode\":\"S1\",\"skuName\":\"Edition\",\"shopId\":7,\"salePriceCent\":1990}\n";
    /**
     * 测试订单的固定标识，用于组织和查询测试数据。
     */
    public static final String ORDER = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2}]}\n";
    /**
     * 为当前集成测试提供独立 MySQL 服务的容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");

    /**
     * 调用 <code>CatalogRuntime.start()</code>、<code>database.getDriverClassName()</code>、<code>database.getJdbcUrl()</code> 执行当前夹具操作。
     *
     * @param database 传给 <code>CatalogRuntime.start()</code> 的 <code>MySQLContainer&lt;?&gt;</code> 输入
     * @return 提供给后续契约断言的 <code>CatalogEndpoints</code> 结果
     */
    public static CatalogEndpoints catalog(MySQLContainer<?> database) {
        return CatalogRuntime.start(new UnpooledDataSource(database.getDriverClassName(), database.getJdbcUrl(),
                database.getUsername(), database.getPassword()));
    }

    /**
     * 调用 <code>SampleHttpTransport.request()</code>、<code>app.app()</code> 执行当前夹具操作。
     *
     * @param app    传给 <code>SampleHttpTransport.request()</code> 的 <code>JavalinSample.JavalinApplication</code> 输入
     * @param method 发给被测服务的 HTTP 方法
     * @param path   测试请求的资源路径或待访问文件路径
     * @param body   当前请求或响应中要读取的正文
     * @return 提供给后续契约断言的 <code>SampleHttpTransport.Response</code> 结果
     * @throws Exception 发起测试请求时失败
     */
    private static SampleHttpTransport.Response request(JavalinSample.JavalinApplication app, String method,
                                                        String path, String body) throws Exception {
        return SampleHttpTransport.request("http://127.0.0.1:" + app.app().port() + "/api" + path,
                method, ImmutableMap.of(), ImmutableMap.of("X-Tenant-Id", "basic", "Idempotency-Key", path.endsWith("/payment") ? "checkout-confirmation" : ""), body);
    }

    /**
     * 核对<code>cause instanceof BindException</code>为真。
     *
     * @param failure 触发当前测试错误处理路径的失败
     */
    private static void assertBindFailure(RuntimeException failure) {
        Throwable cause = failure;
        while (Objects.nonNull(cause.getCause())) {
            cause = cause.getCause();
        }
        assertTrue(cause instanceof BindException, "Original occupied-port failure must propagate: " + failure);
    }

    /**
     * 请求管理接口，校验成功状态后提取原始响应。
     *
     * @param app    当前启动的 Javalin 宿主
     * @param method 请求方法
     * @param path   相对于交易前缀的请求路径
     * @param body   请求正文，查询时允许为空
     * @return 供断言读取的 JSON 节点
     * @throws Exception 发送 HTTP 请求或解析响应失败
     */
    private static JsonNode check(JavalinSample.JavalinApplication app, String method, String path, String body)
            throws Exception {
        SampleHttpTransport.Response response = request(app, method, path, body);
        assertEquals(200, response.statusCode(), path + " " + response.body());
        return new ObjectMapper().readTree(response.body());
    }

    /**
     * 验证<code>request(app, "POST", "/goods/BOOK", GOODS).statusCode()</code> 等于 <code>201</code>，<code>request(app, "POST", "/orders/BASIC", ORDER).statusCode()</code> 等于 <code>201</code>，<code>order.statusCode()</code> 等于 <code>200</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void anonymousEntryPersistsOrdersAcrossRestarts() throws Exception {
        try (io.ddd4j.sample.javalin.JavalinSample.JavalinApplication app = JavalinSample.start(0, catalog(MYSQL), false)) {
            assertEquals(201, request(app, "POST", "/goods/BOOK", GOODS).statusCode());
            assertEquals(201, request(app, "POST", "/orders/BASIC", ORDER).statusCode());
            assertEquals(200, request(app, "POST", "/orders/BASIC/payment", "{\"paidAmountCent\":3980}").statusCode());
        }
        try (io.ddd4j.sample.javalin.JavalinSample.JavalinApplication app = JavalinSample.start(0, catalog(MYSQL), false)) {
            SampleHttpTransport.Response order = request(app, "GET", "/orders/BASIC", null);
            assertEquals(200, order.statusCode(), order.body());
            assertEquals(3980, new ObjectMapper().readTree(order.body()).path("paidAmountCent").asLong());
        }
    }

    /**
     * 验证<code>{ JavalinSample.start(occupied.getLocalPort(), catalog(MYSQL), false).close(); }</code> 抛出 <code>RuntimeException.class</code>，<code>ThreadContext.getValues()</code> 等于 <code>expected</code>。
     *
     * @throws Exception 准备或释放被测运行资源时失败
     */
    @Test
    void failedBasicStartupPreservesCallerContextAndBindFailure() throws Exception {
        try (ThreadContext.Scope original = ThreadContext.open();
             ServerSocket occupied = new ServerSocket(0)) {
            ThreadContext.put(new Object(), new Object());
            ThreadContext.set("caller-value", "preserved");
            Map<Object, Object> expected = ThreadContext.getResources();
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> {
                        JavalinSample.start(occupied.getLocalPort(), catalog(MYSQL), false).close();
                    });
            assertBindFailure(failure);
            assertEquals(expected, ThreadContext.getResources());
            assertEquals(expected, ThreadContext.getValues());
        }
    }

    /**
     * 验证商品分页、改价与订单快照均通过同一组 HTTP 路由读写真库。
     *
     * @throws Exception 启动宿主、请求或解析响应失败
     */
    @Test
    void catalogManagementUsesNewPricesWithoutChangingOrderSnapshots() throws Exception {
        try (JavalinSample.JavalinApplication app = JavalinSample.start(0, catalog(MYSQL), false)) {
            String goods = "/goods/TEA";
            String create = GOODS.replace("Book", "Tea").replace("S1", "TEA-1");
            String order = ORDER.replace("S1", "TEA-1");
            assertEquals(201, request(app, "POST", goods, create).statusCode());
            assertEquals(201, request(app, "POST", "/orders/TEA-OLD", order).statusCode());
            check(app, "PUT", goods, "{\"spuName\":\"Green Tea\"}");
            check(app, "POST", goods + "/skus",
                    "{\"skus\":[{\"skuCode\":\"TEA-2\",\"skuName\":\"Large\",\"salePriceCent\":2500}]}");
            check(app, "PUT", goods + "/skus/prices", "{\"prices\":{\"TEA-1\":1800,\"TEA-2\":2400}}");
            JsonNode page = check(app, "GET", "/goods?name=Green&page=1&size=1", null);
            assertEquals(1, page.path("total").asInt());
            assertEquals("TEA", page.at("/records/0/spuCode").asText());
            assertEquals(400, request(app, "GET", "/goods?size=0", null).statusCode());
            assertEquals(1, check(app, "POST", "/goods/query/batch", "[\"TEA\",\"UNKNOWN\"]").size());
            assertEquals(201, request(app, "POST", "/orders/TEA-NEW", order).statusCode());
            assertEquals(3980L, check(app, "GET", "/orders/TEA-OLD", null).path("grossAmountCent").asLong());
            assertEquals(3600L, check(app, "GET", "/orders/TEA-NEW", null).path("grossAmountCent").asLong());
            JsonNode orders = check(app, "GET", "/orders?state=AWAITING_PAYMENT&page=2&size=1", null);
            assertEquals(2, orders.path("total").asInt());
            assertEquals(1, orders.at("/records/0/items").size());
            check(app, "DELETE", goods + "/skus/TEA-2", null);
            check(app, "PUT", goods + "/sale", "{\"onSale\":false}");
            check(app, "DELETE", goods, null);
            assertEquals(404, request(app, "GET", goods, null).statusCode());
        }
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
}
