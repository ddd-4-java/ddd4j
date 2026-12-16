package io.ddd4j.sample.domain.goods.model;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.exception.GoodsStateConflict;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import lombok.Value;
import org.apache.commons.lang3.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;

/**
 * 商品聚合，包含当前销售规格。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
@EqualsAndHashCode(callSuper = false)
@Builder(access = AccessLevel.PRIVATE, toBuilder = true)
public class GoodsSpu extends AggregateRoot<Long> {
    /**
     * 同一次编辑只保留最初加载的快照，不序列化、不参与值比较。
     */
    @Getter(AccessLevel.NONE)
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private transient GoodsSpu original;
    /**
     * 商品主键。
     */
    Long id;
    /**
     * 租户标识。
     */
    String tenantId;
    /**
     * 租户内稳定商品编码，创建后不可变。
     */
    String spuCode;
    /**
     * 对客商品名称。
     */
    String spuName;
    /**
     * 商品形态：PACKAGE 套餐，VOUCHER 代金券，OTHER 其他已识别形态。
     */
    String productKind;
    /**
     * 业务商品分类主键，未归类时为空。
     */
    Long categoryId;
    /**
     * 有序商品图片地址数组，首项为主图。
     */
    List<String> imageUrls;
    /**
     * 适用的本地门店ID字符串数组；空数组表示无适用门店，NULL表示范围待确认，不表示全部门店。
     */
    List<String> applicableShopIds;
    /**
     * 本次商品资料审核进度：DRAFT 草稿，PENDING 待审，APPROVED 通过，REJECTED 驳回。
     */
    String reviewState;
    /**
     * 最近一次业务审核意见。
     */
    String reviewNote;
    /**
     * 是否展示给顾客：0 隐藏，1 展示；独立于可售状态。
     */
    Integer isVisible;
    /**
     * 业务是否开放购买：0 停售，1 可售；仍需校验门店、规格及库存规则。
     */
    Integer isOnSale;
    /**
     * 创建人ID，0表示系统。
     */
    Long createdBy;
    /**
     * 建档时间。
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
     * 商品销售规格列表。
     */
    List<GoodsSku> skus;

    /**
     * 建立在指定门店可售的不限量套餐。
     *
     * @param tenant 租户编号
     * @param code   业务编号
     * @param name   业务名称
     * @param shopId 门店主键
     * @param sku    初始商品规格
     * @return 新的商品聚合
     */
    public static GoodsSpu listPackage(String tenant, String code, String name, long shopId, GoodsSku sku) {
        requireText(tenant, 32);
        requireText(code, 64);
        requireText(name, 256);
        if (shopId <= 0) {
            throw new IllegalArgumentException("商品须绑定有效门店");
        }
        if (Objects.isNull(sku) || !tenant.equals(sku.getTenantId())) {
            throw new IllegalArgumentException("商品与规格必须属于同一租户");
        }
        sku.validateFor(tenant, null);
        return builder().tenantId(tenant).spuCode(code).spuName(name)
                .productKind("PACKAGE").reviewState("APPROVED").isVisible(1).isOnSale(1)
                .applicableShopIds(ImmutableList.of(Long.toString(shopId))).skus(ImmutableList.of(sku)).build();
    }

    /**
     * 要求文本非空白、长度不超过限制且无首尾空白。
     *
     * @param value 待校验文本
     * @param max   字符串长度上限
     * @throws IllegalArgumentException 文本为空白、过长或含首尾空白
     */
    public static void requireText(String value, int max) {
        if (StrKit.isBlank(value) || value.length() > max || !value.equals(StringUtils.strip(value))) {
            throw new IllegalArgumentException("名称或编码为空、超长或含首尾空白");
        }
    }

    /**
     * 从已持久化数据恢复聚合，保留表结构允许的历史空值。
     *
     * @param id                数据库主键
     * @param tenantId          租户编号
     * @param spuCode           租户内 SPU 编号
     * @param spuName           商品名称
     * @param productKind       商品类型
     * @param categoryId        类目编号
     * @param imageUrls         商品图片地址
     * @param applicableShopIds 适用门店编号列表
     * @param reviewState       审核状态
     * @param reviewNote        审核备注
     * @param isVisible         可见标记
     * @param isOnSale          上架标记
     * @param createdBy         创建者编号
     * @param createdTime       创建时间
     * @param updatedBy         最近更新者编号
     * @param updatedTime       最近更新时间
     * @param deleted           逻辑删除标记
     * @param skus              规格集合
     * @return 恢复的商品聚合
     */
    public static GoodsSpu restore(
            Long id, String tenantId, String spuCode,
            String spuName, String productKind, Long categoryId,
            List<String> imageUrls, List<String> applicableShopIds, String reviewState,
            String reviewNote, Integer isVisible, Integer isOnSale,
            Long createdBy, LocalDateTime createdTime, Long updatedBy,
            LocalDateTime updatedTime, Integer deleted, List<GoodsSku> skus) {
        if (Objects.isNull(skus) || skus.isEmpty()) {
            throw new IllegalArgumentException("商品必须包含规格");
        }
        Set<String> codes = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (GoodsSku sku : skus) {
            if (Objects.isNull(sku) || !codes.add(sku.getSkuCode()) || !ids.add(sku.id())) {
                throw new IllegalArgumentException("规格不能为空，主键和编码在商品内必须唯一");
            }
            sku.validateFor(tenantId, id);
        }
        return restoreHeader(
            id, tenantId, spuCode,
            spuName, productKind, categoryId,
            imageUrls, applicableShopIds, reviewState,
            reviewNote, isVisible, isOnSale,
            createdBy, createdTime, updatedBy,
            updatedTime, deleted)
                .toBuilder().skus(ImmutableList.copyOf(skus)).build();
    }

    /**
     * 仅供响应式仓储在批量读取子行前映射父行。调用方须用完整子行重新恢复聚合。
     *
     * @param id                数据库主键
     * @param tenantId          租户编号
     * @param spuCode           租户内 SPU 编号
     * @param spuName           商品名称
     * @param productKind       商品类型
     * @param categoryId        类目编号
     * @param imageUrls         商品图片地址
     * @param applicableShopIds 适用门店编号列表
     * @param reviewState       审核状态
     * @param reviewNote        审核备注
     * @param isVisible         可见标记
     * @param isOnSale          上架标记
     * @param createdBy         创建者编号
     * @param createdTime       创建时间
     * @param updatedBy         最近更新者编号
     * @param updatedTime       最近更新时间
     * @param deleted           逻辑删除标记
     * @return 未装配子项的只读父行
     */
    public static GoodsSpu restoreHeader(
            Long id, String tenantId, String spuCode,
            String spuName, String productKind, Long categoryId,
            List<String> imageUrls, List<String> applicableShopIds, String reviewState,
            String reviewNote, Integer isVisible, Integer isOnSale,
            Long createdBy, LocalDateTime createdTime, Long updatedBy,
            LocalDateTime updatedTime, Integer deleted) {
        if (Objects.isNull(id) || id <= 0) {
            throw new IllegalArgumentException("恢复聚合必须提供已持久化的主键");
        }
        requireText(tenantId, 32);
        requireText(spuCode, 64);
        return builder()
                .id(id).tenantId(tenantId).spuCode(spuCode)
                .spuName(spuName).productKind(productKind).categoryId(categoryId)
                .imageUrls(Objects.isNull(imageUrls) ? null : ImmutableList.copyOf(imageUrls)).applicableShopIds(Objects.isNull(applicableShopIds) ? null : ImmutableList.copyOf(applicableShopIds)).reviewState(reviewState)
                .reviewNote(reviewNote).isVisible(isVisible).isOnSale(isOnSale)
                .createdBy(createdBy).createdTime(createdTime).updatedBy(updatedBy)
                .updatedTime(updatedTime).deleted(deleted).skus(ImmutableList.of())
                .build();
    }

    /**
     * 建立没有门店报价的单规格草稿。商品编码同时用作唯一规格编码。
     *
     * @param tenant    租户编号
     * @param code      商品编码
     * @param name      商品名称
     * @param priceCent 售价，单位为分
     * @param stock     销售数量上限
     * @return 待保存的商品及限量规格
     */
    public static GoodsSpu draft(String tenant, String code, String name, long priceCent, int stock) {
        requireText(tenant, 32);
        GoodsSku sku = GoodsSku.builder().tenantId(tenant).skuCode(code).skuName(name)
                .salePriceCent(priceCent).stockMode("LIMITED").stockLimit((long) stock).deleted(0).build();
        sku.validateFor(tenant, null);
        return builder().tenantId(tenant).spuCode(code).spuName(name).productKind("OTHER")
                .reviewState("DRAFT").isVisible(0).isOnSale(0).deleted(0)
                .applicableShopIds(ImmutableList.of()).skus(ImmutableList.of(sku)).build();
    }

    private GoodsSpu originalSnapshot() {
        if (skus.isEmpty()) {
            throw new IllegalStateException("缺少完整的聚合明细");
        }
        return Objects.isNull(original) ? this : original;
    }

    /**
     * 在同一事务锁定后校验原始快照，避免旧对象覆盖已提交的父行或子项。
     *
     * @param current 当前锁定的完整聚合
     * @throws GoodsStateConflict 读取后聚合已经变更
     */
    public void requireCurrent(GoodsSpu current) {
        GoodsSpu expected = Objects.isNull(original) ? this : original;
        if (skus.isEmpty() || !expected.equals(current)) {
            throw new GoodsStateConflict();
        }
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

    /**
     * 改名只影响后续报价，已成交订单使用自己的名称快照。
     *
     * @param name 商品名称
     * @return 改名后的商品
     */
    public GoodsSpu rename(String name) {
        requireText(name, 256);
        return toBuilder().original(originalSnapshot()).spuName(name).build();
    }

    /**
     * 未审核或没有规格的商品不能开售。
     *
     * @param onSale 上架时为真，下架时为假
     * @return 切换销售状态后的商品
     */
    public GoodsSpu changeSale(boolean onSale) {
        if (onSale && (!"APPROVED".equals(reviewState) || skus.isEmpty())) {
            throw new IllegalArgumentException("上架需要已审核商品和有效规格");
        }
        return toBuilder().original(originalSnapshot()).isOnSale(onSale ? 1 : 0).build();
    }

    /**
     * 整批校验后再构造新聚合，避免失败时污染原规格。
     *
     * @param additions 同一租户内尚未分配主键的规格
     * @return 包含新增规格的商品
     */
    public GoodsSpu addSkus(List<GoodsSku> additions) {
        if (Objects.isNull(additions) || additions.isEmpty() || additions.size() > 100) {
            throw new IllegalArgumentException("一次须添加 1 至 100 个规格");
        }
        Set<String> codes = new HashSet<>();
        skus.forEach(sku -> codes.add(sku.getSkuCode()));
        List<GoodsSku> updated = new ArrayList<>(skus);
        for (GoodsSku sku : additions) {
            if (Objects.isNull(sku) || !tenantId.equals(sku.getTenantId()) || Objects.nonNull(sku.id())
                    || !codes.add(sku.getSkuCode())) {
                throw new IllegalArgumentException("新增规格必须同租户、无主键且编码唯一");
            }
            sku.validateFor(tenantId, null);
            updated.add(sku);
        }
        return toBuilder().original(originalSnapshot()).skus(ImmutableList.copyOf(updated)).build();
    }

    /**
     * 价格按分传入。若任意编码不属于当前商品，整批拒绝。
     *
     * @param prices 按规格编码给出的新售价，单位为分
     * @return 整批调整售价后的商品
     */
    public GoodsSpu changePrices(Map<String, Long> prices) {
        if (Objects.isNull(prices) || prices.isEmpty() || prices.size() > 100) {
            throw new IllegalArgumentException("一次须调整 1 至 100 个规格");
        }
        Set<String> pending = new HashSet<>(prices.keySet());
        List<GoodsSku> updated = new ArrayList<>(skus.size());
        for (GoodsSku sku : skus) {
            String code = sku.getSkuCode();
            updated.add(pending.remove(code) ? sku.changePrice(prices.get(code)) : sku);
        }
        if (!pending.isEmpty()) {
            throw new NoSuchElementException("商品未包含指定规格");
        }
        return toBuilder().original(originalSnapshot()).skus(ImmutableList.copyOf(updated)).build();
    }

    /**
     * 仅移除当前商品的规格，至少保留一个可用规格。
     *
     * @param skuCode 待移除的规格编码
     * @return 移除指定规格后的商品
     */
    public GoodsSpu removeSku(String skuCode) {
        requireText(skuCode, 64);
        List<GoodsSku> retained = skus.stream().filter(sku -> !skuCode.equals(sku.getSkuCode())).collect(ImmutableList.toImmutableList());
        if (retained.size() == skus.size()) {
            throw new NoSuchElementException("规格不存在");
        }
        if (retained.isEmpty()) {
            throw new IllegalArgumentException("商品须保留至少一个规格");
        }
        return toBuilder().original(originalSnapshot()).skus(retained).build();
    }

    /**
     * 独立单规格演示将审核和上架合并为一次操作。门店目录仍须按审核结果调用 {@link #changeSale}。
     *
     * @param status 请求的状态
     * @return 状态变更后的商品
     */
    public GoodsSpu changeStatus(GoodsStatus status) {
        Objects.requireNonNull(status, "status");
        if (!"OTHER".equals(productKind) || skus.size() != 1 || !"LIMITED".equals(skus.get(0).getStockMode())
                || Objects.isNull(applicableShopIds) || !applicableShopIds.isEmpty() || GoodsStatus.of(this) == GoodsStatus.DELETED) {
            throw new IllegalArgumentException("仅允许修改未删除的独立单规格商品");
        }
        if (status == GoodsStatus.DELETED) {
            return toBuilder().original(originalSnapshot()).deleted(1).isVisible(0).isOnSale(0).build();
        }
        boolean draft = status == GoodsStatus.DRAFT;
        return toBuilder().original(originalSnapshot()).reviewState(draft ? "DRAFT" : "APPROVED").isVisible(draft ? 0 : 1)
                .isOnSale(status == GoodsStatus.ON_SALE ? 1 : 0).build();
    }
}
