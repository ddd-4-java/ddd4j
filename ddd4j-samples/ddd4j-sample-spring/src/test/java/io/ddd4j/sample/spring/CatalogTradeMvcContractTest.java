package io.ddd4j.sample.spring;

import io.ddd4j.annotation.api.RawResponse;
import io.ddd4j.core.api.R;
import io.ddd4j.sample.client.vo.GoodsSpuVO;
import io.ddd4j.sample.client.vo.TradeOrderVO;
import io.ddd4j.sample.spring.adapter.web.controller.CatalogTradeController;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 锁定商品和订单七个路由对 Java 调用者公开的响应类型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class CatalogTradeMvcContractTest {

    /**
     * 逐个核对七条交易路由的类型化响应及创建操作的 HTTP 状态载体。
     */
    @Test
    void allTradeRoutesReturnTypedResults() {
        assertTradeRoutes(CatalogTradeController.class);
    }

    private void assertTradeRoutes(Class<?> controller) {
        int routes = 0;
        for (Method method : controller.getMethods()) {
            if (method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PostMapping.class)) {
                assertFalse(method.isAnnotationPresent(RawResponse.class));
                boolean created = "createGoods".equals(method.getName()) || "placeOrder".equals(method.getName());
                assertEquals(created ? ResponseEntity.class : R.class, method.getReturnType(), method.getName());
                Type response = method.getGenericReturnType();
                if (created) {
                    response = ((ParameterizedType) response).getActualTypeArguments()[0];
                }
                ParameterizedType result = (ParameterizedType) response;
                assertEquals(R.class, result.getRawType(), method.getName());
                assertEquals(method.getName().toLowerCase(java.util.Locale.ROOT).contains("goods")
                        ? GoodsSpuVO.class : TradeOrderVO.class, result.getActualTypeArguments()[0], method.getName());
                routes++;
            }
        }
        assertEquals(7, routes);
    }
}
