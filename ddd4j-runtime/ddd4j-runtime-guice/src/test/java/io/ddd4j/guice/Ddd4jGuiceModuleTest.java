package io.ddd4j.guice;

import com.google.inject.Guice;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import org.junit.jupiter.api.Test;

/** 验证当前框架实际装配的消息和请求主体。 */
class Ddd4jGuiceModuleTest {
    /** 在框架默认配置下执行跨运行时契约。 */
    @Test
    void resolvesRequestProviders() throws Exception {
        var injector = Guice.createInjector(Ddd4jGuiceModule.basic());
        try (Ddd4jGuiceRuntime runtime = injector.getInstance(Ddd4jGuiceRuntime.class)) {
            RuntimeFixtures.assertRequestProviders(injector.getInstance(I18nProvider.class),
                    injector.getInstance(SubjectProvider.class));
        }
    }
}
