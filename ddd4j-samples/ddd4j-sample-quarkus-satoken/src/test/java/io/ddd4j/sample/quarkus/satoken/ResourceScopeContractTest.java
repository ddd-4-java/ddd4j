package io.ddd4j.sample.quarkus.satoken;

import io.ddd4j.sample.quarkus.satoken.adapter.web.resource.AuthenticationResource;
import io.ddd4j.sample.quarkus.satoken.adapter.web.resource.AuthorizationResource;
import io.ddd4j.sample.quarkus.satoken.adapter.web.resource.CatalogTradeResource;
import io.ddd4j.sample.quarkus.satoken.adapter.web.resource.GoodsQueryResource;
import io.ddd4j.sample.quarkus.satoken.adapter.web.resource.GoodsResource;
import org.junit.jupiter.api.Test;

import javax.enterprise.context.ApplicationScoped;
import javax.inject.Singleton;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Quarkus REST 资源在三条兼容线保持相同的 CDI 生命周期。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class ResourceScopeContractTest {

    /**
     * 验证<code>CatalogTradeResource.class.isAnnotationPresent(Singleton.class)</code>为真，<code>resource.isAnnotationPresent(ApplicationScoped.class)</code>为真。
     */
    @Test
    void resourcesAreApplicationScoped() {
        assertTrue(CatalogTradeResource.class.isAnnotationPresent(Singleton.class));
        for (Class<?> resource : new Class<?>[]{
                GoodsQueryResource.class,
                GoodsResource.class,
                AuthenticationResource.class,
                AuthorizationResource.class}) {
            assertTrue(resource.isAnnotationPresent(ApplicationScoped.class), resource.getName());
        }
    }
}
