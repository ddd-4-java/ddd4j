package io.ddd4j.sample.app;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.IntegrationEventMapper;
import io.ddd4j.mq.integration.ReliableEventWriter;
import io.ddd4j.sample.client.command.*;
import io.ddd4j.sample.client.query.CatalogPageQuery;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.domain.trade.event.TradeOrderPlaced;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.domain.trade.repository.TradeOrderRepository;
import io.ddd4j.sample.domain.trade.repository.TradeSession;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * 编排商品目录和交易用例，使用租户事务和领域事件完成状态变更。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class CatalogService implements AutoCloseable {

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
     * @param transactions           事务入口
     * @param publisher              本地领域事件发布器
     * @param clock                  业务时钟
     * @param eventWriter            同事务 Outbox 写入端口
     * @param integrationEventMapper 下单事件映射器
     * @param integrationDestination 集成事件目的地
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
     * 校验租户标识和业务编号的长度及首尾空白。
     *
     * @param tenant 请求所属租户标识
     * @param code   租户内的商品编码或订单号
     * @throws IllegalArgumentException 标识为空白、过长或含首尾空白
     */
    static void checkKey(String tenant, String code) {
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

    /**
     * 由同一组规则构造待入库的商品聚合。
     *
     * @param command 指定租户、门店和初始规格的商品创建命令
     */
    static GoodsSpu goodsFor(CreateGoodsSpuCmd command) {
        String tenant = command.getTenantId();
        Long shopId = command.getShopId();
        if (Objects.isNull(shopId)) {
            throw new IllegalArgumentException("必须指定门店");
        }
        if (Objects.nonNull(command.getSkus())) {
            if (Objects.nonNull(command.getSkuCode()) || Objects.nonNull(command.getSkuName())
                    || Objects.nonNull(command.getSalePriceCent())) {
                throw new IllegalArgumentException("单规格字段与规格列表不能混用");
            }
            List<GoodsSku> skus = newSkus(tenant, command.getSkus());
            GoodsSpu goods = GoodsSpu.listPackage(tenant, command.getSpuCode(), command.getSpuName(), shopId, skus.get(0));
            return skus.size() == 1 ? goods : goods.addSkus(skus.subList(1, skus.size()));
        }
        GoodsSku sku = GoodsSku.unlimited(tenant, command.getSkuCode(), command.getSkuName(), command.getSalePriceCent());
        return GoodsSpu.listPackage(tenant, command.getSpuCode(), command.getSpuName(), shopId, sku);
    }

    /**
     * 在读取报价前验证租户、门店和购买明细。
     *
     * @param command 包含租户、订单号、门店和购买明细的下单命令
     */
    static void validateOrder(PlaceTradeOrderCmd command) {
        String tenant = command.getTenantId();
        Long shopId = command.getShopId();
        checkKey(tenant, command.getOrderNo());
        if (Objects.isNull(shopId) || shopId <= 0 || Objects.isNull(command.getItems()) || command.getItems().isEmpty()) {
            throw new IllegalArgumentException("订单必须指定有效门店并包含商品");
        }
        command.getItems().forEach(CatalogService::validateItem);
    }

    private static void validateItem(TradeOrderItemCmd item) {
        if (Objects.isNull(item)) {
            throw new IllegalArgumentException("购买明细不能为空");
        }
        text(item.getSkuCode(), 64);
    }

    /**
     * 支付时间在持锁状态下取得，重试和状态冲突由聚合判定。
     *
     * @param command 包含订单标识、实付金额和幂等键的支付确认命令
     * @param clock   锁定订单后用于取得支付时间的时钟
     */
    static UnaryOperator<TradeOrder> payment(ConfirmTradePaymentCmd command, Clock clock) {
        checkKey(command.getTenantId(), command.getOrderNo());
        Long amount = command.getPaidAmountCent();
        if (Objects.isNull(amount) || amount < 0) {
            throw new IllegalArgumentException("支付金额必须为非负分值");
        }
        return order -> order.confirmPayment(amount,
                LocalDateTime.now(clock).truncatedTo(ChronoUnit.MILLIS), command.getIdempotencyKey());
    }

    static UnaryOperator<TradeOrder> transition(ChangeTradeOrderCmd command) {
        switch (command.getAction()) {
            case CANCEL:
                return TradeOrder::cancel;
            case FULFILL:
                return TradeOrder::fulfill;
            default:
                throw new IllegalArgumentException("不支持的订单状态变更");
        }
    }

    /**
     * 规格不接受外部提供的租户、父键和审计值。
     *
     * @param tenant 新规格所属商品的租户标识
     * @param skus   待创建的规格列表，须包含 1 至 100 项
     */
    static List<GoodsSku> newSkus(String tenant, List<SkuInput> skus) {
        if (Objects.isNull(skus) || skus.isEmpty() || skus.size() > 100 || skus.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("请提供 1 至 100 个有效规格");
        }
        return skus.stream().map(sku -> GoodsSku.unlimited(tenant, sku.getSkuCode(), sku.getSkuName(),
                sku.getSalePriceCent())).collect(ImmutableList.toImmutableList());
    }

    /**
     * 统一构造商品分页条件，只允许客户端筛选业务字段。
     *
     * @param tenant 限定商品可见范围的租户标识
     * @param input  商品名称筛选条件、页码和每页条数
     */
    static GoodsSpuQuery goodsFilter(String tenant, CatalogPageQuery input) {
        text(tenant, 32);
        input.validate();
        GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
        if (!StrKit.isBlank(input.getName())) {
            query.like(GoodsSpu::getSpuName, input.getName());
        }
        query.orderByDesc(GoodsSpu::getId).current(input.getPage()).size(input.getSize());
        return query;
    }

    /**
     * 按订单状态查询，以主键保证分页顺序稳定。
     *
     * @param tenant 限定订单可见范围的租户标识
     * @param input  订单状态筛选条件、页码和每页条数
     */
    static TradeOrderQuery orderFilter(String tenant, CatalogPageQuery input) {
        text(tenant, 32);
        input.validate();
        TradeOrderQuery query = new TradeOrderQuery(tenant, null);
        if (!StrKit.isBlank(input.getState())) {
            query.eq(TradeOrder::getOrderState, input.getState());
        }
        query.orderByDesc(TradeOrder::getId).current(input.getPage()).size(input.getSize());
        return query;
    }

    /**
     * 构造受限的批量业务键查询。
     *
     * @param tenant 限定商品可见范围的租户标识
     * @param codes  本次查询的商品编码列表，须包含 1 至 100 项
     */
    static GoodsSpuQuery batchFilter(String tenant, List<String> codes) {
        text(tenant, 32);
        if (Objects.isNull(codes) || codes.isEmpty() || codes.size() > 100) {
            throw new IllegalArgumentException("商品编码数量须为 1 至 100");
        }
        codes.forEach(code -> text(code, 64));
        GoodsSpuQuery query = new GoodsSpuQuery(tenant, null);
        query.in(GoodsSpu::getSpuCode, codes).orderByAsc(GoodsSpu::getSpuCode);
        return query;
    }

    @Override
    public void close() {
        transactions.close();
    }

    /**
     * 创建商品及其初始规格。
     *
     * @param command 请求执行的业务命令
     * @return 已持久化的商品
     */
    public GoodsSpu create(CreateGoodsSpuCmd command) {
        GoodsSpu goods = goodsFor(command);
        String tenant = command.getTenantId();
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
        validateOrder(command);
        Changed committed = transactions.execute(tenant, session -> {
            List<TradeOrderItem> lines = new ArrayList<>();
            for (TradeOrderItemCmd item : command.getItems()) {
                GoodsSkuOffer offer = session.goods().findOffer(shopId, item.getSkuCode());
                lines.add(TradeOrderItem.fromOffer(tenant, lines.size() + 1, offer, item.getQuantity()));
            }
            TradeOrder placed = session.orders().save(TradeOrder.place(tenant, command.getOrderNo(), shopId, lines));
            TradeOrderPlaced event = new TradeOrderPlaced(placed);
            if (Objects.nonNull(eventWriter)) {
                // Outbox 与提交后通知共享同一事件标识。
                IntegrationEventEnvelope integrationEvent = integrationEventMapper.map(event);
                eventWriter.append(integrationEvent, integrationDestination, Instant.now(clock));
            }
            return new Changed(placed, ImmutableList.of(event));
        });
        committed.getEvents().forEach(publisher::publish);
        return committed.getOrder();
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
        return change(tenant, orderNo, payment(command, clock)).paymentSnapshot();
    }

    /**
     * 按指令取消订单或完成履约。
     *
     * @param command 请求执行的业务命令
     * @return 更新后的订单
     */
    public TradeOrder change(ChangeTradeOrderCmd command) {
        return change(command.getTenantId(), command.getOrderNo(), transition(command));
    }

    /**
     * 按指令取消订单或完成履约。
     *
     * @param tenant     租户编号
     * @param orderNo    租户内订单编号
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
                return new Changed(previous, ImmutableList.of());
            }
            return new Changed(orders.updateById(changed), changed.pullDomainEvents());
        });
        result.getEvents().forEach(event -> publisher.publish(event));
        return result.getOrder();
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
     *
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
     *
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
     * 同一事务内锁定商品、执行业务行为并写入规格差异。
     *
     * @param tenant 商品所属租户
     * @param code   租户内的商品编码
     * @param change 基于已锁定的商品生成变更后聚合的领域操作
     */
    private GoodsSpu modify(String tenant, String code, UnaryOperator<GoodsSpu> change) {
        checkKey(tenant, code);
        return transactions.execute(tenant, session -> {
            GoodsSpuRepository repository = session.goods();
            return change.apply(repository.lockByCode(code)).update();
        });
    }

    /**
     * 按租户内的业务编码改名。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param name   商品名称
     * @return 改名后的商品
     */
    public GoodsSpu rename(String tenant, String code, String name) {
        return modify(tenant, code, goods -> goods.rename(name));
    }

    /**
     * 调整可售状态。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param onSale 上架时为真，下架时为假
     * @return 切换销售状态后的商品
     */
    public GoodsSpu changeSale(String tenant, String code, boolean onSale) {
        return modify(tenant, code, goods -> goods.changeSale(onSale));
    }

    /**
     * 整批新增规格。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param skus   待新增的规格
     * @return 包含新增规格的商品
     */
    public GoodsSpu addSkus(String tenant, String code, List<SkuInput> skus) {
        return modify(tenant, code, goods -> goods.addSkus(newSkus(tenant, skus)));
    }

    /**
     * 整批调价，不修改已成交订单。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param prices 按规格编码给出的新售价，单位为分
     * @return 整批调整售价后的商品
     */
    public GoodsSpu changePrices(String tenant, String code, Map<String, Long> prices) {
        return modify(tenant, code, goods -> goods.changePrices(prices));
    }

    /**
     * 按规格编码移除子项。
     *
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @param skuCode 待移除的规格编码
     * @return 移除指定规格后的商品
     */
    public GoodsSpu removeSku(String tenant, String code, String skuCode) {
        return modify(tenant, code, goods -> goods.removeSku(skuCode));
    }

    /**
     * 同一事务逻辑删除商品及规格。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     */
    public void deleteGoods(String tenant, String code) {
        checkKey(tenant, code);
        transactions.execute(tenant, session -> {
            GoodsSpuRepository goods = session.goods();
            goods.lockByCode(code).delete();
            return null;
        });
    }

    /**
     * 绑定当前事务仓储后，查询对象可直接完成分页。
     *
     * @param tenant 请求所属租户
     * @param input  筛选与分页条件
     * @return 带规格的商品分页结果
     */
    public Page<GoodsSpu> pageGoods(String tenant, CatalogPageQuery input) {
        GoodsSpuQuery query = goodsFilter(tenant, input);
        return transactions.execute(tenant, session -> query.page());
    }

    /**
     * 订单明细由仓储批量恢复。
     *
     * @param tenant 请求所属租户
     * @param input  筛选与分页条件
     * @return 带成交明细的订单分页结果
     */
    public Page<TradeOrder> pageOrders(String tenant, CatalogPageQuery input) {
        TradeOrderQuery query = orderFilter(tenant, input);
        return transactions.execute(tenant, session -> query.page());
    }

    /**
     * 单次条件查询返回本租户可见商品，空集合不能退化为全表查询。
     *
     * @param tenant 请求所属租户
     * @param codes  批量查询的商品编码
     * @return 当前租户可见的商品列表
     */
    public List<GoodsSpu> batchGoods(String tenant, List<String> codes) {
        GoodsSpuQuery query = batchFilter(tenant, codes);
        return transactions.execute(tenant, session -> query.list());
    }

    /**
     * 保存状态变更后的订单和待发布事件，供事务成功后返回和发布。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @lombok.Value
    static class Changed {
        /**
         * 成功持久化后返回的订单聚合。
         */
        TradeOrder order;
        /**
         * 事务提交后应发布的领域事件。
         */
        List<io.ddd4j.core.ddd.event.DomainEvent<?>> events;
    }
}
