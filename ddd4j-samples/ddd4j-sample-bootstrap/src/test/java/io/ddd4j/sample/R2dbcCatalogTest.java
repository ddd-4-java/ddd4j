package io.ddd4j.sample;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.ddd.event.DomainEvent;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.ddd.event.EntityId;
import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.bootstrap.ReactiveCatalogRuntime;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.infrastructure.r2dbc.R2dbcTradeSession;
import io.ddd4j.sample.infrastructure.r2dbc.repository.R2dbcGoodsSpuRepository;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 在真实 MySQL 中核对响应式交易的事务、租户边界和提交后事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers
class R2dbcCatalogTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.0.36");
    private static final String GOODS = "{\"spuName\":\"Lunch\",\"skuCode\":\"S1\",\"skuName\":\"Weekday\",\"salePriceCent\":1250,\"shopId\":7}\n";
    private static final String ORDER = "{\"shopId\":7,\"items\":[{\"skuCode\":\"S1\",\"quantity\":2},{\"skuCode\":\"S1\",\"quantity\":1}]}\n";
    private static final String PAYMENT = "{\"paidAmountCent\":3750}\n";

    private static void expect(int status, Mono<Reply> response) {
        StepVerifier.create(response).assertNext(reply -> assertEquals(status, reply.getStatus(), reply.getBody()))
                .expectComplete().verify(Duration.ofSeconds(15));
    }

    /**
     * 同一编号按租户隔离，失败的明细写入不得留下父行。
     */
    @Test
    void commitsBeforePublishingAndRollsBackDuplicateSku() {
        List<DomainEvent<?>> published = new CopyOnWriteArrayList<>();
        ReactiveCatalogApi api = ReactiveCatalogRuntime.start(R2dbcTradeSession.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword()),
                new DomainEventPublisher() {
                    @Override
                    public <ID extends EntityId> void publish(DomainEvent<ID> event) {
                        published.add(event);
                    }
                });
        expect(201, api.createGoods("east", "book", GOODS));
        expect(409, api.createGoods("east", "duplicate", GOODS));
        expect(404, api.goods("east", "duplicate"));
        expect(201, api.createGoods("west", "book", GOODS));
        expect(404, api.placeOrder("east", "one", ORDER.replace(":7", ":8")));
        expect(201, api.placeOrder("east", "one", ORDER));
        expect(409, api.placeOrder("east", "one", ORDER));
        expect(404, api.order("west", "one"));
        expect(400, api.confirmPayment(" ", "east", "one", PAYMENT));
        expect(409, api.confirmPayment("east", "one", PAYMENT.replace("3750", "1")));
        assertEquals(1, published.size());
        StepVerifier.create(Mono.zip(api.confirmPayment("east", "one", PAYMENT),
                        api.confirmPayment("east", "one", PAYMENT)))
                .assertNext(pair -> {
                    assertEquals(200, pair.getT1().getStatus());
                    assertEquals(200, pair.getT2().getStatus());
                    assertEquals(pair.getT1().getPayload(), pair.getT2().getPayload());
                }).expectComplete().verify(Duration.ofSeconds(15));
        expect(200, api.confirmPayment("east", "one", PAYMENT));
        assertEquals(2, published.size());
        StepVerifier.create(api.order("east", "one")).assertNext(reply -> {
            assertEquals(200, reply.getStatus());
            assertEquals("CONFIRMED", reply.getPayload().path("orderState").asText());
            assertEquals(3750, reply.getPayload().path("grossAmountCent").asLong());
            assertEquals(2, reply.getPayload().path("items").size());
        }).expectComplete().verify(Duration.ofSeconds(15));
        expect(200, api.fulfillOrder("east", "one"));
        expect(409, api.cancelOrder("east", "one"));
        assertEquals(3, published.size());
    }

    /**
     * 已执行两张表的 INSERT 后取消订阅，再用相同业务键重建，验证回滚和锁释放。
     */
    @Test
    void cancellationRollsBackParentAndSkuAndKeepsQueryScope() throws Exception {
        R2dbcTradeSession session = R2dbcTradeSession.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        String tenant = "cancel";
        GoodsSpu item = GoodsSpu.listPackage(tenant, "A", "Lunch", 7L,
                GoodsSku.unlimited(tenant, "S", "Pack", 500L));
        CompletableFuture<Void> inserted = new CompletableFuture<>();
        CompletableFuture<Void> pending = session.execute(tenant, (goods, orders) -> goods.save(item)
                .doOnNext(saved -> inserted.complete(null)).then(Mono.<Void>never())).toFuture();
        try {
            inserted.get(15, TimeUnit.SECONDS);
        } finally {
            pending.cancel(true);
        }
        GoodsSpuQuery excluded = new GoodsSpuQuery(tenant, null);
        excluded.ors("spuCode", "C", "spuName", "Dinner");
        GoodsSpuQuery other = new GoodsSpuQuery("other", null);
        other.ignoreTenantId();
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.save(item)
                                .then(goods.findList(excluded).count()))
                        .concatWith(session.execute("other", (goods, orders) -> goods.findList(other).count())))
                .expectNext(0L, 0L).expectComplete().verify(Duration.ofSeconds(15));
    }

    /**
     * 沿同一响应式事务链修改商品，验证分页、逻辑删除、操作人和异常回滚。
     */
    @Test
    void maintainsScopedGoodsAndSkuPrices() {
        R2dbcTradeSession session = R2dbcTradeSession.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        String tenant = "maintenance";
        GoodsSpu item = GoodsSpu.listPackage(tenant, "A", "Lunch", 7L,
                GoodsSku.unlimited(tenant, "S1", "Pack", 500L));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.save(item))
                .contextWrite(context -> context.put("sample.operatorId", 91L)))
                .assertNext(saved -> assertEquals(91L, saved.getCreatedBy()))
                .expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.lockByCode("A")
                .map(locked -> locked.rename("New Lunch").changeSale(false)
                        .changePrices(ImmutableMap.of("S1", 650L))
                        .addSkus(ImmutableList.of(GoodsSku.unlimited(tenant, "S2", "Family", 900L))))
                .flatMap(goods::replace)).contextWrite(context -> context.put("sample.operatorId", 92L)))
                .assertNext(saved -> {
                    assertEquals(91L, saved.getCreatedBy());
                    assertEquals(92L, saved.getUpdatedBy());
                    assertEquals(0, saved.getIsOnSale());
                    assertEquals(650L, saved.getSkus().get(0).getSalePriceCent());
                    assertEquals(92L, saved.getSkus().get(0).getUpdatedBy());
                    assertEquals(92L, saved.getSkus().get(1).getCreatedBy());
                }).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.lockByCode("A")
                .flatMap(goods::deleteGoods).then(Mono.error(new IllegalStateException("业务回滚")))))
                .expectErrorMessage("业务回滚").verify(Duration.ofSeconds(15));
        GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
        query.like(GoodsSpu::getSpuName, "unc");
        query.orderByDesc(GoodsSpu::getId);
        query.current(1).size(2);
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.page(query)))
                .assertNext(page -> {
                    assertEquals(1, page.getTotal());
                    assertEquals("New Lunch", page.getRecords().get(0).getSpuName());
                    assertEquals(2, page.getRecords().get(0).getSkus().size());
                }).expectComplete().verify(Duration.ofSeconds(15));
        GoodsSpuQuery other = new GoodsSpuQuery("elsewhere", null);
        other.ignoreTenantId();
        other.orderByDesc(GoodsSpu::getId).current(1).size(2);
        StepVerifier.create(session.execute("elsewhere", (goods, orders) -> goods.page(other)))
                .assertNext(page -> assertEquals(0L, page.getTotal())).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute("elsewhere", (goods, orders) -> goods.lockByCode("A")))
                .expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.lockByCode("A")
                .map(locked -> locked.removeSku("S1")).flatMap(goods::replace)))
                .assertNext(saved -> assertEquals(ImmutableList.of("S2"), saved.getSkus().stream().map(GoodsSku::getSkuCode).collect(ImmutableList.toImmutableList())))
                .expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.lockByCode("A")
                .flatMap(goods::deleteGoods))).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.page(query)))
                .assertNext(page -> assertEquals(0L, page.getTotal())).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.findByCode("A")))
                .expectComplete().verify(Duration.ofSeconds(15));
    }

    /**
     * 在不同事务中通过响应式通用入口修改和删除，拒绝旧快照覆盖新增规格。
     */
    @Test
    void reactiveAggregateWritesRejectStaleSnapshots() {
        R2dbcTradeSession session = R2dbcTradeSession.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        String tenant = "reactive-crud";
        GoodsSpu initial = GoodsSpu.listPackage(tenant, "A", "Lunch", 7L,
                GoodsSku.unlimited(tenant, "S1", "Pack", 500L));
        Mono<GoodsSpu> original = session.execute(tenant, (goods, orders) -> goods.save(initial)).cache();
        StepVerifier.create(original.flatMap(before -> session.execute(tenant, (goods, orders) ->
                        ((R2dbcGoodsSpuRepository) goods).updateById(before.changePrices(ImmutableMap.of("S1", 800L))
                                .addSkus(ImmutableList.of(GoodsSku.unlimited(tenant, "S2", "Family", 950L)))))))
                .assertNext(saved -> assertEquals(2, saved.getSkus().size()))
                .expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(original.flatMap(before -> session.execute(tenant, (goods, orders) ->
                        goods.replace(before.rename("Stale")))))
                .expectError(GoodsStateConflict.class).verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.findByCode("A")
                .doOnNext(saved -> {
                    assertEquals(2, saved.getSkus().size());
                    assertEquals(800L, saved.getSkus().get(0).getSalePriceCent());
                }).flatMap(saved -> ((R2dbcGoodsSpuRepository) goods).deleteById(saved.id()))))
                .expectNext(1).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(session.execute(tenant, (goods, orders) -> goods.findByCode("A")))
                .expectComplete().verify(Duration.ofSeconds(15));
    }

    /**
     * 响应式确认和取消由不同的操作人订阅，交易审计和首次确认审计分别保存。
     */
    @Test
    void reactivePaymentSnapshotSurvivesCancellation() {
        R2dbcTradeSession session = R2dbcTradeSession.open(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        String tenant = "reactive-audit";
        GoodsSpu initial = GoodsSpu.listPackage(tenant, "A", "Lunch", 7L,
                GoodsSku.unlimited(tenant, "S1", "Pack", 500L));
        LocalDateTime paidAt = LocalDateTime.of(2026, 12, 15, 11, 15, 20, 123000000);
        Mono<TradeOrder> placed = session.execute(tenant, (goods, orders) -> goods.save(initial)
                .then(Mono.defer(() -> goods.findOffer(7L, "S1")))
                .flatMap(offer -> orders.save(TradeOrder.place(tenant, "SNAPSHOT", 7L,
                        ImmutableList.of(TradeOrderItem.fromOffer(tenant, 1, offer, 1L))))));
        Mono<TradeOrder> confirmed = placed.flatMap(order -> session.execute(tenant, (goods, orders) ->
                orders.updateById(order.confirmPayment(500L, paidAt, "pay-key"))))
                .contextWrite(context -> context.put("sample.operatorId", 72L)).cache();
        StepVerifier.create(confirmed)
                .assertNext(order -> {
                    assertEquals(72L, order.paymentConfirmedBy());
                    assertEquals(paidAt, order.paymentConfirmedTime());
                    assertEquals(paidAt, order.getUpdatedTime());
                }).expectComplete().verify(Duration.ofSeconds(15));
        StepVerifier.create(confirmed.flatMap(first -> session.execute(tenant, (goods, orders) ->
                        orders.updateById(first.cancel())).contextWrite(context -> context.put("sample.operatorId", 83L))
                .then(session.execute(tenant, (goods, orders) -> orders.findByOrderNo("SNAPSHOT")))
                .doOnNext(current -> {
                    assertEquals("CANCELLED", current.getOrderState());
                    assertEquals(83L, current.getUpdatedBy());
                    assertEquals(first, current.paymentSnapshot());
                }))).expectNextCount(1).expectComplete().verify(Duration.ofSeconds(15));
    }
}
