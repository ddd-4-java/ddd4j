package io.ddd4j.sample.quarkus.satoken;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.restassured.specification.RequestSpecification;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 为 HTTP 合同测试创建商品和订单数据并持有隔离数据库资源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class CatalogTradeFixture {
    /**
     * 用于区分订单路由、消息主题或投影事件流的测试名称。
     */
    static final String ORDERS = "/orders/catalog/orders/";
    /**
     * 用例查询或写入数据时使用的租户标识。
     */
    static final String TENANT = "quarkus-auth";
    /**
     * 当前合同或仓储操作所使用的订单样本。
     */
    static final Map<String, Object> ORDER = ImmutableMap.of("shopId", 7,
            "items", ImmutableList.of(ImmutableMap.of("skuCode", "SKU-1", "quantity", 2)));

    /**
     * 限制调用方直接创建 <code>CatalogTradeFixture</code> 实例。
     */
    private CatalogTradeFixture() {
    }

    /**
     * 调用 <code>catalog.createGoods()</code>、<code>result.getStatus()</code>、<code>result.getBody()</code> 执行当前夹具操作。
     *
     * @param catalog 传给 <code>catalog.createGoods()</code> 的 <code>CatalogApi</code> 输入
     */
    static void seed(CatalogApi catalog) {
        io.ddd4j.sample.adapter.http.response.Reply result = catalog.createGoods(TENANT, "BOOK", "{\"spuName\":\"Book\",\"skuCode\":\"SKU-1\",\"skuName\":\"Edition\",\"shopId\":7,\"salePriceCent\":1250}\n");
        assertTrue(result.getStatus() == 201 || result.getStatus() == 409, result.getBody());
    }

    /**
     * 通过 <code>io.restassured.RestAssured.given()</code> 取得当前测试需要的结果。
     *
     * @return 当前测试使用的结果，取自 <code>io.restassured.RestAssured.given().header("X-Tenant-Id", TENANT)</code>
     */
    static RequestSpecification given() {
        return io.restassured.RestAssured.given().header("X-Tenant-Id", TENANT);
    }
}
