package io.ddd4j.sample.quarkus.satoken;

import io.ddd4j.sample.quarkus.satoken.goods.web.GoodsQueryResource;
import io.ddd4j.sample.quarkus.satoken.goods.web.GoodsResource;
import io.ddd4j.sample.quarkus.satoken.rbac.AuthenticationResource;
import io.ddd4j.sample.quarkus.satoken.rbac.AuthorizationResource;
import javax.enterprise.context.ApplicationScoped;
import javax.inject.Singleton;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Quarkus 资源的 CDI 作用域与商品交易入口的装配契约。
 */
class ResourceScopeContractTest {

    /** 商品交易路由由 CDI 单例承载，其余受检路由保留应用作用域。 */
    @Test
    void catalogUsesSingletonAndOtherResourcesUseApplicationScope() {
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
