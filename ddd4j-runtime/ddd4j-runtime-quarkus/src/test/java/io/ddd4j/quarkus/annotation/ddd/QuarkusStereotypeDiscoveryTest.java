package io.ddd4j.quarkus.annotation.ddd;

import io.quarkus.test.junit.QuarkusTest;
import javax.enterprise.context.ApplicationScoped;
import javax.enterprise.context.RequestScoped;
import javax.enterprise.inject.Instance;
import javax.enterprise.inject.spi.BeanManager;
import javax.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 Arc 能发现服务构造型，并让普通领域对象留在容器之外。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
class QuarkusStereotypeDiscoveryTest {

    /**
     * 用来验证服务构造型可被 Arc 发现的组件。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @DomainService
    static class Service { }

    /**
     * 验证服务构造型与请求作用域组合时的 Bean 发现。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @DomainService
    @RequestScoped
    static class RequestService { }

    /**
     * 用作 Arc 发现行为对照的普通 Java 类型。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Plain { }

    /**
     * 验证领域实体注解不会让实体成为 CDI Bean。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @DomainEntity
    static class Entity { }

    /**
     * 验证值对象注解不会让值对象成为 CDI Bean。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @DomainValueObject
    static class Value { }

    @Inject BeanManager beanManager;
    /**
     * 容器查找到的服务组件。
     */
    @Inject Instance<Service> services;
    /**
     * 用来核对请求作用域服务发现的实例句柄。
     */
    @Inject Instance<RequestService> requestServices;
    /**
     * 用来核对普通对象是否被容器发现的实例句柄。
     */
    @Inject Instance<Plain> plain;
    /**
     * 用来确认领域实体未被托管的实例句柄。
     */
    @Inject Instance<Entity> entities;
    /**
     * 用来确认值对象未被托管的实例句柄。
     */
    @Inject Instance<Value> values;

    /**
     * Arc 发现服务组件并让领域对象保持非托管状态。
     */
    @Test
    void arcDiscoversTheServiceButLeavesDomainObjectsUnmanaged() {
        assertTrue(services.isResolvable());
        assertTrue(requestServices.isResolvable());
        assertEquals(ApplicationScoped.class, beanManager.resolve(beanManager.getBeans(Service.class)).getScope());
        assertEquals(RequestScoped.class, beanManager.resolve(beanManager.getBeans(RequestService.class)).getScope());
        assertTrue(plain.isUnsatisfied());
        assertTrue(entities.isUnsatisfied());
        assertTrue(values.isUnsatisfied());
    }
}
