package io.ddd4j.sample.order.app;

import java.util.NoSuchElementException;
import io.ddd4j.sample.order.domain.gateway.TradeOrderRepository;
import java.util.Collections;
import io.ddd4j.sample.order.client.command.ConfirmTradePaymentCmd;
import io.ddd4j.sample.order.client.command.CreateGoodsSpuCmd;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.ddd4j.mq.integration.ReliableEventWriter;
import java.time.Instant;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import io.ddd4j.sample.order.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.order.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.order.client.query.GoodsSpuQuery;
import io.ddd4j.sample.order.client.query.TradeOrderQuery;
import io.ddd4j.sample.order.domain.gateway.TradeSession;
import io.ddd4j.sample.order.domain.event.TradeOrderPlaced;
import io.ddd4j.sample.order.domain.model.GoodsSpu;
import io.ddd4j.sample.order.domain.model.GoodsSkuOffer;
import io.ddd4j.sample.order.domain.model.TradeOrderItem;
import io.ddd4j.sample.order.domain.model.GoodsSku;
import io.ddd4j.sample.order.domain.model.TradeOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;
import io.ddd4j.sample.order.client.command.ChangeTradeOrderCmd;
import lombok.RequiredArgsConstructor;
import io.ddd4j.kit.lang.StrKit;

/**
 * 编排商品目录和交易用例，使用租户事务和领域事件完成状态变更。
 */
public class CatalogService {
    /**
     * 按租户执行商品交易操作的事务入口。
     */
    private final TradeSession.Transactions transactions;
    /**
     * 在状态提交后发布商品交易事件的端口。
     */
    private final DomainEventPublisher publisher;
    /**
     * 为订单状态变更提供时间的时钟。
     */
    private final Clock clock;
    /**
     * 可选的可靠集成事件写入端口，空值表示保留原有简单 CQRS 行为。
     */
    private final ReliableEventWriter eventWriter;
    /**
     * 将下单领域事件映射为稳定集成协议的应用层映射器。
     */
    private final IntegrationEventMapper<TradeOrderPlaced> integrationEventMapper;
    /**
     * 集成事件的 Broker 目的地。
     */
    private final String integrationDestination;

    /**
     * 创建仅使用本地领域事件的商品交易应用服务。
     *
     * @param transactions 事务入口
     * @param publisher    本地领域事件发布器
     * @param clock        业务时钟
     */
    public CatalogService(TradeSession.Transactions transactions, DomainEventPublisher publisher, Clock clock) {
        this(transactions, publisher, clock, null, null, null);
    }

    /**
     * 创建支持可靠集成事件写入的商品交易应用服务。
     *
     * @param transactions            事务入口
     * @param publisher               本地领域事件发布器
     * @param clock                   业务时钟
     * @param eventWriter             同事务 Outbox 写入端口
     * @param integrationEventMapper  下单事件映射器
     * @param integrationDestination  集成事件目的地
     */
    public CatalogService(TradeSession.Transactions transactions, DomainEventPublisher publisher, Clock clock,
                          ReliableEventWriter eventWriter,
                          IntegrationEventMapper<TradeOrderPlaced> integrationEventMapper,
                          String integrationDestination) {
        this.transactions = Objects.requireNonNull(transactions, "transactions must not be null");
        this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (Objects.nonNull(eventWriter) != Objects.nonNull(integrationEventMapper)) {
            throw new IllegalArgumentException("eventWriter and integrationEventMapper must be configured together");
        }
        if (Objects.nonNull(eventWriter) && StrKit.isBlank(integrationDestination)) {
            throw new IllegalArgumentException("integrationDestination must not be blank when reliable delivery is enabled");
        }
        this.eventWriter = eventWriter;
        this.integrationEventMapper = integrationEventMapper;
        this.integrationDestination = integrationDestination;
    }

    /**
     * 创建商品及其初始规格。
     *
     * @param command 请求执行的业务命令
     * @return 已持久化的商品
     */
    public GoodsSpu create(CreateGoodsSpuCmd command) {
        String tenant = command.getTenantId();
        Long shopId = command.getShopId();
        if (Objects.isNull(shopId)) {
            throw new IllegalArgumentException("必须指定门店");
        }
        GoodsSku sku = GoodsSku.unlimited(tenant, command.getSkuCode(), command.getSkuName(), command.getSalePriceCent());
        GoodsSpu goods = GoodsSpu.listPackage(tenant, command.getSpuCode(), command.getSpuName(), shopId, sku);
        return transactions.execute(tenant, session -> session.goods().save(goods));
    }

    /**
     * 按门店可售规格创建交易订单。
     *
     * @param command 请求执行的业务命令
     * @return 已持久化的订单
     */
    public TradeOrder place(PlaceTradeOrderCmd command) {
        String tenant = command.getTenantId();
        Long shopId = command.getShopId();
        checkKey(tenant, command.getOrderNo());
        if (Objects.isNull(shopId) || shopId <= 0 || Objects.isNull(command.getItems()) || command.getItems().isEmpty()) {
            throw new IllegalArgumentException("订单必须指定有效门店并包含商品");
        }
        TradeOrder committed = transactions.execute(tenant, session -> {
            List<TradeOrderItem> lines = new ArrayList<>();
            for (TradeOrderItemCmd item : command.getItems()) {
                if (Objects.isNull(item)) {
                    throw new IllegalArgumentException("购买明细不能为空");
                }
                text(item.getSkuCode(), 64);
                GoodsSkuOffer offer = session.goods().findOffer(shopId, item.getSkuCode());
                lines.add(TradeOrderItem.fromOffer(tenant, lines.size() + 1, offer, item.getQuantity()));
            }
            TradeOrder placed = session.orders().save(TradeOrder.place(tenant, command.getOrderNo(), shopId, lines));
            if (Objects.nonNull(eventWriter)) {
                // 与订单写入同一事务；writer 只持久化 Outbox，不在这里调用 Broker。
                IntegrationEventEnvelope integrationEvent = integrationEventMapper.map(new TradeOrderPlaced(placed));
                eventWriter.append(integrationEvent, integrationDestination, Instant.now(clock));
            }
            return placed;
        });
        publisher.publish(new TradeOrderPlaced(committed));
        return committed;
    }

    /**
     * 记录订单支付结果并发布领域事件。
     *
     * @param command 请求执行的业务命令
     * @return 更新后的订单
     */
    public TradeOrder confirmPayment(ConfirmTradePaymentCmd command) {
        String tenant = command.getTenantId();
        String orderNo = command.getOrderNo();
        checkKey(tenant, orderNo);
        Long amount = command.getPaidAmountCent();
        if (Objects.isNull(amount) || amount < 0) {
            throw new IllegalArgumentException("支付金额必须为非负分值");
        }
        return change(tenant, orderNo, order -> order.confirmPayment(amount,
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS)));
    }

    /**
     * 按指令取消订单或完成履约。
     *
     * @param command 请求执行的业务命令
     * @return 更新后的订单
     */
    public TradeOrder change(ChangeTradeOrderCmd command) {
        switch (command.getAction()) {
            case CANCEL:
                return change(command.getTenantId(), command.getOrderNo(), TradeOrder::cancel);
            case FULFILL:
                return change(command.getTenantId(), command.getOrderNo(), TradeOrder::fulfill);
            default:
                throw new IllegalArgumentException("不支持的订单状态变更");
        }
    }

    /**
     * 按指令取消订单或完成履约。
     *
     * @param tenant 租户编号
     * @param orderNo 租户内订单编号
     * @param transition 要执行的领域状态变更
     * @return 更新后的订单
     */
    private TradeOrder change(String tenant, String orderNo, UnaryOperator<TradeOrder> transition) {
        checkKey(tenant, orderNo);
        Changed result = transactions.execute(tenant, session -> {
            TradeOrderRepository orders = session.orders();
            TradeOrder previous = orders.lockByOrderNo(orderNo);
            TradeOrder changed = transition.apply(previous);
            if (changed == previous) {
                return new Changed(previous, Collections.emptyList());
            }
            return new Changed(orders.updateById(changed), changed.pullDomainEvents());
        });
        result.getEvents().forEach(event -> publisher.publish(event));
        return result.getOrder();
    }

    /**
     * 保存状态变更后的订单和待发布事件，供事务成功后返回和发布。
     */
    @lombok.Value
    private static class Changed {
        /**
         * 成功持久化后返回的订单聚合。
         */
        TradeOrder order;
        /**
         * 事务提交后应发布的领域事件。
         */
        List<io.ddd4j.core.ddd.event.DomainEvent<?>> events;
    }

    /**
     * 按业务编号读取租户商品。
     *
     * @param query 包含租户和业务编号的查询条件
     * @return 查询到的商品
     */
    public GoodsSpu goods(GoodsSpuQuery query) {
        checkKey(query.getTenantId(), query.getSpuCode());
        if (query.hasConditions() || query.hasOrderBy()) {
            return listGoods(query).stream().findFirst().orElseThrow(NoSuchElementException::new);
        }
        return transactions.execute(query.getTenantId(), session -> session.goods().findByCode(query.getSpuCode()));
    }

    /**
     * 在请求租户内执行筛选和排序，提供编号时同时限定该编号。
     * @param query 商品交易查询条件
     * @return 有序的匹配聚合
     */
    public List<GoodsSpu> listGoods(GoodsSpuQuery query) {
        text(query.getTenantId(), 32);
        if (Objects.nonNull(query.getSpuCode())) {
            text(query.getSpuCode(), 64);
        }
        return transactions.execute(query.getTenantId(), session ->
                session.goods().findMatching(query.getSpuCode(), query));
    }

    /**
     * 按业务编号读取租户订单。
     *
     * @param query 包含租户和业务编号的查询条件
     * @return 查询到的订单
     */
    public TradeOrder order(TradeOrderQuery query) {
        checkKey(query.getTenantId(), query.getOrderNo());
        if (query.hasConditions() || query.hasOrderBy()) {
            return listOrders(query).stream().findFirst().orElseThrow(NoSuchElementException::new);
        }
        return transactions.execute(query.getTenantId(), session -> session.orders().findByOrderNo(query.getOrderNo()));
    }

    /**
     * 在请求租户内执行筛选和排序，提供编号时同时限定该编号。
     * @param query 商品交易查询条件
     * @return 有序的匹配聚合
     */
    public List<TradeOrder> listOrders(TradeOrderQuery query) {
        text(query.getTenantId(), 32);
        if (Objects.nonNull(query.getOrderNo())) {
            text(query.getOrderNo(), 64);
        }
        return transactions.execute(query.getTenantId(), session ->
                session.orders().findMatching(query.getOrderNo(), query));
    }

    /**
     * 校验租户标识和业务编号的长度及首尾空白。
     *
     * @param tenant 请求所属租户标识
     * @param code   租户内的商品编码或订单号
     * @throws IllegalArgumentException 标识为空白、过长或含首尾空白
     */
    private static void checkKey(String tenant, String code) {
        text(tenant, 32);
        text(code, 64);
    }

    /**
     * 要求文本非空白、长度不超过限制且无首尾空白。
     *
     * @param value 待校验文本
     * @param max   字符串长度上限
     * @throws IllegalArgumentException 文本为空白、过长或含首尾空白
     */
    private static void text(String value, int max) {
        if (StrKit.isBlank(value) || value.length() > max || !value.equals(StrKit.trimWhitespace(value))) {
            throw new IllegalArgumentException("名称或编码为空、超长或含首尾空白");
        }
    }
}
