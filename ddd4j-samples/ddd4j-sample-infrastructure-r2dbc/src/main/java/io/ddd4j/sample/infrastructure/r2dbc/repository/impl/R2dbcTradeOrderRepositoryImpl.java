package io.ddd4j.sample.infrastructure.r2dbc.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.data.r2dbc.repository.R2dbcStatements;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogRows;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.r2dbc.entity.TradeOrderItemPO;
import io.ddd4j.sample.infrastructure.r2dbc.entity.TradeOrderPO;
import io.ddd4j.sample.infrastructure.r2dbc.repository.R2dbcTradeOrderRepository;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.Statement;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 通过当前事务连接读写 TradeOrder，按一批父键加载明细，查询与分页复用基础仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class R2dbcTradeOrderRepositoryImpl
        extends BaseRepositoryImpl<TradeOrder, TradeOrderPO, TradeOrderQuery, Long>
        implements R2dbcTradeOrderRepository {

    /**
     * 事务工厂创建后绑定当前连接，避免在全局注册表保存连接。
     */
    public R2dbcTradeOrderRepositoryImpl() {
        super(Scope.SCOPED);
    }

    @Override
    public TradeOrderPO toPersistenceObject(TradeOrder model) {
        TradeOrderPO row = new TradeOrderPO();
        row.copyFrom(model);
        row.setId(model.id());
        return row;
    }

    @Override
    public TradeOrder toModel(TradeOrderPO row) {
        return row.restoreHeader();
    }

    @Override
    public Mono<TradeOrder> save(TradeOrder model) {
        if (Objects.nonNull(model.id()) || !tenantId.equals(model.getTenantId())) {
            return Mono.error(new IllegalArgumentException("只允许在当前租户新增聚合"));
        }
        return Mono.deferContextual(context -> {
            long operator = context.getOrDefault(CatalogRows.OPERATOR_ID, 0L);
            TradeOrderPO row = toPersistenceObject(model);
            row.setCreatedBy(operator);
            return insertData(row).flatMap(parent -> Flux.fromIterable(model.getItems())
                    .concatMap(item -> insertDetail(parent.getId(), item, operator))
                    .then(Mono.defer(() -> findById(parent.getId()))));
        });
    }

    /**
     * 在当前连接上写入一条成交明细，沿用主行写入时的操作人。
     *
     * @param id       订单主键
     * @param item     待新增的成交明细
     * @param operator 当前操作人编号
     * @return 插入行数
     */
    private Mono<Long> insertDetail(Long id, TradeOrderItem item, long operator) {
        TradeOrderItemPO row = new TradeOrderItemPO();
        row.copyFrom(item, id);
        return R2dbcStatements.execute(connection, "INSERT INTO trade_order_item (tenant_id, order_id, line_no, sku_id, product_name_snapshot, sku_name_snapshot, quantity, unit_price_cent, created_by)\n" +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)\n", statement -> {
            R2dbcStatements.bindNullable(statement, 0, row.getTenantId(), String.class);
            R2dbcStatements.bindNullable(statement, 1, row.getOrderId(), Long.class);
            R2dbcStatements.bindNullable(statement, 2, row.getLineNo(), Integer.class);
            R2dbcStatements.bindNullable(statement, 3, row.getSkuId(), Long.class);
            R2dbcStatements.bindNullable(statement, 4, row.getProductNameSnapshot(), String.class);
            R2dbcStatements.bindNullable(statement, 5, row.getSkuNameSnapshot(), String.class);
            R2dbcStatements.bindNullable(statement, 6, row.getQuantity(), Long.class);
            R2dbcStatements.bindNullable(statement, 7, row.getUnitPriceCent(), Long.class);
            return statement.bind(8, operator);
        });
    }

    @Override
    public Mono<TradeOrder> findById(Long id) {
        return withDetails(super.findById(id).flux()).singleOrEmpty();
    }

    @Override
    public Flux<TradeOrder> findByIds(Collection<Long> ids) {
        return withDetails(super.findByIds(ids));
    }

    @Override
    public Flux<TradeOrder> list() {
        return withDetails(super.list());
    }

    @Override
    public Mono<TradeOrder> findFirst(Query<TradeOrder> query) {
        return withDetails(super.findFirst(query).flux()).singleOrEmpty();
    }

    @Override
    public Flux<TradeOrder> findList(Query<TradeOrder> query) {
        return withDetails(super.findList(query));
    }

    /**
     * 先分页查询订单主行，再按本页主键批量读取成交明细。
     *
     * @param query 当前租户内的筛选、排序和分页条件
     * @return 包含完整订单聚合与主行总数的分页结果
     */
    @Override
    public Mono<Page<TradeOrder>> page(Query<TradeOrder> query) {
        return super.page(query).flatMap(page -> withDetails(Flux.fromIterable(page.getRecords())).collectList()
                .map(records -> Page.succeed(records, page.getTotal(), page.getCurrent(), page.getSize())));
    }

    private Flux<TradeOrder> withDetails(Flux<TradeOrder> masters) {
        // 必须先消费完主结果集，再复用同一连接读子表。
        return masters.collectList().flatMapMany(rows -> Flux.fromIterable(rows).buffer(256).concatMap(batch -> {
            String markers = String.join(",", Collections.nCopies(batch.size(), "?"));
            Statement query = connection.createStatement("SELECT * FROM trade_order_item WHERE tenant_id=? AND deleted=0"
                    + " AND order_id IN (" + markers + ") ORDER BY order_id, line_no").bind(0, tenantId);
            for (int i = 0; i < batch.size(); i++) {
                query.bind(i + 1, batch.get(i).id());
            }
            return Flux.from(query.execute()).concatMap(result -> result.map((row, metadata) -> readDetail(row)))
                    .collectMultimap(TradeOrderItem::getOrderId)
                    .flatMapMany(details -> Flux.fromIterable(batch).map(parent -> {
                        TradeOrderPO row = toPersistenceObject(parent);
                        row.setCreatedBy(parent.getCreatedBy());
                        row.setCreatedTime(parent.getCreatedTime());
                        row.setUpdatedBy(parent.getUpdatedBy());
                        row.setUpdatedTime(parent.getUpdatedTime());
                        row.setDeleted(parent.getDeleted().byteValue());
                        return row.restore(ImmutableList.copyOf(details.getOrDefault(parent.id(), ImmutableList.of())));
                    }));
        }));
    }

    private TradeOrderItem readDetail(Row row) {
        TradeOrderItemPO item = new TradeOrderItemPO();
        item.setId(row.get("id", Long.class));
        item.setTenantId(row.get("tenant_id", String.class));
        item.setOrderId(row.get("order_id", Long.class));
        item.setLineNo(row.get("line_no", Integer.class));
        item.setSkuId(row.get("sku_id", Long.class));
        item.setProductNameSnapshot(row.get("product_name_snapshot", String.class));
        item.setSkuNameSnapshot(row.get("sku_name_snapshot", String.class));
        item.setQuantity(row.get("quantity", Long.class));
        item.setUnitPriceCent(row.get("unit_price_cent", Long.class));
        item.setCreatedBy(row.get("created_by", Long.class));
        item.setCreatedTime(row.get("created_time", LocalDateTime.class));
        item.setUpdatedBy(row.get("updated_by", Long.class));
        item.setUpdatedTime(row.get("updated_time", LocalDateTime.class));
        item.setDeleted(row.get("deleted", Byte.class));
        return item.restore();
    }

    @Override
    public Mono<TradeOrder> findByOrderNo(String orderNo) {
        return findFirst(new TradeOrderQuery(tenantId, orderNo));
    }

    @Override
    public Mono<TradeOrder> lockByOrderNo(String orderNo) {
        return Mono.defer(() -> {
            requireTransaction();
            Statement lock = connection.createStatement(
                            "SELECT * FROM trade_order WHERE tenant_id=? AND order_no=? AND deleted=0 FOR UPDATE")
                    .bind(0, tenantId).bind(1, orderNo);
            Flux<TradeOrder> locked = Flux.from(lock.execute())
                    .concatMap(result -> result.map((row, metadata) -> readLockedHeader(row)));
            return withDetails(locked).singleOrEmpty();
        });
    }

    /**
     * 使用加锁查询本次返回的主行，不能通过普通读重新取得事务开始时的历史状态。
     *
     * @param row 加锁查询返回的订单主行，包含当前交易状态和支付凭据
     */
    private TradeOrder readLockedHeader(Row row) {
        TradeOrderPO parent = new TradeOrderPO();
        parent.setId(row.get("id", Long.class));
        parent.setOrderNo(row.get("order_no", String.class));
        parent.setOrderKind(row.get("order_kind", String.class));
        parent.setFulfillmentMode(row.get("fulfillment_mode", String.class));
        parent.setShopId(row.get("shop_id", Long.class));
        parent.setBuyerId(row.get("buyer_id", Long.class));
        parent.setOrderState(row.get("order_state", String.class));
        parent.setFulfillmentState(row.get("fulfillment_state", String.class));
        parent.setRefundState(row.get("refund_state", String.class));
        parent.setPlacedTime(row.get("placed_time", LocalDateTime.class));
        parent.setPaidTime(row.get("paid_time", LocalDateTime.class));
        parent.setGrossAmountCent(row.get("gross_amount_cent", Long.class));
        parent.setMerchantDiscountCent(row.get("merchant_discount_cent", Long.class));
        parent.setPaidAmountCent(row.get("paid_amount_cent", Long.class));
        parent.setPaymentKeyHash(row.get("payment_key_hash", String.class));
        parent.setPaymentConfirmedBy(row.get("payment_confirmed_by", Long.class));
        parent.setPaymentConfirmedTime(row.get("payment_confirmed_time", LocalDateTime.class));
        parent.setTenantId(row.get("tenant_id", String.class));
        parent.setCreatedBy(row.get("created_by", Long.class));
        parent.setCreatedTime(row.get("created_time", LocalDateTime.class));
        parent.setUpdatedBy(row.get("updated_by", Long.class));
        parent.setUpdatedTime(row.get("updated_time", LocalDateTime.class));
        parent.setDeleted(row.get("deleted", Byte.class));
        return parent.restoreHeader();
    }

    /**
     * 订阅时在本次连接内锁单并校验编辑前快照。首次支付记录当前订阅的操作人，后续履约和取消保留支付凭据。
     *
     * @param order 经领域操作修改的持久化订单
     * @return 状态更新后重新读取的完整订单，快照已过期或未命中时发出状态冲突信号
     */
    @Override
    public Mono<TradeOrder> updateById(TradeOrder order) {
        return lockByOrderNo(order.getOrderNo())
                .switchIfEmpty(Mono.error(new TradeOrderStateConflict("订单已发生状态变化")))
                .flatMap(current -> {
                    order.requireCurrent(current);
                    boolean firstPayment = Objects.nonNull(order.paymentKeyHash()) && Objects.isNull(current.paymentKeyHash());
                    return writeState(order, firstPayment);
                });
    }

    private Mono<TradeOrder> writeState(TradeOrder order, boolean firstPayment) {
        String sql = firstPayment ? "UPDATE trade_order SET order_state=?, fulfillment_state=?, refund_state=?,\n" +
                        "    paid_amount_cent=?, paid_time=?, updated_by=?, updated_time=?,\n" +
                        "    payment_key_hash=?, payment_confirmed_by=?, payment_confirmed_time=?\n" +
                        "WHERE tenant_id=? AND id=? AND deleted=0 AND payment_key_hash IS NULL\n" : "UPDATE trade_order SET order_state=?, fulfillment_state=?, refund_state=?,\n" +
                        "    paid_amount_cent=?, paid_time=?, updated_by=?, updated_time=CURRENT_TIMESTAMP(3)\n" +
                        "WHERE tenant_id=? AND id=? AND deleted=0\n";
        return Mono.deferContextual(context -> R2dbcStatements.execute(connection, sql, statement -> {
            long operator = context.getOrDefault(CatalogRows.OPERATOR_ID, 0L);
            statement.bind(0, order.getOrderState()).bind(1, order.getFulfillmentState()).bind(2, order.getRefundState());
            R2dbcStatements.bindNullable(statement, 3, order.getPaidAmountCent(), Long.class);
            R2dbcStatements.bindNullable(statement, 4, order.getPaidTime(), LocalDateTime.class);
            statement.bind(5, operator);
            if (firstPayment) {
                statement.bind(6, order.getPaidTime()).bind(7, order.paymentKeyHash())
                        .bind(8, operator).bind(9, order.getPaidTime());
            }
            int tenantIndex = firstPayment ? 10 : 6;
            return statement.bind(tenantIndex, tenantId).bind(tenantIndex + 1, order.id());
        })).flatMap(count -> count == 1 ? findById(order.id()) : Mono.error(new TradeOrderStateConflict("订单已发生状态变化")));
    }

    @Override
    public Mono<Boolean> update(TradeOrder model, Query<TradeOrder> query) {
        return Mono.defer(() -> {
            requireTransaction();
            CatalogWrites.requireFilter(query);
            return findList(query).any(row -> row.id().equals(model.id()))
                    .flatMap(matches -> matches ? updateById(model).hasElement() : Mono.just(false));
        });
    }

    @Override
    public Mono<Integer> updateBatchById(Collection<TradeOrder> models) {
        return Flux.defer(() -> Flux.fromIterable(ImmutableList.copyOf(models)).concatMap(this::updateById))
                .count().map(Math::toIntExact);
    }

    @Override
    public Mono<Boolean> removeById(Long id) {
        return deleteById(id).map(affected -> affected > 0);
    }

    @Override
    public Mono<Integer> deleteById(Long id) {
        return Mono.error(new UnsupportedOperationException("订单须通过取消业务操作保留成交记录"));
    }
}
