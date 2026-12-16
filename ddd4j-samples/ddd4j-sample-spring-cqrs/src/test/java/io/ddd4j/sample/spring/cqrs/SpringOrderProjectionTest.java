package io.ddd4j.sample.spring.cqrs;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.constant.ProjectionConstants;
import io.ddd4j.metrics.OpenTelemetryProjectionMetrics;
import io.ddd4j.sample.app.projection.CatalogOrderView;
import io.ddd4j.sample.app.projection.ProjectedTradeOrderQuery;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.trade.event.TradeOrderCancelled;
import io.ddd4j.sample.domain.trade.event.TradeOrderPlaced;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.spring.cqrs.projection.SpringOrderProjection;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import org.junit.jupiter.api.Test;
import org.springframework.context.PayloadApplicationEvent;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 以真实 OTel SDK 检查失败重试时的订单快照、位置和投影指标。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SpringOrderProjectionTest {

    /**
     * 验证刷新失败保留旧快照、重试推进位置且指标准确计数。
     */
    @Test
    void failedRefreshKeepsPriorPositionAndReportsRetry() {
        InMemoryMetricReader reader = InMemoryMetricReader.create();
        try (SdkMeterProvider meters = SdkMeterProvider.builder().registerMetricReader(reader).build()) {
            TradeOrder order = TradeOrder.place("tenant", "A", 7, ImmutableList.of(TradeOrderItem.fromOffer(
                    "tenant", 1, new GoodsSkuOffer(3L, "Lunch", "Set", 1250L), 1L)));
            AtomicInteger reads = new AtomicInteger();
            CatalogOrderView view = new CatalogOrderView(query -> {
                int read = reads.incrementAndGet();
                if (read == 2) {
                    throw new IllegalStateException("订单连接中断");
                }
                return read == 1 ? order : order.cancel();
            });
            SpringOrderProjection projection = new SpringOrderProjection(view,
                    new OpenTelemetryProjectionMetrics(meters.get("orders")));
            ProjectedTradeOrderQuery query = new ProjectedTradeOrderQuery("tenant", "A");

            projection.onApplicationEvent(new PayloadApplicationEvent<>(this, new TradeOrderPlaced(order)));
            assertFalse(projection.advance("another", "A"));
            assertTrue(projection.advance("tenant", "A"));
            assertEquals("AWAITING_PAYMENT", view.handle(query).getOrderState());

            projection.onApplicationEvent(new PayloadApplicationEvent<>(this, new TradeOrderCancelled("tenant", 1L, "A")));
            assertThrows(IllegalStateException.class, () -> projection.advance("tenant", "A"));
            assertEquals(1, projection.position("tenant", "A"));
            assertEquals("AWAITING_PAYMENT", view.handle(query).getOrderState());
            assertTrue(projection.advance("tenant", "A"));
            assertEquals("CANCELLED", view.handle(query).getOrderState());
            assertEquals(2, projection.position("tenant", "A"));
            assertFalse(projection.advance("tenant", "A"));
            assertEquals(3, counter(reader, ProjectionConstants.OTel_METRIC_RUN_COUNT));
            assertEquals(2, counter(reader, ProjectionConstants.OTel_METRIC_EVENT_COUNT));
            assertEquals(1, counter(reader, ProjectionConstants.OTel_METRIC_RUN_ERROR));
            assertEquals(2, metric(reader, ProjectionConstants.OTel_METRIC_RUN_DURATION)
                    .getHistogramData().getPoints().iterator().next().getCount());
        }
    }

    /**
     * 读取本次样例运行的累计计数。
     *
     * @param reader 采集投影指标的内存读取器
     * @param name   计数器名称
     * @return 当前计数器的累积值
     */
    private long counter(InMemoryMetricReader reader, String name) {
        return metric(reader, name).getLongSumData().getPoints().iterator().next().getValue();
    }

    /**
     * 从测试 SDK 采集结果中查找指定指标。
     *
     * @param reader 采集投影指标的内存读取器
     * @param name   指标名称
     * @return 同名指标的采样数据
     */
    private MetricData metric(InMemoryMetricReader reader, String name) {
        return reader.collectAllMetrics().stream().filter(data -> name.equals(data.getName())).findFirst().orElseThrow(NoSuchElementException::new);
    }
}
