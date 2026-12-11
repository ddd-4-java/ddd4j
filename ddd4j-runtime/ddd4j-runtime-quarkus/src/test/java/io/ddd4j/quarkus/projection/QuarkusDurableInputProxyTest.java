package io.ddd4j.quarkus.projection;

import java.util.Collections;
import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.quarkus.config.QuarkusProjectionConfig;
import io.quarkus.arc.ClientProxy;
import io.quarkus.runtime.StartupEvent;
import javax.enterprise.inject.Instance;
import javax.enterprise.inject.spi.BeanManager;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuarkusDurableInputProxyTest {

    @Test
    void rejectsPlaceholderImplementationsBehindInterfaceProxies() {
        QuarkusJpaViewManager manager = new QuarkusJpaViewManager();
        manager.config = mock(Config.class);
        when(manager.config.getOptionalValue(QuarkusProjectionConfig.MODE_KEY, String.class))
                .thenReturn(Optional.of(QuarkusProjectionConfig.DURABLE));
        manager.beanManager = mock(BeanManager.class);
        when(manager.beanManager.getBeans(QuarkusJpaProjectionService.class)).thenReturn(Collections.emptySet());
        EventChunkReader<Object> proxy = mock(EventChunkReader.class, withSettings().extraInterfaces(ClientProxy.class));
        when(((ClientProxy) proxy).arc_contextualInstance()).thenReturn(new NoopEventChunkReader<>());
        manager.readers = resolved(proxy);
        assertTrue(assertThrows(IllegalStateException.class, () -> manager.onStart(new StartupEvent()))
                .getMessage().contains("NoopEventChunkReader"));

        manager.readers = resolved((stream, from, size, types) -> EventChunk.empty(from));
        ProjectionPositionRepository positions = mock(ProjectionPositionRepository.class,
                withSettings().extraInterfaces(ClientProxy.class));
        when(((ClientProxy) positions).arc_contextualInstance()).thenReturn(new InMemoryProjectionPositionRepository());
        manager.positionRepositories = resolved(positions);
        assertTrue(assertThrows(IllegalStateException.class, () -> manager.onStart(new StartupEvent()))
                .getMessage().contains("in-memory positions"));
    }

    @SuppressWarnings("unchecked")
    private static <T> Instance<T> resolved(T object) {
        Instance<T> instance = mock(Instance.class);
        when(instance.isResolvable()).thenReturn(true);
        when(instance.get()).thenReturn(object);
        return instance;
    }
}
