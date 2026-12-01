package io.ddd4j.helidon;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import jakarta.enterprise.inject.spi.BeanManager;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/** 验证当前框架实际装配的消息和请求主体。 */
class Ddd4jHelidonExtensionTest {
    /** 在框架默认配置下执行跨运行时契约。 */
    @Test
    void resolvesRequestProviders() throws Exception {
        var extension = new Ddd4jHelidonExtension();
        try {
            extension.start(null, Mockito.mock(BeanManager.class));
            RuntimeFixtures.assertRequestProviders(BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class).orElseThrow(),
                    BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow());
        } finally {
            extension.stop(null);
        }
    }
}
