package io.ddd4j.dropwizard;

import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.runtime.testkit.RuntimeFixtures;
import io.dropwizard.core.Configuration;
import io.dropwizard.core.setup.Environment;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

/** 验证当前框架实际装配的消息和请求主体。 */
class Ddd4jBundleCollectionContractTest {
    /** 在框架默认配置下执行跨运行时契约。 */
    @Test
    void resolvesRequestProviders() throws Exception {
        Environment environment = Mockito.mock(Environment.class, Mockito.RETURNS_DEEP_STUBS);
        new Ddd4jBundle<Configuration>().run(new Configuration(), environment);
        var managed = ArgumentCaptor.forClass(Ddd4jDropwizardRuntime.class);
        Mockito.verify(environment.lifecycle()).manage(managed.capture());
        try (var runtime = managed.getValue()) {
            runtime.start();
            RuntimeFixtures.assertRequestProviders(BaseContext.get(SpiKeys.I18N_PROVIDER, I18nProvider.class).orElseThrow(),
                    BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElseThrow());
        }
    }
}
