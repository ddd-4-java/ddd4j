package io.ddd4j.sample.infrastructure.panache.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogRows;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.panache.entity.TradeOrderEntity;
import io.ddd4j.sample.infrastructure.panache.entity.TradeOrderItemEntity;
import io.ddd4j.sample.infrastructure.panache.repository.PanacheTradeOrderRepository;

import javax.persistence.EntityManager;
import javax.persistence.LockModeType;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Panache 的 TradeOrder 聚合仓储。主表使用框架的租户绑定，子项在同一持久化上下文中写入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheTradeOrderRepositoryImpl
        extends BaseRepositoryImpl<TradeOrder, TradeOrderEntity, TradeOrderQuery, Long>
        implements PanacheTradeOrderRepository {

    private EntityManager manager() {
        return rows.getEntityManager();
    }

    @Override
    public TradeOrder toModel(TradeOrderEntity row) {
        return row.restore(row.getItems().stream().map(TradeOrderItemEntity::restore).collect(ImmutableList.toImmutableList()));
    }

    @Override
    public TradeOrderEntity toPersistenceObject(TradeOrder model) {
        TradeOrderEntity row = new TradeOrderEntity();
        row.copyFrom(model);
        row.setId(model.id());
        return row;
    }

    @Override
    public TradeOrder save(TradeOrder model) {
        if (Objects.nonNull(model.id()) || !tenant().equals(model.getTenantId())) {
            throw new IllegalArgumentException("只允许在当前租户新增聚合");
        }
        TradeOrderEntity parent = insertData(toPersistenceObject(model));
        for (TradeOrderItem item : model.getItems()) {
            TradeOrderItemEntity row = new TradeOrderItemEntity();
            row.copyFrom(item, parent.getId());
            manager().persist(row);
        }
        manager().flush();
        manager().detach(parent);
        return findById(parent.getId()).get();
    }

    @Override
    public TradeOrder findByOrderNo(String orderNo) {
        return findFirst(new TradeOrderQuery(tenant(), orderNo)).get();
    }

    private String tenant() {
        return tenantId;
    }

    @Override
    public TradeOrder lockByOrderNo(String orderNo) {
        TradeOrderEntity row = manager().createQuery("select o from TradeOrderEntity o\n" +
                        "where o.tenantId = :tenant and o.orderNo = :number and o.deleted = 0\n", TradeOrderEntity.class).setParameter("tenant", tenant()).setParameter("number", orderNo)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList().stream().findFirst().get();
        manager().refresh(row, LockModeType.PESSIMISTIC_WRITE);
        return toModel(row);
    }

    /**
     * 锁定当前租户的订单并校验修改前的状态。首次支付同时写入请求摘要和确认审计，履约与取消保留首次凭据。
     *
     * @param order 经领域操作修改的持久化订单
     * @return 刷新当前持久化上下文后重读的完整订单，包含原有成交明细
     * @throws TradeOrderStateConflict 修改前的快照与锁定结果不一致，或状态更新未命中订单
     */
    @Override
    public TradeOrder updateById(TradeOrder order) {
        TradeOrder current = lockByOrderNo(order.getOrderNo());
        order.requireCurrent(current);
        TradeOrderEntity row = findDataById(order.id()).filter(value -> value.getTenantId().equals(order.getTenantId()))
                .orElseThrow(() -> new TradeOrderStateConflict("订单已发生状态变化"));
        boolean firstPayment = Objects.nonNull(order.paymentKeyHash()) && Objects.isNull(current.paymentKeyHash());
        // 支付结果与首次更新的操作人、时间使用同一组参数。后续状态变更不触碰支付快照列。
        String sql = firstPayment ? "UPDATE trade_order SET order_state=:state, fulfillment_state=:fulfillment, refund_state=:refund,\n" +
                        "    paid_amount_cent=:amount, paid_time=:paid, updated_by=:operator, updated_time=:paid,\n" +
                        "    payment_key_hash=:paymentKey, payment_confirmed_by=:operator, payment_confirmed_time=:paid\n" +
                        "WHERE tenant_id=:tenant AND id=:id AND deleted=0 AND payment_key_hash IS NULL\n" : "UPDATE trade_order SET order_state=:state, fulfillment_state=:fulfillment, refund_state=:refund,\n" +
                        "    paid_amount_cent=:amount, paid_time=:paid, updated_by=:operator, updated_time=CURRENT_TIMESTAMP(3)\n" +
                        "WHERE tenant_id=:tenant AND id=:id AND deleted=0\n";
        javax.persistence.Query update = manager().createNativeQuery(sql)
                .setParameter("state", order.getOrderState()).setParameter("fulfillment", order.getFulfillmentState())
                .setParameter("refund", order.getRefundState()).setParameter("amount", order.getPaidAmountCent())
                .setParameter("paid", order.getPaidTime()).setParameter("operator", CatalogRows.operatorId())
                .setParameter("tenant", tenant()).setParameter("id", order.id());
        if (firstPayment) {
            update.setParameter("paymentKey", order.paymentKeyHash());
        }
        if (update.executeUpdate() != 1) {
            throw new TradeOrderStateConflict("订单已发生状态变化");
        }
        manager().refresh(row);
        return toModel(row);
    }

    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<TradeOrder> query) {
        return CatalogWrites.update(this, (TradeOrder) aggregate, query);
    }

    @Override
    public int updateBatchById(Collection<TradeOrder> models) {
        if (Objects.isNull(models) || models.isEmpty()) {
            return 0;
        }
        return (int) ImmutableList.copyOf(models).stream().map(this::updateById).filter(Objects::nonNull).count();
    }

    @Override
    public void deleteById(Long id) {
        removeById(id);
    }

    @Override
    public boolean removeById(Long id) {
        throw new UnsupportedOperationException("订单须通过取消业务操作保留成交记录");
    }

    @Override
    public int deleteByIds(Collection<Long> ids) {
        throw new UnsupportedOperationException("订单须通过取消业务操作保留成交记录");
    }

    @Override
    public boolean deleteByQuery(Query<TradeOrder> query) {
        throw new UnsupportedOperationException("订单须通过取消业务操作保留成交记录");
    }
}
