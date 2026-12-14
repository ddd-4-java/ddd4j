package io.ddd4j.quarkus.projection;

import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.quarkus.config.QuarkusProjectionConfig;
import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.transaction.Transactional;

/**
 * durable 管线的 CDI/JTA 边界；事件执行及进度规则完全复用 core。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Singleton
@ActivateRequestContext
@IfBuildProperty(name = QuarkusProjectionConfig.MODE_KEY, stringValue = QuarkusProjectionConfig.DURABLE)
public class QuarkusProjectionRunner extends ProjectionRunner<Object> {
    /**
     * 注入明确的事件源、位置服务和可选指标。
     *
     * @param service 位置服务
     * @param reader  事件来源
     * @param metrics 可选运行指标
     */
    @Inject
    public QuarkusProjectionRunner(ProjectionService service, EventChunkReader<Object> reader,
                                   Instance<ProjectionMetrics> metrics) {
        super(service, reader, metrics.isResolvable() ? metrics.get() : null);
        if (metrics.isAmbiguous()) {
            throw new IllegalStateException("Multiple ProjectionMetrics beans are available");
        }
    }

    /**
     * 同一事务覆盖业务视图与位置更新；异常交给 JTA 回滚。
     *
     * @param view 本次执行的投影视图
     * @return 本次投影执行的处理结果
     */
    @Override
    @Transactional
    public EventChunk<Object> runOnce(ProjectionView<Object> view) {
        return super.runOnce(view);
    }
}
