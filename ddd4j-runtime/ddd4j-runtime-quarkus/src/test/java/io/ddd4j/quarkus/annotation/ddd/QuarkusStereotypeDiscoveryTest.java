package io.ddd4j.quarkus.annotation.ddd;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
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

    @Inject Instance<Service> services;
    @Inject Instance<RequestService> requestServices;
    @Inject Instance<Plain> plain;
    @Inject Instance<Entity> entities;
    @Inject Instance<Value> values;

    @Test
    void arcDiscoversTheServiceButLeavesDomainObjectsUnmanaged() {
        assertTrue(services.isResolvable());
        assertEquals(ApplicationScoped.class, services.getHandle().getBean().getScope());
        assertEquals(RequestScoped.class, requestServices.getHandle().getBean().getScope());
        assertTrue(plain.isUnsatisfied());
        assertTrue(entities.isUnsatisfied());
        assertTrue(values.isUnsatisfied());
    }
}
