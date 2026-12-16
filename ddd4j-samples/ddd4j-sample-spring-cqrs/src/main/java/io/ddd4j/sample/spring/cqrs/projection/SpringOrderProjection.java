package io.ddd4j.sample.spring.cqrs.projection;

import io.ddd4j.core.cqrs.readmodel.*;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.app.projection.CatalogOrderView;
import io.ddd4j.sample.domain.trade.event.TradeOrderCancelled;
import io.ddd4j.sample.domain.trade.event.TradeOrderFulfilled;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.event.TradeOrderPlaced;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.opentelemetry.exporter.logging.LoggingMetricExporter;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.export.PeriodicMetricReader;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 在业务事务提交并发布事件后标记待刷新的订单，显式推进时从交易四表生成快照。
 *
 * <p>事件仅决定何时重新读取，金额和状态仍以已提交的交易数据为准。每个租户的每张订单
 * 只保留通知计数与检查点，不积压事件正文。进程重启时，检查点随内存视图一起重置。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringOrderProjection implements ApplicationListener<PayloadApplicationEvent<?>> {
    /**
     * 与查询总线共享的订单快照。
     */
    private final CatalogOrderView view;
    /**
     * 记录投影推进时的处理量、失败次数和耗时。
     */
    private final ProjectionMetrics metrics;
    /**
     * 按租户和订单号隔离变更通知计数及检查点。
     */
    private final Map<TradeOrderQuery, OrderStream> streams = new ConcurrentHashMap<>();

    /**
     * 绑定订单读模型和当前应用的投影指标。
     *
     * @param view    查询总线读取的同一个视图
     * @param metrics 当前应用的投影指标
     */
    public SpringOrderProjection(CatalogOrderView view, ProjectionMetrics metrics) {
        this.view = view;
        this.metrics = metrics;
    }

    /**
     * 在 XML 根容器中创建交易查询与投影共用的视图。
     *
     * @param api 由同一个业务服务提供已提交订单
     * @return 此应用独有的快照视图
     */
    public static CatalogOrderView orderView(CatalogApi api) {
        return new CatalogOrderView(api::readCommittedOrder);
    }

    /**
     * 本地示范通过 OTel 的定时日志导出器观察实际计数与耗时，容器关闭时停止采集。
     *
     * @return 由根容器管理生命周期的指标提供器
     */
    public static SdkMeterProvider meterProvider() {
        return SdkMeterProvider.builder()
                .registerMetricReader(PeriodicMetricReader.create(LoggingMetricExporter.create())).build();
    }

    /**
     * 根据提交后发布的领域事件定位需要刷新快照的订单。
     *
     * @param event 由 Spring 传递的领域事件载荷
     */
    @Override
    public void onApplicationEvent(PayloadApplicationEvent<?> event) {
        Object payload = event.getPayload();
        if (payload instanceof TradeOrderPlaced) {
            TradeOrderPlaced placed = (TradeOrderPlaced) payload;
            received(placed.getTenantId(), placed.getOrderNo());
        } else if (payload instanceof TradeOrderPaymentConfirmed) {
            TradeOrderPaymentConfirmed paid = (TradeOrderPaymentConfirmed) payload;
            received(paid.getTenantId(), paid.getOrderNo());
        } else if (payload instanceof TradeOrderCancelled) {
            TradeOrderCancelled cancelled = (TradeOrderCancelled) payload;
            received(cancelled.getTenantId(), cancelled.getOrderNo());
        } else if (payload instanceof TradeOrderFulfilled) {
            TradeOrderFulfilled fulfilled = (TradeOrderFulfilled) payload;
            received(fulfilled.getTenantId(), fulfilled.getOrderNo());
        }
    }

    /**
     * 为指定订单登记一次待处理的变更。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单号
     */
    private void received(String tenant, String orderNo) {
        streams.computeIfAbsent(new TradeOrderQuery(tenant, orderNo), key -> new OrderStream())
                .received.incrementAndGet();
    }

    /**
     * 消费本轮开始前已收到的事件。读表期间新增的通知留到下一次推进。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单号
     * @return 已消费事件时为真，无通知时由显式重建接口直接复读交易表
     */
    public boolean advance(String tenant, String orderNo) {
        TradeOrderQuery order = new TradeOrderQuery(tenant, orderNo);
        OrderStream stream = streams.get(order);
        return Objects.nonNull(stream) && stream.advance(order, view, metrics);
    }

    /**
     * 读取指定订单的内存检查点。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单号
     * @return 当前进程已经处理的订单事件数
     */
    public long position(String tenant, String orderNo) {
        OrderStream stream = streams.get(new TradeOrderQuery(tenant, orderNo));
        return Objects.isNull(stream) ? 0 : stream.position(view.getStreamId());
    }

    /**
     * 每个订单独立持有内存检查点。指标标签始终使用视图名，避免按订单和租户生成高基数标签。
     */
    private static final class OrderStream implements ProjectionCommitter {
        /**
         * 本次应用启动以来收到的变更通知数。
         */
        private final AtomicLong received = new AtomicLong();
        /**
         * 只存储本订单的投影位置。
         */
        private final ProjectionService service = new DefaultProjectionService(new InMemoryProjectionPositionRepository());

        /**
         * 在提交锁内读取已生效的位置。
         *
         * @param streamId 订单视图的流名称
         * @return 完成处理的事件数
         */
        private synchronized long position(String streamId) {
            return service.readProjectionPosition(streamId);
        }

        /**
         * 分批推进至本轮启动时已收到的变更位置。
         *
         * @param order   需刷新的租户及订单号
         * @param view    提供快照更新入口的共享视图
         * @param metrics 记录本轮推进结果的指标实现
         * @return 有新通知并完成推进时为真
         */
        private synchronized boolean advance(TradeOrderQuery order, CatalogOrderView view, ProjectionMetrics metrics) {
            long until = received.get();
            if (position(view.getStreamId()) >= until) {
                return false;
            }
            EventChunkReader<TradeOrderQuery> reader = (stream, from, size, types) -> {
                int count = Math.toIntExact(Math.min(until - from, size));
                return new EventChunk<>(Collections.nCopies(count, order), from + count);
            };
            ProjectionRunner<TradeOrderQuery> runner = new ProjectionRunner<>(service, reader, metrics, this);
            while (position(view.getStreamId()) < until) {
                runner.runOnce(view);
            }
            return true;
        }

        /**
         * 同一把锁保护位置读取和推进。先暂存位置，再以一次原子替换发布单个订单快照。
         * 读取或转换失败时旧快照不变，在释放锁之前恢复检查点。
         *
         * @param streamId         投影视图的流名称
         * @param expectedPosition 本批读取前的检查点
         * @param nextPosition     本批刷新成功后的目标位置
         * @param work             从已提交订单构建快照的操作
         * @return 本批提交成功或已由其他批次推进的结果
         */
        @Override
        public synchronized ProjectionCommitResult commit(String streamId, long expectedPosition,
                                                          long nextPosition, ProjectionWork work) {
            if (position(streamId) != expectedPosition) {
                return ProjectionCommitResult.SUPERSEDED;
            }
            service.updateProjectionPosition(streamId, nextPosition);
            try {
                work.run();
                return ProjectionCommitResult.COMMITTED;
            } catch (RuntimeException | Error failure) {
                service.updateProjectionPosition(streamId, expectedPosition);
                throw failure;
            }
        }
    }
}
