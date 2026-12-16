package io.ddd4j.sample.bootstrap;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.core.cqrs.query.DefaultQueryBus;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.app.ReactiveCatalogService;
import io.ddd4j.sample.app.executor.ReactiveCatalogCommands;
import io.ddd4j.sample.app.projection.ReactiveOrderView;
import io.ddd4j.sample.domain.trade.repository.ReactiveTradeSession;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 由响应式宿主提交交易端口和发布器。装配过程不订阅业务流。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ReactiveCatalogRuntime {
    private ReactiveCatalogRuntime() {
    }

    /**
     * 使用框架发布器启动普通交易。
     *
     * @param transactions 宿主提供的交易端口
     * @return 响应式 HTTP 入口
     */
    public static ReactiveCatalogApi start(ReactiveTradeSession transactions) {
        return start(transactions, CatalogRuntime.FRAMEWORK_EVENTS);
    }

    /**
     * 使用宿主事件发布器装配响应式交易。
     *
     * @param transactions 交易端口
     * @param publisher    提交后的发布器
     * @return 响应式 HTTP 入口
     */
    public static ReactiveCatalogApi start(ReactiveTradeSession transactions, DomainEventPublisher publisher) {
        ReactiveCatalogService service = new ReactiveCatalogService(Objects.requireNonNull(transactions),
                Objects.requireNonNull(publisher), Clock.systemUTC());
        return new ReactiveCatalogApi(service, new DefaultCommandBus(ImmutableList.of(new ReactiveCatalogCommands(service))),
                null, null);
    }

    /**
     * 复用已有交易并为当前宿主建立独立投影。
     *
     * @param api 原交易入口
     * @param bus 由原生框架创建命令总线
     * @return 带独立投影的查询入口
     */
    public static ReactiveCatalogApi cqrs(ReactiveCatalogApi api, Function<ReactiveCatalogCommands, CommandBus> bus) {
        ReactiveCatalogService service = api.service();
        ReactiveOrderView view = new ReactiveOrderView(service);
        return new ReactiveCatalogApi(service, bus.apply(new ReactiveCatalogCommands(service)),
                view, new DefaultQueryBus(ImmutableList.of(view)));
    }
}
