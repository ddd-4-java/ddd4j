package io.ddd4j.sample.quarkus;

import io.ddd4j.sample.adapter.http.jaxrs.CatalogCqrsResource;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogResource;
import io.ddd4j.sample.quarkus.adapter.web.resource.CatalogTradeResource;
import io.ddd4j.sample.quarkus.adapter.web.resource.GoodsQueryResource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Quarkus REST 资源在三条兼容线保持相同的 CDI 生命周期。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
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

    /**
     * 验证两个共享路由基类只提供构造器注入入口，资源创建后不能再替换交易服务。
     */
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
