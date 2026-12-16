package io.ddd4j.sample.infrastructure;

import com.google.common.collect.ImmutableList;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 根据锁定的聚合和目标聚合识别规格差异。已有规格的所属商品与编码均不可变，
 * 未改动的规格不参与更新，避免仅修改商品名称时刷新全部规格的审计信息。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public final class SkuChanges {

    private final List<GoodsSku> inserted = new ArrayList<>();
    private final List<GoodsSku> updated = new ArrayList<>();
    private final List<Long> removed;

    /**
     * 在写入任何一行之前完成父子标识检查。
     *
     * @param current 当前交易锁定的商品
     * @param target  领域操作完成后的目标商品
     */
    public SkuChanges(GoodsSpu current, GoodsSpu target) {
        requireIdentity(current, target);
        Map<Long, GoodsSku> remaining = new LinkedHashMap<>();
        current.getSkus().forEach(sku -> remaining.put(sku.id(), sku));
        for (GoodsSku item : target.getSkus()) {
            if (!current.getTenantId().equals(item.getTenantId())
                    || (Objects.nonNull(item.getSpuId()) && !current.id().equals(item.getSpuId()))) {
                throw new IllegalArgumentException("规格不属于当前商品");
            }
            if (Objects.isNull(item.id())) {
                inserted.add(item);
                continue;
            }
            GoodsSku previous = remaining.remove(item.id());
            if (Objects.isNull(previous) || !previous.getSkuCode().equals(item.getSkuCode())) {
                throw new IllegalArgumentException("规格不存在、重复或编码被修改");
            }
            if (!Objects.equals(previous.getSkuName(), item.getSkuName())
                    || !Objects.equals(previous.getSalePriceCent(), item.getSalePriceCent())
                    || !Objects.equals(previous.getListPriceCent(), item.getListPriceCent())
                    || !Objects.equals(previous.getStockMode(), item.getStockMode())
                    || !Objects.equals(previous.getStockLimit(), item.getStockLimit())) {
                updated.add(item);
            }
        }
        removed = ImmutableList.copyOf(remaining.keySet());
    }

    /**
     * 校验调用方没有跨租户、跨商品替换父行。
     *
     * @param current 已锁定的商品
     * @param target  待修改或删除的商品
     */
    public static void requireIdentity(GoodsSpu current, GoodsSpu target) {
        if (!current.id().equals(target.id()) || !current.getTenantId().equals(target.getTenantId())
                || !current.getSpuCode().equals(target.getSpuCode())) {
            throw new IllegalArgumentException("商品标识与当前租户下锁定的记录不匹配");
        }
        target.requireCurrent(current);
    }
}
