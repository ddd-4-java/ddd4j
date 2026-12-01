package io.ddd4j.micronaut.projection;

import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import io.micronaut.context.ApplicationContext;
import org.junit.jupiter.api.Test;

/** 验证当前框架实际装配的消息和请求主体。 */
class MicronautCqrsRuntimeContractTest {
    /** 在框架默认配置下执行跨运行时契约。 */
    @Test
    void resolvesRequestProviders() throws Exception {
        try (ApplicationContext context = ApplicationContext.run()) {
            RuntimeFixtures.assertRequestProviders(context.getBean(I18nProvider.class), context.getBean(SubjectProvider.class));
        }
    }
}
