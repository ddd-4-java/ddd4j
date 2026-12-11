package io.ddd4j.helidon.extension;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import javax.enterprise.context.Dependent;
import javax.enterprise.context.control.RequestContextController;
import javax.enterprise.event.Observes;
import javax.enterprise.inject.se.SeContainer;
import javax.enterprise.inject.se.SeContainerInitializer;
import javax.enterprise.inject.spi.AfterBeanDiscovery;
import javax.enterprise.inject.spi.Extension;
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
            SubjectProvider provider = BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).get();
            RequestContextController requests = container.select(RequestContextController.class).get();
            Subject previous = null;
            for (int i = 1; i <= 2; i++) {
                assertTrue(requests.activate());
                try {
                    Subject current = provider.getSubject();
                    assertSame(current, provider.getSubject());
                    assertNotSame(previous, current);
                    assertEquals(i - 1, subjects.destroyed.get());
                    previous = current;
                } finally {
                    requests.deactivate();
                }
                assertEquals(i, subjects.destroyed.get());
            }
        }
    }
}
