package io.ddd4j.quarkus.projection;

import io.ddd4j.quarkus.config.QuarkusProjectionConfig;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 在真实 Quarkus 容器中验证读侧管理器的启动和停止事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
@TestProfile(QuarkusRuntimeLifecycleTest.LegacyCronProfile.class)
class QuarkusRuntimeLifecycleTest {

    /**
     * 管理查询视图及其投影执行的组件。
     */
    @Inject
    QuarkusJpaViewManager viewManager;
    /**
     * 捕获组件启动时发布的事件。
     */
    @Inject
    Event<StartupEvent> startupEvents;
    /**
     * 捕获资源停止或请求结束的生命周期事件。
     */
    @Inject
    Event<ShutdownEvent> shutdownEvents;

    /**
     * 验证<code>viewManager.isRunning()</code>为真。
     */
    @Test
    void startupEventStartsViewManager() {
        viewManager.stop();
        startupEvents.fire(new StartupEvent());
        assertThat(viewManager.isRunning()).isTrue();
    }

    /**
     * 验证<code>viewManager.isRunning()</code>为假。
     */
    @Test
    void shutdownEventStopsViewManager() {
        viewManager.start();
        shutdownEvents.fire(new ShutdownEvent());
        assertThat(viewManager.isRunning()).isFalse();
    }

    /**
     * 使用独立的 Quarkus 测试容器，避免关闭事件停止其他套件中的投影。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static class LegacyCronProfile implements QuarkusTestProfile {
        /**
         * 通过 <code>Collections.singletonMap()</code> 取得当前测试需要的结果。
         *
         * @return 当前测试使用的结果，取自 <code>Collections.singletonMap(QuarkusProjectionConfig.CRON_KEY, "0/1 * * * * ?")</code>
         */
        @Override
        public Map<String, String> getConfigOverrides() {
            return Map.of(QuarkusProjectionConfig.MODE_KEY, "legacy",
                    QuarkusProjectionConfig.CRON_KEY, "0/1 * * * * ?");
        }
    }
}
