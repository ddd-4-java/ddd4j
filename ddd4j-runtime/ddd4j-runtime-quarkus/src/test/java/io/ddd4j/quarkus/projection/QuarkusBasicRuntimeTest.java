package io.ddd4j.quarkus.projection;

import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.inject.spi.CDI;
import org.junit.jupiter.api.Test;

/** 验证当前框架实际装配的消息和请求主体。 */
@QuarkusTest
class QuarkusBasicRuntimeTest {
    /** 在框架默认配置下执行跨运行时契约。 */
    @Test
    void resolvesRequestProviders() throws Exception {
        RuntimeFixtures.assertRequestProviders(CDI.current().select(I18nProvider.class).get(),
                CDI.current().select(SubjectProvider.class).get());
    }
}
