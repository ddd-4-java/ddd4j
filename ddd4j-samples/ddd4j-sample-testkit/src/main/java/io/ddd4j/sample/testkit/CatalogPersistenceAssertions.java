package io.ddd4j.sample.testkit;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.trade.exception.DuplicateTradeKey;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.domain.trade.repository.TradeSession;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 同步仓储的共同验收条件，宿主提供自己真实装配的交易入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogPersistenceAssertions {
    private CatalogPersistenceAssertions() {
    }

    /**
     * 校验组合条件、批量关联读取、租户隔离和子项冲突后的整笔回滚。
     *
     * @param transactions 被验收的宿主事务实现
     */
    public static void verify(TradeSession.Transactions transactions) {
        String tenant = UUID.randomUUID().toString().substring(0, 16);
        transactions.execute(tenant, session -> {
            session.goods().save(goods(tenant, "A", "S1"));
            session.goods().save(goods(tenant, "B", "S2"));
            return null;
        });
        try {
            transactions.execute(tenant, session -> session.goods().save(goods(tenant, "C", "S1")));
            throw new AssertionError("重复 SKU 必须拒绝");
        } catch (DuplicateTradeKey expected) {
            // 下一笔事务必须只能看到 A、B 两条完整记录。
        }
        transactions.execute(tenant, session -> {
            GoodsSpuQuery unmatched = new GoodsSpuQuery(tenant, null);
            unmatched.ors("spuCode", "C", "spuName", "Dinner");
            if (!session.goods().findList(unmatched).isEmpty()) {
                throw new AssertionError("条件分组失效或主行未回滚");
            }
            GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
            query.ors("spuCode", "A", "spuName", "Lunch");
            query.orderByDesc(GoodsSpu::getSpuCode);
            List<GoodsSpu> rows = session.goods().findList(query);
            if (!ImmutableList.of("B", "A").equals(rows.stream().map(GoodsSpu::getSpuCode).collect(ImmutableList.toImmutableList()))
                    || !ImmutableList.of("S2", "S1").equals(rows.stream().map(row -> row.getSkus().get(0).getSkuCode()).collect(ImmutableList.toImmutableList()))
                    || rows.stream().anyMatch(row -> Objects.isNull(row.id()) || Objects.isNull(row.getCreatedTime())
                    || !row.id().equals(row.getSkus().get(0).getSpuId()))) {
                throw new AssertionError("聚合顺序、主键、审计或子项关联不一致");
            }
            return null;
        });
        verifyConcurrentPayment(transactions, tenant);
        verifyMaintenance(transactions, tenant);
        verifyRichWrites(transactions, tenant);
        verifyBatchAndConditions(transactions, tenant);
        verifyPaymentSnapshot(transactions, tenant);
        transactions.execute(tenant + "-other", session -> {
            GoodsSpuQuery query = new GoodsSpuQuery(tenant + "-other", null);
            query.ignoreTenantId();
            query.orderByDesc(GoodsSpu::getId).current(1).size(10);
            if (!session.goods().findList(query).isEmpty() || query.page().getTotal() != 0) {
                throw new AssertionError("查询标志不能绕过事务租户");
            }
            return null;
        });
    }

    /**
     * 两笔独立事务同时确认同一订单，只有一次状态转换能产生事件。
     *
     * @param transactions 当前宿主提供的真实事务边界
     * @param tenant       本次契约验收使用的隔离租户
     */
    private static void verifyConcurrentPayment(TradeSession.Transactions transactions, String tenant) {
        TradeOrder placed = transactions.execute(tenant, session -> {
            TradeOrderItem item = TradeOrderItem.fromOffer(tenant, 1, session.goods().findOffer(7L, "S1"), 2L);
            return session.orders().save(TradeOrder.place(tenant, "PAY", 7L, ImmutableList.of(item)));
        });
        CyclicBarrier ready = new CyclicBarrier(2);
        Callable<Integer> payment = () -> {
            ready.await(10, TimeUnit.SECONDS);
            return transactions.execute(tenant, session -> {
                TradeOrder locked = session.orders().lockByOrderNo("PAY");
                TradeOrder changed = locked.confirmPayment(1000L, LocalDateTime.now(ZoneOffset.UTC));
                if (changed != locked) {
                    session.orders().updateById(changed);
                }
                return changed.pullDomainEvents().size();
            });
        };
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = workers.submit(payment);
            Future<Integer> second = workers.submit(payment);
            if (first.get(20, TimeUnit.SECONDS) + second.get(20, TimeUnit.SECONDS) != 1) {
                throw new AssertionError("并发支付必须只发生一次状态变更");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException error) {
            throw new AssertionError("持锁支付未完成", error);
        } finally {
            workers.shutdownNow();
        }
        TradeOrder saved = transactions.execute(tenant, session -> session.orders().findByOrderNo("PAY"));
        if (!"CONFIRMED".equals(saved.getOrderState()) || !Long.valueOf(1000).equals(saved.getPaidAmountCent())
                || !placed.getCreatedTime().equals(saved.getCreatedTime())
                || !placed.getItems().get(0).getId().equals(saved.getItems().get(0).getId())) {
            throw new AssertionError("支付必须保留原订单的创建时间和成交明细");
        }
    }

    /**
     * 构造一个包含不限库存规格的商品。
     *
     * @param tenant 本次契约验收使用的隔离租户
     * @param code   商品编码
     * @param sku    初始规格编码
     * @return 待写入的商品聚合
     */
    private static GoodsSpu goods(String tenant, String code, String sku) {
        return GoodsSpu.listPackage(tenant, code, "Lunch", 7L, GoodsSku.unlimited(tenant, sku, "Pack", 500L));
    }

    /**
     * 同一套聚合操作必须保留成交快照、分页边界和已有规格的身份。
     *
     * @param transactions 当前宿主提供的真实事务边界
     * @param tenant       本次契约验收使用的隔离租户
     */
    private static void verifyMaintenance(TradeSession.Transactions transactions, String tenant) {
        try (ThreadContext.Scope scope = ThreadContext.open()) {
            ThreadContext.set("sample.operatorId", 42L);
            GoodsSpu original = transactions.execute(tenant, rows -> rows.goods().findByCode("A"));
            GoodsSpu saved = transactions.execute(tenant, rows -> {
                GoodsSpu locked = rows.goods().lockByCode("A");
                return rows.goods().replace(locked.rename("New Lunch").changeSale(false)
                        .changePrices(ImmutableMap.of("S1", 650L))
                        .addSkus(ImmutableList.of(GoodsSku.unlimited(tenant, "S3", "Family", 900L))));
            });
            if (!original.id().equals(saved.id()) || !original.getCreatedBy().equals(saved.getCreatedBy())
                    || !Long.valueOf(42).equals(saved.getUpdatedBy()) || saved.getIsOnSale() != 0
                    || !original.getSkus().get(0).id().equals(saved.getSkus().get(0).id())
                    || saved.getSkus().get(0).getSalePriceCent() != 650L
                    || !Long.valueOf(42).equals(saved.getSkus().get(0).getUpdatedBy())
                    || !Long.valueOf(42).equals(saved.getSkus().get(1).getCreatedBy())) {
                throw new AssertionError("商品维护必须保留主键并按操作人更新规格和审计字段");
            }
            Page<GoodsSpu> page = transactions.execute(tenant, rows -> {
                GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
                query.like(GoodsSpu::getSpuName, "unc");
                query.orderByDesc(GoodsSpu::getSpuCode);
                query.current(2).size(1);
                return query.page();
            });
            if (page.getTotal() != 2 || page.getRecords().size() != 1
                    || !"New Lunch".equals(page.getRecords().get(0).getSpuName())
                    || page.getRecords().get(0).getSkus().size() != 2) {
                throw new AssertionError("分页应按商品计数并一次加载本页所有规格");
            }
            GoodsSpu retained = transactions.execute(tenant, rows -> rows.goods().replace(
                    rows.goods().lockByCode("A").removeSku("S1").changeSale(true)));
            if (retained.getIsOnSale() != 1 || retained.getSkus().size() != 1
                    || !"S3".equals(retained.getSkus().get(0).getSkuCode())) {
                throw new AssertionError("移除规格后应重新加载仍有效的规格");
            }
            transactions.execute(tenant, rows -> {
                rows.goods().deleteGoods(rows.goods().lockByCode("A"));
                return null;
            });
            try {
                transactions.execute(tenant, rows -> rows.goods().findByCode("A"));
                throw new AssertionError("逻辑删除后不应再读到商品");
            } catch (NoSuchElementException expected) {
                // 后续读取历史订单仍须完整。
            }
            Page<TradeOrder> history = transactions.execute(tenant, rows -> {
                GoodsSpuQuery remaining = new GoodsSpuQuery(tenant, null);
                remaining.orderByDesc(GoodsSpu::getId).current(1).size(10);
                Page<GoodsSpu> visible = remaining.page();
                if (visible.getTotal() != 1 || !"B".equals(visible.getRecords().get(0).getSpuCode())) {
                    throw new AssertionError("分页总数和记录都应排除已删除商品");
                }
                TradeOrderQuery orders = new TradeOrderQuery(tenant, null);
                orders.eq(TradeOrder::getOrderState, "CONFIRMED");
                orders.orderByDesc(TradeOrder::getId).current(1).size(10);
                return orders.page();
            });
            if (history.getTotal() != 1 || history.getRecords().size() != 1) {
                throw new AssertionError("已支付订单分页必须保留已删除商品的历史订单");
            }
            TradeOrder order = history.getRecords().get(0);
            if (order.getItems().size() != 1 || order.getGrossAmountCent() != 1000L) {
                throw new AssertionError("商品维护不得影响已成交订单");
            }
        }
    }

    /**
     * 直接调用聚合根方法，并在后续事务重读，防止仅验证专用的替换和删除入口。
     *
     * @param transactions 被验收的宿主事务实现
     * @param tenant       当前验收的独立租户
     */
    private static void verifyRichWrites(TradeSession.Transactions transactions, String tenant) {
        GoodsSpu original = transactions.execute(tenant, session -> goods(tenant, "RICH", "W1").save());
        transactions.execute(tenant, session -> original.changePrices(ImmutableMap.of("W1", 780L))
                .addSkus(ImmutableList.of(GoodsSku.unlimited(tenant, "W2", "Large", 1100L))).update());
        GoodsSpu modified = transactions.execute(tenant, session -> session.goods().findByCode("RICH"));
        if (modified.getSkus().size() != 2 || modified.getSkus().get(0).getSalePriceCent() != 780L) {
            throw new AssertionError("充血更新必须提交所有规格的差异");
        }
        try {
            transactions.execute(tenant, session -> session.goods().replace(original.rename("Stale")));
            throw new AssertionError("旧快照不应删除后来新增的规格");
        } catch (GoodsStateConflict expected) {
            // 下一次成功写入使用新快照，新增规格必须保留。
        }
        transactions.execute(tenant, session -> modified.changePrices(ImmutableMap.of("W2", 1200L)).saveOrUpdate());
        GoodsSpu saved = transactions.execute(tenant, session -> session.goods().findByCode("RICH"));
        if (saved.getSkus().size() != 2 || saved.getSkus().get(1).getSalePriceCent() != 1200L) {
            throw new AssertionError("保存或更新必须复用完整聚合写入");
        }
        transactions.execute(tenant, session -> {
            GoodsSpuQuery mismatch = new GoodsSpuQuery(tenant, null);
            mismatch.eq(GoodsSpu::getSpuCode, "UNKNOWN");
            if (saved.rename("Ignored").update(mismatch) || GoodsSpu.delete(mismatch)) {
                throw new AssertionError("条件不匹配时不允许修改任何记录");
            }
            return null;
        });
        try {
            transactions.execute(tenant, session -> GoodsSpu.delete(new GoodsSpuQuery(tenant, null)));
            throw new AssertionError("仅有租户范围不能作为商品删除条件");
        } catch (IllegalArgumentException expected) {
            // 防止无业务条件的删除扩大到整个租户。
        }
        transactions.execute(tenant, session -> {
            saved.delete();
            return null;
        });
        transactions.execute(tenant, session -> {
            if (session.goods().findById(saved.id()).isPresent()
                    || !"B".equals(session.goods().findByCode("B").getSpuCode())) {
                throw new AssertionError("充血删除只能移除目标商品");
            }
            return null;
        });
    }

    /**
     * 批量和条件操作使用真实聚合，跨事务核对规格与未命中商品。
     *
     * @param transactions 被测持久化实现提供的交易事务入口
     * @param tenant       批量写入与条件更新使用的测试租户
     */
    private static void verifyBatchAndConditions(TradeSession.Transactions transactions, String tenant) {
        List<GoodsSpu> saved = transactions.execute(tenant, session -> session.goods().saveBatch(ImmutableList.of(
                goods(tenant, "BATCH1", "BS1"), goods(tenant, "BATCH2", "BS2"))));
        transactions.execute(tenant, session -> {
            if (!GoodsSpu.update(ImmutableList.of(saved.get(0).changePrices(ImmutableMap.of("BS1", 520L)),
                    saved.get(1).changePrices(ImmutableMap.of("BS2", 530L))))) {
                throw new AssertionError("批量更新未命中");
            }
            return null;
        });
        transactions.execute(tenant, session -> {
            GoodsSpu first = session.goods().findByCode("BATCH1");
            GoodsSpu second = session.goods().findByCode("BATCH2");
            if (first.getSkus().get(0).getSalePriceCent() != 520L
                    || second.getSkus().get(0).getSalePriceCent() != 530L) {
                throw new AssertionError("批量更新遗漏规格");
            }
            GoodsSpuQuery condition = new GoodsSpuQuery(tenant, null);
            condition.eq(GoodsSpu::getSpuCode, "BATCH1");
            if (second.rename("Ignored").update(condition)
                    || !first.changePrices(ImmutableMap.of("BS1", 550L)).update(condition)) {
                throw new AssertionError("条件更新必须同时命中业务条件和聚合主键");
            }
            return null;
        });
        transactions.execute(tenant, session -> {
            GoodsSpu updated = session.goods().findByCode("BATCH1");
            GoodsSpuQuery condition = new GoodsSpuQuery(tenant, null);
            condition.eq(GoodsSpu::getSpuCode, "BATCH1");
            if (updated.getSkus().get(0).getSalePriceCent() != 550L || !GoodsSpu.delete(condition)) {
                throw new AssertionError("Lambda 条件更新和删除应仅命中指定商品");
            }
            return null;
        });
        transactions.execute(tenant, session -> {
            if (session.goods().findById(saved.get(0).id()).isPresent()
                    || !session.goods().findById(saved.get(1).id()).isPresent()) {
                throw new AssertionError("删除条件不能扩大到未匹配的商品");
            }
            return null;
        });
    }

    /**
     * 首次支付与履约分属两个操作人，重放必须保留支付时刻和当时的审计信息。
     *
     * @param transactions 被测持久化实现提供的交易事务入口
     * @param tenant       下单、支付、履约和重放共用的测试租户
     */
    private static void verifyPaymentSnapshot(TradeSession.Transactions transactions, String tenant) {
        try (ThreadContext.Scope scope = ThreadContext.open()) {
            TradeOrder placed = transactions.execute(tenant, session -> {
                TradeOrderItem line = TradeOrderItem.fromOffer(tenant, 1, session.goods().findOffer(7L, "S2"), 1L);
                return session.orders().save(TradeOrder.place(tenant, "SNAPSHOT", 7L, ImmutableList.of(line)));
            });
            LocalDateTime paidAt = LocalDateTime.of(2026, 12, 15, 10, 15, 20, 123000000);
            ThreadContext.set("sample.operatorId", 72L);
            TradeOrder confirmed = transactions.execute(tenant, session ->
                    placed.confirmPayment(500L, paidAt, "pay-key").update());
            if (!Long.valueOf(72).equals(confirmed.paymentConfirmedBy())
                    || !paidAt.equals(confirmed.paymentConfirmedTime()) || !paidAt.equals(confirmed.getUpdatedTime())) {
                throw new AssertionError("首次支付未同事务写入本次操作人和确认时间");
            }
            ThreadContext.set("sample.operatorId", 83L);
            transactions.execute(tenant, session -> confirmed.fulfill().saveOrUpdate());
            TradeOrder current = transactions.execute(tenant, session -> session.orders().findByOrderNo("SNAPSHOT"));
            if (!"FULFILLED".equals(current.getFulfillmentState()) || !Long.valueOf(83).equals(current.getUpdatedBy())
                    || !confirmed.equals(current.paymentSnapshot()) || !confirmed.getItems().equals(current.getItems())) {
                throw new AssertionError("后续履约不能覆盖支付审计信息或成交明细");
            }
            try {
                transactions.execute(tenant, session -> confirmed.cancel().update());
                throw new AssertionError("旧订单快照不能取消已履约订单");
            } catch (TradeOrderStateConflict expected) {
                // 事务回滚后不得改变履约事实。
            }
            TradeOrder reloaded = transactions.execute(tenant, session -> session.orders().findByOrderNo("SNAPSHOT"));
            if (!current.equals(reloaded)) {
                throw new AssertionError("过期订单更新影响了已提交的状态");
            }
        }
    }
}
