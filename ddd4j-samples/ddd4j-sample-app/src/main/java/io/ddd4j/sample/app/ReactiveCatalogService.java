package io.ddd4j.sample.app;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.sample.client.command.ChangeTradeOrderCmd;
import io.ddd4j.sample.client.command.ConfirmTradePaymentCmd;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.client.command.SkuInput;
import io.ddd4j.sample.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.client.query.CatalogPageQuery;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.trade.event.TradeOrderPlaced;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.repository.ReactiveTradeSession;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.UnaryOperator;

/**
 * 响应式交易编排。校验、报价转明细、聚合状态机和提交后的领域事件与同步入口一致。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RequiredArgsConstructor
public final class ReactiveCatalogService {
    private final ReactiveTradeSession transactions;
    private final DomainEventPublisher publisher;
    private final Clock clock;

    private static <T> Mono<T> missing() {
        return Mono.error(NoSuchElementException::new);
    }

    /**
     * 同一连接写入商品与规格。
     *
     * @param command 本次请求的交易命令
     * @return 已保存的商品和规格
     */
    public Mono<GoodsSpu> create(CreateGoodsSpuCmd command) {
        return Mono.defer(() -> {
            GoodsSpu model = CatalogService.goodsFor(command);
            return transactions.execute(model.getTenantId(), (goods, orders) -> goods.save(model));
        });
    }

    /**
     * 按请求顺序持有报价共享锁并生成不可变的成交快照。
     *
     * @param command 本次请求的交易命令
     * @return 已提交的订单及成交明细
     */
    public Mono<TradeOrder> place(PlaceTradeOrderCmd command) {
        return Mono.defer(() -> {
            CatalogService.validateOrder(command);
            String tenant = command.getTenantId();
            Long shop = command.getShopId();
            return transactions.execute(tenant, (goods, orders) -> Flux.fromIterable(command.getItems()).index()
                            .concatMap(indexed -> {
                                TradeOrderItemCmd item = indexed.getT2();
                                return goods.findOffer(shop, item.getSkuCode()).switchIfEmpty(missing())
                                        .map(offer -> TradeOrderItem.fromOffer(tenant, Math.toIntExact(indexed.getT1() + 1),
                                                offer, item.getQuantity()));
                            }).collectList().flatMap(lines -> orders.save(TradeOrder.place(tenant, command.getOrderNo(), shop, lines))))
                    .doOnNext(placed -> publisher.publish(new TradeOrderPlaced(placed)));
        });
    }

    /**
     * 金额和支付幂等由同一订单聚合判断。
     *
     * @param command 本次请求的交易命令
     * @return 确认后的订单快照
     */
    public Mono<TradeOrder> confirmPayment(ConfirmTradePaymentCmd command) {
        return Mono.defer(() -> change(command.getTenantId(), command.getOrderNo(), CatalogService.payment(command, clock)))
                .map(TradeOrder::paymentSnapshot);
    }

    /**
     * 取消、履约复用同步入口的状态转换。
     *
     * @param command 本次请求的交易命令
     * @return 状态变更后的订单
     */
    public Mono<TradeOrder> change(ChangeTradeOrderCmd command) {
        return Mono.defer(() -> change(command.getTenantId(), command.getOrderNo(), CatalogService.transition(command)));
    }

    private Mono<TradeOrder> change(String tenant, String orderNo, UnaryOperator<TradeOrder> transition) {
        CatalogService.checkKey(tenant, orderNo);
        return transactions.execute(tenant, (goods, orders) -> orders.lockByOrderNo(orderNo)
                .switchIfEmpty(missing()).flatMap(previous -> {
                    TradeOrder changed = transition.apply(previous);
                    if (changed == previous) {
                        return Mono.just(new CatalogService.Changed(previous, ImmutableList.of()));
                    }
                    return orders.updateById(changed)
                            .map(saved -> new CatalogService.Changed(saved, changed.pullDomainEvents()));
                })).doOnNext(result -> result.getEvents().forEach(publisher::publish))
                .map(CatalogService.Changed::getOrder);
    }

    /**
     * 只允许查询当前租户的可见商品。
     *
     * @param tenant 当前交易的租户编号
     * @param code   租户内的业务编码
     * @return 包含可见规格的商品
     */
    public Mono<GoodsSpu> goods(String tenant, String code) {
        return Mono.defer(() -> {
            CatalogService.checkKey(tenant, code);
            return transactions.execute(tenant, (goods, orders) -> goods.findByCode(code)).switchIfEmpty(missing());
        });
    }

    /**
     * 读取已提交的订单和全部明细。
     *
     * @param tenant 当前交易的租户编号
     * @param number 租户内的订单编号
     * @return 包含成交明细的订单
     */
    public Mono<TradeOrder> order(String tenant, String number) {
        return Mono.defer(() -> {
            CatalogService.checkKey(tenant, number);
            return transactions.execute(tenant, (goods, orders) -> orders.findByOrderNo(number)).switchIfEmpty(missing());
        });
    }

    /**
     * 每次订阅在事务连接上锁定商品并串行完成父子表更新。
     *
     * @param tenant 商品所属租户
     * @param code   租户内的商品编码
     * @param change 基于已锁定的商品生成变更后聚合的领域操作
     */
    private Mono<GoodsSpu> modify(String tenant, String code, UnaryOperator<GoodsSpu> change) {
        return Mono.defer(() -> {
            CatalogService.checkKey(tenant, code);
            return transactions.execute(tenant, (goods, orders) -> goods.lockByCode(code)
                    .switchIfEmpty(missing()).map(change).flatMap(goods::replace));
        });
    }

    /**
     * 按租户内的业务编码改名。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param name   商品名称
     * @return 改名后的商品的异步结果
     */
    public Mono<GoodsSpu> rename(String tenant, String code, String name) {
        return modify(tenant, code, goods -> goods.rename(name));
    }

    /**
     * 调整可售状态。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param onSale 上架时为真，下架时为假
     * @return 切换销售状态后的商品的异步结果
     */
    public Mono<GoodsSpu> changeSale(String tenant, String code, boolean onSale) {
        return modify(tenant, code, goods -> goods.changeSale(onSale));
    }

    /**
     * 整批新增规格。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param skus   待新增的规格
     * @return 包含新增规格的商品的异步结果
     */
    public Mono<GoodsSpu> addSkus(String tenant, String code, List<SkuInput> skus) {
        return modify(tenant, code, goods -> goods.addSkus(CatalogService.newSkus(tenant, skus)));
    }

    /**
     * 整批调价，不修改已成交订单。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param prices 按规格编码给出的新售价，单位为分
     * @return 整批调整售价后的商品的异步结果
     */
    public Mono<GoodsSpu> changePrices(String tenant, String code, Map<String, Long> prices) {
        return modify(tenant, code, goods -> goods.changePrices(prices));
    }

    /**
     * 按规格编码移除子项。
     *
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @param skuCode 待移除的规格编码
     * @return 移除指定规格后的商品的异步结果
     */
    public Mono<GoodsSpu> removeSku(String tenant, String code, String skuCode) {
        return modify(tenant, code, goods -> goods.removeSku(skuCode));
    }

    /**
     * 逻辑删除父子行，取消时由事务适配器回滚。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @return 逻辑删除事务的完成信号
     */
    public Mono<Void> deleteGoods(String tenant, String code) {
        return Mono.defer(() -> {
            CatalogService.checkKey(tenant, code);
            return transactions.execute(tenant, (goods, orders) -> goods.lockByCode(code)
                    .switchIfEmpty(missing()).flatMap(goods::deleteGoods).thenReturn(Boolean.TRUE)).then();
        });
    }

    /**
     * 复用同步用例的条件，在当前订阅内分页。
     *
     * @param tenant 请求所属租户
     * @param input  筛选与分页条件
     * @return 带规格的商品分页结果的异步结果
     */
    public Mono<Page<GoodsSpu>> pageGoods(String tenant, CatalogPageQuery input) {
        return Mono.defer(() -> transactions.execute(tenant,
                (goods, orders) -> goods.page(CatalogService.goodsFilter(tenant, input))));
    }

    /**
     * 查询带明细的订单页。
     *
     * @param tenant 请求所属租户
     * @param input  筛选与分页条件
     * @return 带成交明细的订单分页结果的异步结果
     */
    public Mono<Page<TradeOrder>> pageOrders(String tenant, CatalogPageQuery input) {
        return Mono.defer(() -> transactions.execute(tenant,
                (goods, orders) -> orders.page(CatalogService.orderFilter(tenant, input))));
    }

    /**
     * 按受限的业务编码集合批量读取。
     *
     * @param tenant 请求所属租户
     * @param codes  批量查询的商品编码
     * @return 当前租户可见的商品列表的异步结果
     */
    public Mono<List<GoodsSpu>> batchGoods(String tenant, List<String> codes) {
        return Mono.defer(() -> transactions.execute(tenant, (goods, orders) ->
                goods.findList(CatalogService.batchFilter(tenant, codes)).collectList()));
    }
}
