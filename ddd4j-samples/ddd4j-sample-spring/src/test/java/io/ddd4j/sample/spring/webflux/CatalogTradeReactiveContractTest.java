package io.ddd4j.sample.spring.webflux;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import reactor.core.publisher.Mono;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 锁定商品和订单七个路由对 Java 调用者公开的响应类型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class CatalogTradeReactiveContractTest {

    /**
     * 每个路由发布一个包含业务状态和 JSON 正文的响应。
     */
    @Test
    void allTradeRoutesReturnMonoOfResponseEntity() {
        assertTradeRoutes(ReactiveCatalogTradeController.class);
    }

    private void assertTradeRoutes(Class<?> controller) {
        int routes = 0;
        for (Method method : controller.getDeclaredMethods()) {
            if (method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PostMapping.class)) {
                assertEquals(Mono.class, method.getReturnType(), method.getName());
                ParameterizedType result = (ParameterizedType) method.getGenericReturnType();
                ParameterizedType response = (ParameterizedType) result.getActualTypeArguments()[0];
                assertEquals(ResponseEntity.class, response.getRawType(), method.getName());
                assertEquals(JsonNode.class, response.getActualTypeArguments()[0], method.getName());
                routes++;
            }
        }
        assertEquals(7, routes);
    }
}
