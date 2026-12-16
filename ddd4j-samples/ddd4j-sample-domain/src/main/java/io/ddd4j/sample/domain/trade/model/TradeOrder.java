package io.ddd4j.sample.domain.trade.model;

import com.google.common.collect.ImmutableList;
import com.google.common.io.BaseEncoding;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.trade.event.TradeOrderCancelled;
import io.ddd4j.sample.domain.trade.event.TradeOrderFulfilled;
import io.ddd4j.sample.domain.trade.event.TradeOrderPaymentConfirmed;
import io.ddd4j.sample.domain.trade.exception.TradeOrderStateConflict;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 订单聚合，保留成交时的金额和明细。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
@EqualsAndHashCode(callSuper = false)
@Builder(access = AccessLevel.PRIVATE, toBuilder = true)
public class TradeOrder extends AggregateRoot<Long> {
    /**
     * 同一次编辑只保留最初加载的快照，不序列化、不参与值比较。
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    transient TradeOrder original;
    /**
     * 交易订单主键。
     */
    Long id;
    /**
     * 租户标识。
     */
    String tenantId;
    /**
     * 租户内稳定业务订单号，推送及补查共用。
     */
    String orderNo;
    /**
     * 业务交易形态，如团购 GROUP_BUY 或预付 PREPAY；未确认时为空。
     */
    String orderKind;
    /**
     * 约定履约方式，如凭券使用 VOUCHER、到店自提 PICKUP 或预约 RESERVATION；未确认时为空。
     */
    String fulfillmentMode;
    /**
     * 已确认的本地下单门店ID。
     */
    Long shopId;
    /**
     * 已确认的本地买家ID。
     */
    Long buyerId;
    /**
     * 交易生命周期：CREATED 已创建，AWAITING_PAYMENT 待支付，CONFIRMED 已成立，CANCELLED 已取消，CLOSED 已关闭；未知为空。
     */
    String orderState;
    /**
     * 履约结果：PENDING 待履约，PARTIAL 部分完成，FULFILLED 全部完成，EXPIRED 已过期；未知为空。
     */
    String fulfillmentState;
    /**
     * 最近已确认的退款处理状态：NONE 无退款，PROCESSING 处理中，SUCCEEDED 成功，FAILED 失败；未知为空。
     */
    String refundState;
    /**
     * 业务下单时间，UTC；未知为空。
     */
    LocalDateTime placedTime;
    /**
     * 支付成功时间，UTC；未知为空。
     */
    LocalDateTime paidTime;
    /**
     * 整单优惠前金额，人民币分；未知为空。
     */
    Long grossAmountCent;
    /**
     * 商家承担的优惠金额，人民币分；未知为空。
     */
    Long merchantDiscountCent;
    /**
     * 买家实际支付金额，人民币分；未知为空，不扣减后续退款。
     */
    Long paidAmountCent;
    /**
     * 首次确认请求的 SHA-256 摘要，仅供持久化和支付回放。
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    String paymentKeyHash;
    /**
     * 首次确认操作人，仅供持久化和支付回放。
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    Long paymentConfirmedBy;
    /**
     * 首次确认时的更新审计时间，仅供持久化和支付回放。
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    LocalDateTime paymentConfirmedTime;
    /**
     * 创建人ID，0表示系统。
     */
    Long createdBy;
    /**
     * 订单记录首次写入时间。
     */
    LocalDateTime createdTime;
    /**
     * 最近更新人ID，0表示系统。
     */
    Long updatedBy;
    /**
     * 最近更新时间。
     */
    LocalDateTime updatedTime;
    /**
     * 逻辑删除：0 正常，1 已删除。
     */
    Integer deleted;
    /**
     * 订单持有的明细快照。
     */
    List<TradeOrderItem> items;

    /**
     * 下单金额由成交明细计算，状态由交易聚合初始化。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @param shopId  门店主键
     * @param items   订单明细快照
     * @return 新建的待支付订单
     */
    public static TradeOrder place(String tenant, String orderNo, long shopId, List<TradeOrderItem> items) {
        GoodsSpu.requireText(tenant, 32);
        GoodsSpu.requireText(orderNo, 64);
        if (shopId <= 0 || Objects.isNull(items) || items.isEmpty()) {
            throw new IllegalArgumentException("订单须指定有效门店并包含明细");
        }
        Long total = validateItems(tenant, null, items);
        return builder().tenantId(tenant).orderNo(orderNo).shopId(shopId)
                .orderKind("GROUP_BUY").fulfillmentMode("VOUCHER").orderState("AWAITING_PAYMENT")
                .fulfillmentState("PENDING").refundState("NONE").grossAmountCent(total)
                .items(ImmutableList.copyOf(items)).build();
    }

    static Long validateItems(String tenant, Long orderId, List<TradeOrderItem> items) {
        if (Objects.isNull(items) || items.isEmpty()) {
            throw new IllegalArgumentException("订单必须包含成交明细");
        }
        Set<Integer> lines = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        boolean complete = true;
        long total = 0;
        for (TradeOrderItem item : items) {
            if (Objects.isNull(item) || !Objects.equals(tenant, item.getTenantId())) {
                throw new IllegalArgumentException("订单明细必须与订单属于同一租户");
            }
            item.validateFor(orderId);
            if (!lines.add(item.getLineNo()) || (Objects.nonNull(orderId) && !ids.add(item.id()))) {
                throw new IllegalArgumentException("订单明细主键或行号重复");
            }
            if (Objects.isNull(item.getUnitPriceCent()) || Objects.isNull(item.getQuantity())) {
                complete = false;
            } else {
                total = Math.addExact(total, item.subtotalCent());
            }
        }
        return complete ? total : null;
    }

    /**
     * 从已持久化数据恢复聚合，保留表结构允许的历史空值。
     *
     * @param id                   数据库主键
     * @param tenantId             租户编号
     * @param orderNo              租户内订单编号
     * @param orderKind            订单类型
     * @param fulfillmentMode      履约方式
     * @param shopId               门店主键
     * @param buyerId              买家编号
     * @param orderState           订单状态
     * @param fulfillmentState     履约状态
     * @param refundState          退款状态
     * @param placedTime           下单时间
     * @param paidTime             支付时间
     * @param grossAmountCent      订单总额，单位为分
     * @param merchantDiscountCent 商家优惠，单位为分
     * @param paidAmountCent       实付金额，单位为分
     * @param paymentKeyHash       首次确认请求的 SHA-256 摘要
     * @param paymentConfirmedBy   首次确认操作人
     * @param paymentConfirmedTime 首次确认时的更新审计时间
     * @param createdBy            创建者编号
     * @param createdTime          创建时间
     * @param updatedBy            最近更新者编号
     * @param updatedTime          最近更新时间
     * @param deleted              逻辑删除标记
     * @param items                订单明细快照
     * @return 恢复的订单聚合
     */
    public static TradeOrder restore(
            Long id, String tenantId, String orderNo,
            String orderKind, String fulfillmentMode, Long shopId,
            Long buyerId, String orderState, String fulfillmentState,
            String refundState, LocalDateTime placedTime, LocalDateTime paidTime,
            Long grossAmountCent, Long merchantDiscountCent, Long paidAmountCent,
            String paymentKeyHash, Long paymentConfirmedBy, LocalDateTime paymentConfirmedTime,
            Long createdBy, LocalDateTime createdTime, Long updatedBy,
            LocalDateTime updatedTime, Integer deleted, List<TradeOrderItem> items) {
        Long total = validateItems(tenantId, id, items);
        if (Objects.nonNull(grossAmountCent) && Objects.nonNull(total) && !grossAmountCent.equals(total)) {
            throw new IllegalArgumentException("订单总额与成交明细不一致");
        }
        return restoreHeader(
            id, tenantId, orderNo,
            orderKind, fulfillmentMode, shopId,
            buyerId, orderState, fulfillmentState,
            refundState, placedTime, paidTime,
            grossAmountCent, merchantDiscountCent, paidAmountCent,
            paymentKeyHash, paymentConfirmedBy, paymentConfirmedTime,
            createdBy, createdTime, updatedBy,
            updatedTime, deleted)
                .toBuilder().items(ImmutableList.copyOf(items)).build();
    }

    /**
     * 仅供响应式仓储在批量读取子行前映射父行。调用方须用完整子行重新恢复聚合。
     *
     * @param id                   数据库主键
     * @param tenantId             租户编号
     * @param orderNo              租户内订单编号
     * @param orderKind            订单类型
     * @param fulfillmentMode      履约方式
     * @param shopId               门店主键
     * @param buyerId              买家编号
     * @param orderState           订单状态
     * @param fulfillmentState     履约状态
     * @param refundState          退款状态
     * @param placedTime           下单时间
     * @param paidTime             支付时间
     * @param grossAmountCent      订单总额，单位为分
     * @param merchantDiscountCent 商家优惠，单位为分
     * @param paidAmountCent       实付金额，单位为分
     * @param paymentKeyHash       首次确认请求的 SHA-256 摘要
     * @param paymentConfirmedBy   首次确认操作人
     * @param paymentConfirmedTime 首次确认时的更新审计时间
     * @param createdBy            创建者编号
     * @param createdTime          创建时间
     * @param updatedBy            最近更新者编号
     * @param updatedTime          最近更新时间
     * @param deleted              逻辑删除标记
     * @return 未装配子项的只读父行
     */
    public static TradeOrder restoreHeader(
            Long id, String tenantId, String orderNo,
            String orderKind, String fulfillmentMode, Long shopId,
            Long buyerId, String orderState, String fulfillmentState,
            String refundState, LocalDateTime placedTime, LocalDateTime paidTime,
            Long grossAmountCent, Long merchantDiscountCent, Long paidAmountCent,
            String paymentKeyHash, Long paymentConfirmedBy, LocalDateTime paymentConfirmedTime,
            Long createdBy, LocalDateTime createdTime, Long updatedBy,
            LocalDateTime updatedTime, Integer deleted) {
        if (Objects.isNull(id) || id <= 0) {
            throw new IllegalArgumentException("恢复聚合必须提供已持久化的主键");
        }
        boolean receipt = Objects.nonNull(paymentKeyHash);
        if (receipt != Objects.nonNull(paymentConfirmedBy) || receipt != Objects.nonNull(paymentConfirmedTime)
                || (receipt && (Objects.isNull(paidAmountCent) || Objects.isNull(paidTime)
                || paymentKeyHash.length() != 64))) {
            throw new TradeOrderStateConflict("订单的首次支付凭据不完整");
        }
        GoodsSpu.requireText(tenantId, 32);
        GoodsSpu.requireText(orderNo, 64);
        return builder()
                .id(id).tenantId(tenantId).orderNo(orderNo)
                .orderKind(orderKind).fulfillmentMode(fulfillmentMode).shopId(shopId)
                .buyerId(buyerId).orderState(orderState).fulfillmentState(fulfillmentState)
                .refundState(refundState).placedTime(placedTime).paidTime(paidTime)
                .grossAmountCent(grossAmountCent).merchantDiscountCent(merchantDiscountCent).paidAmountCent(paidAmountCent)
                .paymentKeyHash(paymentKeyHash).paymentConfirmedBy(paymentConfirmedBy)
                .paymentConfirmedTime(paymentConfirmedTime)
                .createdBy(createdBy).createdTime(createdTime).updatedBy(updatedBy)
                .updatedTime(updatedTime).deleted(deleted).items(ImmutableList.of())
                .build();
    }

    static String paymentDigest(String key) {
        if (StrKit.isBlank(key)) {
            throw new IllegalArgumentException("Idempotency-Key 不能为空");
        }
        try {
            return BaseEncoding.base16().lowerCase().encode(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("当前环境不支持 SHA-256", failure);
        }
    }

    TradeOrder originalSnapshot() {
        if (items.isEmpty()) {
            throw new IllegalStateException("缺少完整的聚合明细");
        }
        return Objects.isNull(original) ? this : original;
    }

    /**
     * 在同一事务锁定后校验原始快照，避免旧对象覆盖已提交的父行或子项。
     *
     * @param current 当前锁定的完整聚合
     * @throws TradeOrderStateConflict 读取后聚合已经变更
     */
    public void requireCurrent(TradeOrder current) {
        TradeOrder expected = Objects.isNull(original) ? this : original;
        if (items.isEmpty() || !expected.equals(current)) {
            throw new TradeOrderStateConflict("订单已变更，请重新读取");
        }
    }

    /**
     * 确认支付金额。相同支付事实的重复确认复用已保存状态。
     *
     * @param amountCent 支付金额，单位为分
     * @param paidAt     支付时间
     * @return 支付确认后的订单
     */
    public TradeOrder confirmPayment(long amountCent, LocalDateTime paidAt) {
        return confirmPayment(amountCent, paidAt, orderNo);
    }

    /**
     * 锁内只接受一次全额支付。重复确认保留当前状态，响应快照由应用层在提交后读取。
     *
     * @param amountCent 已付金额，单位为分
     * @param paidAt     支付时间
     * @param key        当前租户和订单内的请求键
     * @return 首次确认后的新聚合，或已完成同次支付的原聚合
     * @throws TradeOrderStateConflict 请求键、金额或订单状态冲突
     */
    public TradeOrder confirmPayment(long amountCent, LocalDateTime paidAt, String key) {
        String digest = paymentDigest(key);
        if (Objects.nonNull(paymentKeyHash)) {
            if (!digest.equals(paymentKeyHash) || !Objects.equals(paidAmountCent, amountCent)) {
                throw new TradeOrderStateConflict("支付请求与首次确认不一致");
            }
            return this;
        }
        if (Objects.nonNull(paidTime) || Objects.nonNull(paidAmountCent)) {
            if ("CONFIRMED".equals(orderState) && "PENDING".equals(fulfillmentState)
                    && "NONE".equals(refundState) && Objects.equals(paidAmountCent, amountCent)) {
                return this;
            }
            throw new TradeOrderStateConflict("历史订单缺少可重放的首次支付凭据");
        }
        long discount = Objects.isNull(merchantDiscountCent) ? 0L : merchantDiscountCent;
        if (!"AWAITING_PAYMENT".equals(orderState) || Objects.isNull(grossAmountCent)
                || discount > grossAmountCent || amountCent != grossAmountCent - discount) {
            throw new TradeOrderStateConflict("订单状态或支付金额与待支付交易不符");
        }
        TradeOrder confirmed = toBuilder().original(originalSnapshot()).paymentKeyHash(digest).orderState("CONFIRMED").paidAmountCent(amountCent)
                .paidTime(Objects.requireNonNull(paidAt, "支付时间")).build();
        pullDomainEvents().forEach(confirmed::registerEvent);
        confirmed.registerEvent(new TradeOrderPaymentConfirmed(tenantId, id, orderNo, paidAt, amountCent));
        return confirmed;
    }

    /**
     * 从不可变成交事实和独立的支付审计恢复首次响应。该结果只用于返回，不能重新提交。
     *
     * @return 支付成立且尚未履约、未退款的快照
     */
    public TradeOrder paymentSnapshot() {
        if (Objects.isNull(paymentKeyHash)) {
            return this;
        }
        if (Objects.isNull(paymentConfirmedBy) || Objects.isNull(paymentConfirmedTime)) {
            throw new TradeOrderStateConflict("缺少已提交的支付审计信息");
        }
        return toBuilder().orderState("CONFIRMED").fulfillmentState("PENDING").refundState("NONE")
                .updatedBy(paymentConfirmedBy).updatedTime(paymentConfirmedTime).build();
    }

    /**
     * @return 首次确认请求的 SHA-256 摘要
     */
    public String paymentKeyHash() {
        return paymentKeyHash;
    }

    /**
     * @return 首次确认操作人
     */
    public Long paymentConfirmedBy() {
        return paymentConfirmedBy;
    }

    /**
     * @return 首次确认时的更新审计时间
     */
    public LocalDateTime paymentConfirmedTime() {
        return paymentConfirmedTime;
    }

    /**
     * 取消仍可取消的订单。
     *
     * @return 取消后的订单
     */
    public TradeOrder cancel() {
        if ("CANCELLED".equals(orderState)) {
            return this;
        }
        if ("FULFILLED".equals(fulfillmentState) || !("AWAITING_PAYMENT".equals(orderState)
                || "CREATED".equals(orderState) || "CONFIRMED".equals(orderState))) {
            throw new TradeOrderStateConflict("当前订单不可取消");
        }
        String refund = "CONFIRMED".equals(orderState) && Objects.nonNull(paidAmountCent) && paidAmountCent > 0
                ? "PROCESSING" : refundState;
        TradeOrder cancelled = toBuilder().original(originalSnapshot()).orderState("CANCELLED").refundState(refund).build();
        pullDomainEvents().forEach(cancelled::registerEvent);
        cancelled.registerEvent(new TradeOrderCancelled(tenantId, id, orderNo));
        return cancelled;
    }

    /**
     * 登记已确认订单的履约结果。
     *
     * @return 履约后的订单
     */
    public TradeOrder fulfill() {
        if ("CONFIRMED".equals(orderState) && "FULFILLED".equals(fulfillmentState)) {
            return this;
        }
        if (!"CONFIRMED".equals(orderState) || !("PENDING".equals(fulfillmentState) || "PARTIAL".equals(fulfillmentState))) {
            throw new TradeOrderStateConflict("当前订单不可确认履约");
        }
        TradeOrder fulfilled = toBuilder().original(originalSnapshot()).fulfillmentState("FULFILLED").build();
        pullDomainEvents().forEach(fulfilled::registerEvent);
        fulfilled.registerEvent(new TradeOrderFulfilled(tenantId, id, orderNo));
        return fulfilled;
    }

    /**
     * 读取<code>id</code>提供给调用方。
     *
     * @return 实际返回<code>id</code>，供调用方取得当前值
     */
    @Override
    public Long id() {
        return id;
    }
}
