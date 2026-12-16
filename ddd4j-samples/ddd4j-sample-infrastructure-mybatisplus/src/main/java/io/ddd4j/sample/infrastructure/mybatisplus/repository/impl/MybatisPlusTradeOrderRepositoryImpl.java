package io.ddd4j.sample.infrastructure.mybatisplus.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.model.TradeOrderItem;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import io.ddd4j.sample.infrastructure.CatalogRows;
import io.ddd4j.sample.infrastructure.CatalogWrites;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.TradeOrderItemPO;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.TradeOrderPO;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.TradeOrderItemMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.TradeOrderMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.repository.MybatisPlusTradeOrderRepository;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * MyBatis-Plus 持久化 TradeOrder。主表 CRUD 复用基础仓储，子项与主表共用当前事务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusTradeOrderRepositoryImpl
        extends BaseRepositoryImpl<TradeOrderMapper, TradeOrder, TradeOrderPO, TradeOrderQuery, Long>
        implements MybatisPlusTradeOrderRepository {
    /**
     * 当前 SqlSession 绑定的明细映射器，随主表仓储一起释放。
     */
    private final TradeOrderItemMapper details;
    /**
     * 当前交易的唯一租户，锁定查询始终绑定此值。
     */
    private final String tenant;

    /**
     * 裸会话的 Mapper 只能在本次事务内使用。
     *
     * @param mapper  主表 Mapper
     * @param details 与主表共享会话的明细 Mapper
     * @param tenant  当前交易的租户编号
     */
    public MybatisPlusTradeOrderRepositoryImpl(TradeOrderMapper mapper, TradeOrderItemMapper details, String tenant) {
        super(Scope.SCOPED);
        this.details = details;
        this.tenant = tenant;
        setBaseMapper(mapper);
    }

    @Override
    public TradeOrderPO toPersistenceObject(TradeOrder model) {
        TradeOrderPO row = new TradeOrderPO();
        row.copyFrom(model);
        row.setId(model.id());
        if (Objects.isNull(model.id())) {
            row.setCreatedBy(CatalogRows.operatorId());
        } else {
            row.setUpdatedBy(CatalogRows.operatorId());
        }
        return row;
    }

    @Override
    public TradeOrder toModel(TradeOrderPO row) {
        return convert(ImmutableList.of(row)).get(0);
    }

    @Override
    protected List<TradeOrder> convert(List<TradeOrderPO> rows) {
        if (rows.isEmpty()) {
            return ImmutableList.of();
        }
        List<Long> ids = rows.stream().map(TradeOrderPO::getId).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        Map<Long, List<TradeOrderItem>> children = details.children(ids).stream().collect(Collectors.groupingBy(
                TradeOrderItemPO::getOrderId, Collectors.mapping(TradeOrderItemPO::restore, Collectors.toList())));
        return rows.stream().map(row -> row.restore(children.getOrDefault(row.getId(), ImmutableList.of()))).collect(ImmutableList.toImmutableList());
    }

    @Override
    public TradeOrder save(TradeOrder model) {
        if (Objects.nonNull(model.id()) || !tenant.equals(model.getTenantId())) {
            throw new IllegalArgumentException("只允许在当前租户新增聚合");
        }
        TradeOrderPO parent = insertData(toPersistenceObject(model));
        for (TradeOrderItem item : model.getItems()) {
            TradeOrderItemPO row = new TradeOrderItemPO();
            row.copyFrom(item, parent.getId());
            row.setCreatedBy(CatalogRows.operatorId());
            details.insert(row);
        }
        return findById(parent.getId()).get();
    }

    @Override
    public TradeOrder findByOrderNo(String orderNo) {
        return findFirst(new TradeOrderQuery(tenant, orderNo)).get();
    }

    @Override
    public TradeOrder lockByOrderNo(String orderNo) {
        return toModel(Optional.ofNullable(getBaseMapper().lockByOrderNo(tenant, orderNo)).get());
    }

    /**
     * 锁定当前租户的订单并校验修改前的状态。首次支付同时写入请求摘要和确认审计，履约与取消保留首次凭据。
     *
     * @param order 经领域操作修改的持久化订单
     * @return 通过本次会话按主键重读的完整订单，包含原有成交明细
     * @throws TradeOrderStateConflict 修改前的快照与锁定结果不一致，或状态更新未命中订单
     */
    @Override
    public TradeOrder updateById(TradeOrder order) {
        TradeOrder current = lockByOrderNo(order.getOrderNo());
        order.requireCurrent(current);
        boolean firstPayment = Objects.nonNull(order.paymentKeyHash()) && Objects.isNull(current.paymentKeyHash());
        if (!tenant.equals(order.getTenantId())
                || getBaseMapper().updateTradeState(toPersistenceObject(order), firstPayment) != 1) {
            throw new TradeOrderStateConflict("订单已发生状态变化");
        }
        return findById(order.id()).get();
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
    public List<TradeOrder> saveBatch(Collection<TradeOrder> models) {
        return Objects.isNull(models) ? ImmutableList.of() : ImmutableList.copyOf(models).stream().map(this::save).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    @Override
    public int insertOrUpdateBatch(Collection<TradeOrder> models) {
        if (Objects.isNull(models) || models.isEmpty()) {
            return 0;
        }
        return (int) ImmutableList.copyOf(models).stream().map(this::insertOrUpdate).filter(Objects::nonNull).count();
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
