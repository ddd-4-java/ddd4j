package io.ddd4j.sample.app;

import com.google.common.collect.ImmutableList;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.trade.event.TradeOrderFulfilled;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 直接调用聚合，验证不依赖 HTTP 校验或 ORM 过滤的业务约束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class AggregateInvariantTest {
    private static final LocalDateTime PAID = LocalDateTime.of(2026, 12, 15, 9, 0);

    private TradeOrderItem line() {
        return TradeOrderItem.fromOffer("T", 1, new GoodsSkuOffer(7L, "茶", "一盒", 1200L), 2L);
    }

    @Test
    void rejectsAttachedSkuOnCreation() {
        GoodsSku stale = GoodsSku.unlimited("T", "S", "茶", 1200L).toBuilder().id(42L).spuId(8L).build();
        assertThrows(IllegalArgumentException.class, () -> GoodsSpu.listPackage("T", "G", "茶", 3L, stale));
    }

    @Test
    void rejectsDuplicateOrderLines() {
        assertThrows(IllegalArgumentException.class, () -> TradeOrder.place("T", "O", 3L, ImmutableList.of(line(), line())));
    }

    @Test
    void retainsPendingEventsAcrossTransitions() {
        TradeOrder paid = TradeOrder.place("T", "O", 3L, ImmutableList.of(line())).confirmPayment(2400, PAID);
        TradeOrder fulfilled = paid.fulfill();
        assertEquals(2, fulfilled.domainEvents().size());
        assertTrue(fulfilled.domainEvents().get(0) instanceof TradeOrderPaymentConfirmed);
        assertTrue(fulfilled.domainEvents().get(1) instanceof TradeOrderFulfilled);
        assertEquals(2, fulfilled.pullDomainEvents().size());
        assertTrue(fulfilled.pullDomainEvents().isEmpty());
    }

    private TradeOrder restore(TradeOrderItem item, long gross) {
        return TradeOrder.restore(1L, "T", "O", "GROUP_BUY", "VOUCHER", 3L, null,
                "AWAITING_PAYMENT", "PENDING", "NONE", null, null, gross, null, null,
                null, null, null, 0L, null, 0L, null, 0, ImmutableList.of(item));
    }

    @Test
    void rejectsCorruptRestoredOrders() {
        TradeOrderItem.TradeOrderItemBuilder row = TradeOrderItem.builder().id(7L).orderId(1L)
                .tenantId("T").lineNo(1).skuId(5L).unitPriceCent(1200L).quantity(2L);
        assertEquals(2400L, restore(row.build(), 2400L).getGrossAmountCent());
        assertThrows(IllegalArgumentException.class, () -> restore(row.build(), 1200L));
        assertThrows(IllegalArgumentException.class, () -> restore(row.orderId(9L).build(), 2400L));
        assertThrows(IllegalArgumentException.class, () -> restore(row.orderId(1L).tenantId("X").build(), 2400L));
    }

    private GoodsSpu restoreProduct(GoodsSku... skus) {
        return GoodsSpu.restore(1L, "T", "G", "茶", "PACKAGE", null, null, ImmutableList.of("3"),
                "APPROVED", null, 1, 1, 0L, null, 0L, null, 0, ImmutableList.copyOf(skus));
    }

    @Test
    void rejectsCorruptRestoredProducts() {
        GoodsSku row = GoodsSku.unlimited("T", "S", "茶", 1200L).toBuilder().id(2L).spuId(1L).build();
        assertEquals(1, restoreProduct(row).getSkus().size());
        assertThrows(IllegalArgumentException.class, () -> restoreProduct(row.toBuilder().tenantId("X").build()));
        assertThrows(IllegalArgumentException.class, () -> restoreProduct(row.toBuilder().spuId(7L).build()));
        assertThrows(IllegalArgumentException.class, () -> restoreProduct(row, row.toBuilder().id(8L).build()));
        assertThrows(IllegalArgumentException.class, this::restoreProduct);
    }

    @Test
    void removingSkuKeepsTheRemainingSpecificationsImmutable() {
        GoodsSku first = GoodsSku.unlimited("T", "S1", "茶", 1200L).toBuilder().id(2L).spuId(1L).build();
        GoodsSku second = first.toBuilder().id(3L).skuCode("S2").build();
        GoodsSpu original = restoreProduct(first, second);
        GoodsSpu reduced = original.removeSku("S1");
        assertEquals(2, original.getSkus().size());
        assertEquals("S2", reduced.getSkus().get(0).getSkuCode());
        assertThrows(UnsupportedOperationException.class, () -> reduced.getSkus().clear());
        assertThrows(IllegalArgumentException.class, () -> reduced.removeSku("S2"));
    }

    @Test
    void doesNotResurrectDrainedEvents() {
        TradeOrder paid = TradeOrder.place("T", "O", 3L, ImmutableList.of(line())).confirmPayment(2400, PAID);
        assertEquals(1, paid.pullDomainEvents().size());
        TradeOrder cancelled = paid.cancel();
        assertEquals(1, cancelled.pullDomainEvents().size());
        assertTrue(cancelled.cancel().pullDomainEvents().isEmpty());
    }
}
