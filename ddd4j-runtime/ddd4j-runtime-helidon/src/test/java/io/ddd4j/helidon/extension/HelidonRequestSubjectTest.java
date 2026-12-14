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

/**
 * 验证 Helidon 在每个请求结束时释放依赖作用域的主体实例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class HelidonRequestSubjectTest {
    /**
     * 允许 Helidon 3 为隔离的 CDI 生命周期用例显式创建初始化器。
     *
     * @return 为当前用例单独创建的 CDI 初始化器
     */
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

    /**
     * 每次请求结束时释放该请求取得的依赖作用域主体。
     */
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

    /**
     * 用于启动 CDI 测试归档的依赖作用域 Bean。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Dependent
    static class TestArchive {
    }

    /**
     * 在测试容器中注册主体并统计实例的创建与销毁。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Subjects implements Extension {
        /**
         * 请求结束时已销毁的主体实例数。
         */
        final AtomicInteger destroyed = new AtomicInteger();

        /**
         * 在 CDI 发现阶段注册可追踪销毁次数的主体 Bean。
         *
         * @param event 用于注册测试主体的 CDI 容器发现事件
         */
        void register(@Observes AfterBeanDiscovery event) {
            event.addBean().addType(Subject.class).scope(Dependent.class)
                    .createWith(context -> mock(Subject.class))
                    .destroyWith((subject, context) -> destroyed.incrementAndGet());
        }
    }
}
