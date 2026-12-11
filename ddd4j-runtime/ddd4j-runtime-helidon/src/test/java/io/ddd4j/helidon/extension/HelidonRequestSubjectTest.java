package io.ddd4j.helidon.extension;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.control.RequestContextController;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.enterprise.inject.spi.AfterBeanDiscovery;
import jakarta.enterprise.inject.spi.Extension;
import org.junit.jupiter.api.Test;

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
                    .destroyWith((subject, context) -> {
                        destroyed.incrementAndGet();
                        context.release();
                    });
        }
    }

    @Test
    void releasesEachDependentSubjectAtRequestEnd() {
        Subjects subjects = new Subjects();
        try (SeContainer container = SeContainerInitializer.newInstance().disableDiscovery()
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
                } finally {
                    requests.deactivate();
                }
                assertEquals(i, subjects.destroyed.get());
            }
        }
    }
}
