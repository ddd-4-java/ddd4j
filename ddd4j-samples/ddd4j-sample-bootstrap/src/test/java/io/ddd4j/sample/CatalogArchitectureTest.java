package io.ddd4j.sample;

import com.google.common.collect.ImmutableList;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.EvaluationResult;
import io.ddd4j.ddd.cola.rules.ColaDDDLayerRules;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.app.ReactiveCatalogService;
import io.ddd4j.sample.app.projection.CatalogOrderView;
import io.ddd4j.sample.app.projection.ProjectedTradeOrderQuery;
import io.ddd4j.sample.app.projection.TradeOrderSnapshot;
import io.ddd4j.sample.client.command.ConfirmTradePaymentCmd;
import io.ddd4j.sample.domain.InvalidDomainDependency;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.r2dbc.R2dbcTradeSession;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证商品交易示例的层间制品边界、聚合约束和投影并发顺序。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class CatalogArchitectureTest {
    /**
     * 构造架构测试所用的单行订单明细。
     *
     * @return 数量为一的示例订单明细
     */
    private static TradeOrderItem line() {
        return TradeOrderItem.fromOffer("tenant", 1, new GoodsSkuOffer(5L, "Book", "Edition", 1200L), 1L);
    }

    /**
     * 等待并发测试中的指定阶段，在超时或中断时使断言失败。
     *
     * @param latch 用来同步两个并发测试阶段的门闩
     * @throws AssertionError 等待门闩超时或当前线程被中断
     */
    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static URL artifact(Class<?> type) {
        return type.getProtectionDomain().getCodeSource().getLocation();
    }

    /**
     * 验证真实商品交易类满足 COLA 依赖规则。
     */
    @Test
    void catalogProductionClassesRespectColaBoundaries() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("io.ddd4j.sample");
        assertTrue(classes.contain(TradeOrder.class));
        assertTrue(classes.contain(CatalogApi.class));
        assertTrue(classes.contain(CatalogDatabase.class));
        assertTrue(classes.contain(CatalogService.class));
        assertTrue(classes.contain(ConfirmTradePaymentCmd.class));
        assertTrue(classes.contain(ReactiveCatalogApi.class));
        assertTrue(classes.contain(ReactiveCatalogService.class));
        assertTrue(classes.contain(R2dbcTradeSession.class));
        ColaDDDLayerRules.DOMAIN_NOT_DEPEND_ON_ADAPTER.check(classes);
        ColaDDDLayerRules.DOMAIN_NOT_DEPEND_ON_APPLICATION.check(classes);
        ColaDDDLayerRules.DOMAIN_NOT_DEPEND_ON_FRAMEWORK.check(classes);
        String root = "io.ddd4j.sample.";
        noClasses().that().resideInAPackage(root + "domain.goods..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "domain.trade..", root + "domain.rbac..").check(classes);
        noClasses().that().resideInAPackage(root + "domain.rbac..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "domain.goods..", root + "domain.trade..").check(classes);
        noClasses().that().resideInAPackage(root + "client..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "domain..", root + "app..", root + "adapter..",
                        root + "infrastructure..", root + "bootstrap..", root + "start..").check(classes);
        noClasses().that().resideInAPackage(root + "app..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "adapter..", root + "infrastructure..", root + "bootstrap..", root + "start..",
                        "io.ddd4j.data..", "io.r2dbc..", "org.apache.ibatis..", "com.baomidou..",
                        "javax.persistence..", "io.quarkus.hibernate..", "org.hibernate..").check(classes);
        noClasses().that().resideInAPackage(root + "infrastructure..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "client..", root + "app..", root + "adapter..",
                        root + "bootstrap..", root + "start..").check(classes);
        noClasses().that().resideInAPackage(root + "adapter..").should().dependOnClassesThat()
                .resideInAnyPackage(root + "infrastructure..", root + "bootstrap..", root + "start..").check(classes);
    }

    /**
     * 两种调用形式共用应用层和适配层，命令、领域模型与存储各有独立制品。
     */
    @Test
    void reactiveAndBlockingPathsShareBusinessLayers() {
        assertEquals(artifact(CatalogApi.class), artifact(ReactiveCatalogApi.class));
        assertEquals(artifact(CatalogService.class), artifact(ReactiveCatalogService.class));
        assertEquals(artifact(TradeOrder.class), artifact(TradeOrderQuery.class));
        assertEquals(6, Stream.of(ConfirmTradePaymentCmd.class, TradeOrder.class, CatalogService.class,
                        CatalogApi.class, CatalogDatabase.class, R2dbcTradeSession.class)
                .map(CatalogArchitectureTest::artifact).distinct().count());
    }

    /**
     * 验证真实的 app 包名同样会触发领域反向依赖违规。
     */
    @Test
    void domainDependingOnAppIsRejected() {
        JavaClasses classes = new ClassFileImporter()
                .importClasses(InvalidDomainDependency.class);
        EvaluationResult result = ColaDDDLayerRules.DOMAIN_NOT_DEPEND_ON_APPLICATION.evaluate(classes);
        assertTrue(result.hasViolation());
    }

    /**
     * 验证 HTTP 适配层和 JDBC 持久化层来自不同构建制品。
     */
    @Test
    void jdbcAndHttpAreDistinctArtifacts() {
        assertNotEquals(CatalogApi.class.getProtectionDomain().getCodeSource().getLocation(),
                CatalogDatabase.class.getProtectionDomain().getCodeSource().getLocation());
    }

    /**
     * 验证商品或订单聚合拒绝属于其他租户的子对象。
     */
    @Test
    void aggregatesRejectChildrenFromAnotherTenant() {
        GoodsSkuOffer offer = new GoodsSkuOffer(5L, "Book", "Edition", 1200L);
        TradeOrderItem line = TradeOrderItem.fromOffer("other-tenant", 1, offer, 1L);
        assertThrows(IllegalArgumentException.class,
                () -> TradeOrder.place("tenant", "O-1", 3L, ImmutableList.of(line)));
        GoodsSku sku = GoodsSku.unlimited("other-tenant", "S-1", "Edition", 1200L);
        assertThrows(IllegalArgumentException.class,
                () -> GoodsSpu.listPackage("tenant", "G-1", "Book", 3L, sku));
    }

    /**
     * 验证领域聚合未公开绕过校验入口的构建方法。
     */
    @Test
    void aggregateCannotBeBuiltWithoutItsValidatedEntryPoints() {
        assertThrows(NoSuchMethodException.class, () -> TradeOrder.class.getMethod("builder"));
        assertThrows(NoSuchMethodException.class, () -> GoodsSpu.class.getMethod("builder"));
        TradeOrderItem invalidLine = TradeOrderItem.builder().tenantId("tenant").quantity(-1L).unitPriceCent(1200L).build();
        assertThrows(IllegalArgumentException.class,
                () -> TradeOrder.place("tenant", "O-1", 3L, ImmutableList.of(invalidLine)));
    }

    /**
     * 验证还原的订单独立持有明细，调用方修改原始集合无法改变聚合。
     */
    @Test
    void restoredAggregateOwnsItsItemCollection() {
        ArrayList<TradeOrderItem> items = new ArrayList<>(ImmutableList.of(TradeOrderItem.builder()
                .id(9L).orderId(1L).tenantId("tenant").lineNo(1).skuId(5L)
                .productNameSnapshot("Book").skuNameSnapshot("Edition").quantity(1L).unitPriceCent(1200L).build()));
        TradeOrder order = TradeOrder.restore(1L, "tenant", "O-1", "GROUP_BUY", "VOUCHER", 3L, null,
                "AWAITING_PAYMENT", "PENDING", "NONE", null, null, 1200L, null,
                null, null, null, null, 0L, null, 0L, null, 0, items);
        items.clear();
        assertEquals(1, order.getItems().size());
        assertThrows(UnsupportedOperationException.class, () -> order.getItems().clear());
    }

    /**
     * 验证同一订单的第二次并发投影需等第一次发布后方可读取。
     *
     * @throws Exception 测试线程获取结果失败或等待超时
     */
    @Test
    void concurrentRebuildCannotReadTheSameKeyBeforeOlderRebuildPublishes() throws Exception {
        TradeOrder pending = TradeOrder.place("tenant", "O-1", 3L, ImmutableList.of(line()));
        TradeOrder confirmed = pending.confirmPayment(1200L, LocalDateTime.of(2026, 1, 1, 0, 0));
        AtomicReference<TradeOrder> persisted = new AtomicReference<>(pending);
        AtomicInteger reads = new AtomicInteger();
        CountDownLatch oldRead = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch newRead = new CountDownLatch(1);
        CountDownLatch secondRequest = new CountDownLatch(1);
        CatalogOrderView view = new CatalogOrderView(query -> {
            TradeOrder snapshot = persisted.get();
            if (reads.incrementAndGet() == 1) {
                oldRead.countDown();
                await(release);
            } else {
                newRead.countDown();
            }
            return snapshot;
        });

        TradeOrderQuery query = new TradeOrderQuery("tenant", "O-1");
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<TradeOrderSnapshot> older = workers.submit(() -> view.rebuild(query));
            await(oldRead);
            persisted.set(confirmed);
            Future<TradeOrderSnapshot> newer = workers.submit(() -> {
                secondRequest.countDown();
                return view.rebuild(query);
            });
            await(secondRequest);
            assertFalse(newRead.await(200, TimeUnit.MILLISECONDS));
            release.countDown();
            assertEquals("AWAITING_PAYMENT", older.get(5, TimeUnit.SECONDS).getOrderState());
            assertEquals("CONFIRMED", newer.get(5, TimeUnit.SECONDS).getOrderState());
            TradeOrderSnapshot result = view.handle(new ProjectedTradeOrderQuery("tenant", "O-1"));
            assertEquals("CONFIRMED", result.getOrderState());
            assertEquals(1200, result.getItems().get(0).getUnitPriceCent());
            assertThrows(UnsupportedOperationException.class, () -> result.getItems().clear());
        } finally {
            release.countDown();
            workers.shutdownNow();
        }
    }
}
