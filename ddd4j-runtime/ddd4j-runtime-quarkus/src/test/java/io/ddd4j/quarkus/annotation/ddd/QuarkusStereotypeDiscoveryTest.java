package io.ddd4j.quarkus.annotation.ddd;

import io.quarkus.test.junit.QuarkusTest;
import javax.enterprise.context.ApplicationScoped;
import javax.enterprise.context.RequestScoped;
import javax.enterprise.inject.Instance;
import javax.enterprise.inject.spi.BeanManager;
import javax.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class QuarkusStereotypeDiscoveryTest {

    @DomainService
    static class Service { }

    @DomainService
    @RequestScoped
    static class RequestService { }

    static class Plain { }

    @DomainEntity
    static class Entity { }

    @DomainValueObject
    static class Value { }

    @Inject BeanManager beanManager;
    @Inject Instance<Service> services;
    @Inject Instance<RequestService> requestServices;
    @Inject Instance<Plain> plain;
    @Inject Instance<Entity> entities;
    @Inject Instance<Value> values;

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
