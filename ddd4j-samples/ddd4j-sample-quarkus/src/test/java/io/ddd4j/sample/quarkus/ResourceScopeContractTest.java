package io.ddd4j.sample.quarkus;

import io.ddd4j.sample.order.adapter.http.CatalogCqrsResource;
import io.ddd4j.sample.order.adapter.http.CatalogResource;
import io.ddd4j.sample.quarkus.goods.web.GoodsQueryResource;
import javax.enterprise.context.ApplicationScoped;
import javax.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Quarkus 资源的 CDI 作用域与商品交易入口的装配契约。
 */
class ResourceScopeContractTest {

    /** 商品交易路由由 CDI 单例承载，其余受检路由保留应用作用域。 */
    @Test
    void catalogUsesSingletonAndOtherResourcesUseApplicationScope() {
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
