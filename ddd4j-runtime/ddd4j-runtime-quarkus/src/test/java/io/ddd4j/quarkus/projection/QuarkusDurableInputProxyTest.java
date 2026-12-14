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

/**
 * 验证持久投影启动时能识别接口代理背后的占位实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class QuarkusDurableInputProxyTest {

    /**
     * 能够识别并拒绝接口代理背后的占位实现。
     */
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

    /**
     * 模拟 CDI 已解析出唯一实现的查找结果。
     *
     * @param <T>    容器查找的 Bean 类型
     * @param object 由容器查找返回的实例
     * @return 返回给定对象的 CDI 实例句柄
     */
    @SuppressWarnings("unchecked")
    private static <T> Instance<T> resolved(T object) {
        Instance<T> instance = mock(Instance.class);
        when(instance.isResolvable()).thenReturn(true);
        when(instance.get()).thenReturn(object);
        return instance;
    }
}
