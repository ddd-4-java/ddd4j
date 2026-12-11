package io.ddd4j.helidon.extension;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.helidon.microprofile.cdi.HelidonContainerInitializer;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.control.RequestContextController;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.enterprise.inject.spi.AfterBeanDiscovery;
import jakarta.enterprise.inject.spi.Extension;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class HelidonRequestSubjectTest {
    @Dependent
    static class TestArchive { }

    static class Subjects implements Extension {
        final AtomicInteger destroyed = new AtomicInteger();

        void register(@Observes AfterBeanDiscovery event) {
            event.addBean().addType(Subject.class).scope(Dependent.class)
                    .createWith(context -> mock(Subject.class))
                    .destroyWith((subject, context) -> destroyed.incrementAndGet());
        }
    }

    @Test
    void releasesEachDependentSubjectAtRequestEnd() {
        Subjects subjects = new Subjects();
        try (SeContainer container = containerInitializer().disableDiscovery()
                .addBeanClasses(TestArchive.class).addExtensions(new Ddd4jHelidonExtension(), subjects).initialize()) {
            SubjectProvider provider = BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow();
            RequestContextController requests = container.select(RequestContextController.class).get();
            Subject previous = null;
            for (int i = 1; i <= 2; i++) {
                assertTrue(requests.activate());
                try {
                    Subject current = provider.getSubject();
                    assertSame(current, provider.getSubject());
                    assertNotSame(previous, current);
                    previous = current;
                    assertEquals(i - 1, subjects.destroyed.get());
                } finally {
                    requests.deactivate();
                }
                assertEquals(i, subjects.destroyed.get());
            }
        }
    }

    /** 允许 Helidon 3 为隔离的 CDI 生命周期用例显式创建初始化器。 */
    private static SeContainerInitializer containerInitializer() {
        String key = "mp.initializer.allow";
        String previous = System.setProperty(key, "true");
        try {
            return new HelidonContainerInitializer();
        } finally {
            if (Objects.isNull(previous)) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, previous);
            }
        }
    }
}
