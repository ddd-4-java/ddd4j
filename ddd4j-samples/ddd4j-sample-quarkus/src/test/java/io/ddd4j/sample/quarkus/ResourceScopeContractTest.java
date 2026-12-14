package io.ddd4j.sample.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import java.lang.reflect.Method;
import io.ddd4j.sample.order.adapter.http.CatalogCqrsResource;
import io.ddd4j.sample.order.adapter.http.CatalogResource;
import io.ddd4j.sample.quarkus.goods.web.GoodsQueryResource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Quarkus REST 资源在三条兼容线保持相同的 CDI 生命周期。
 */
class ResourceScopeContractTest {

    /**
     * 验证<code>GoodsQueryResource.class.isAnnotationPresent(ApplicationScoped.class)</code>为真，<code>CatalogTradeResource.class.isAnnotationPresent(Singleton.class)</code>为真。
     */
    @Test
    void resourcesAreApplicationScoped() {
        assertTrue(GoodsQueryResource.class.isAnnotationPresent(ApplicationScoped.class));
        assertTrue(CatalogTradeResource.class.isAnnotationPresent(Singleton.class));
    }

    /** 验证两个共享路由基类只提供构造器注入入口，资源创建后不能再替换交易服务。 */
    @Test
    void sharedResourcesRequireConstructorInjection() {
        for (Class<?> resource : new Class<?>[]{CatalogResource.class, CatalogCqrsResource.class}) {
            assertEquals(1, resource.getDeclaredConstructors().length);
            assertEquals(1, resource.getDeclaredConstructors()[0].getParameterCount());
            for (Method method : resource.getDeclaredMethods()) {
                assertFalse(method.getName().equals("initialize") || method.getName().equals("initializeProjection"));
            }
        }
    }
}
