/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.sample.infrastructure.goods;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * 独立商品接口的单规格仓储。按实例隔离，记录不可变的完整商品，不参与门店交易。
 * 写入与快照比较在同一把锁内执行，读写共用一个条件解析入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class InMemoryGoodsSpuRepository implements GoodsSpuRepository {
    private final Map<Long, GoodsSpu> rows = new LinkedHashMap<>();
    private long sequence = 1000L;

    @Override
    public synchronized Optional<GoodsSpu> findById(Long id) {
        return Optional.ofNullable(rows.get(id));
    }

    @Override
    public synchronized GoodsSpu save(GoodsSpu model) {
        if (Objects.nonNull(model.id())) {
            return replace(model);
        }
        if (!"standalone".equals(model.getTenantId()) || !"OTHER".equals(model.getProductKind())
                || model.getSkus().size() != 1 || !"LIMITED".equals(model.getSkus().get(0).getStockMode())
                || !model.getSpuCode().equals(model.getSkus().get(0).getSkuCode())) {
            throw new IllegalArgumentException("独立商品必须是同编码的单限量规格");
        }
        if (exists(new GoodsSpuQuery(model.getTenantId(), model.getSpuCode()))) {
            throw new IllegalArgumentException("商品编码已存在");
        }
        return store(++sequence, model);
    }

    @Override
    public GoodsSpu updateById(GoodsSpu model) {
        return replace(model);
    }

    @Override
    public synchronized GoodsSpu replace(GoodsSpu model) {
        GoodsSpu current = findById(model.id()).orElseThrow(NoSuchElementException::new);
        model.requireCurrent(current);
        if (GoodsStatus.of(current) == GoodsStatus.DELETED || model.getSkus().size() != 1
                || !Objects.equals(model.getSkus().get(0).id(), current.getSkus().get(0).id())) {
            throw new IllegalArgumentException("已删除商品或替换单规格标识的修改无效");
        }
        return store(current.id(), model);
    }

    private GoodsSpu store(long id, GoodsSpu model) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime created = Objects.isNull(model.getCreatedTime()) ? now : model.getCreatedTime();
        GoodsSku sku = model.getSkus().get(0).toBuilder().id(id).spuId(id)
                .createdBy(0L).createdTime(created).updatedBy(0L).updatedTime(now)
                .deleted(model.getDeleted()).build();
        GoodsSpu stored = GoodsSpu.restore(id, model.getTenantId(), model.getSpuCode(), model.getSpuName(),
                model.getProductKind(), model.getCategoryId(), model.getImageUrls(), model.getApplicableShopIds(),
                model.getReviewState(), model.getReviewNote(), model.getIsVisible(), model.getIsOnSale(),
                0L, created, 0L, now, model.getDeleted(), ImmutableList.of(sku));
        rows.put(id, stored);
        return stored;
    }

    @Override
    public synchronized void deleteById(Long id) {
        findById(id).ifPresent(this::deleteGoods);
    }

    @Override
    public void delete(GoodsSpu model) {
        deleteGoods(model);
    }

    @Override
    public synchronized void deleteGoods(GoodsSpu model) {
        if (GoodsStatus.of(model) != GoodsStatus.DELETED) {
            replace(model.changeStatus(GoodsStatus.DELETED));
        }
    }

    @Override
    public GoodsSpu findByCode(String code) {
        GoodsSpu.requireText(code, 64);
        return findFirst(new GoodsSpuQuery("standalone", code)).orElseThrow(NoSuchElementException::new);
    }

    @Override
    public GoodsSpu lockByCode(String code) {
        // 内存仓储不跨调用持锁，在 replace 内原子校验读取的原始快照。
        return findByCode(code);
    }

    @Override
    public GoodsSkuOffer findOffer(long shopId, String skuCode) {
        throw new NoSuchElementException("独立商品不绑定门店，没有可成交报价");
    }

    @Override
    public synchronized List<GoodsSpu> findAll() {
        return ImmutableList.copyOf(rows.values());
    }

    @Override
    public Page<GoodsSpu> page(Query<GoodsSpu> query) {
        List<GoodsSpu> filtered = findList(query);
        long current = query.getCurrent() <= 0 ? 1 : query.getCurrent();
        long size = query.getSize() <= 0 ? 10 : query.getSize();
        int total = filtered.size();
        if (total == 0 || current - 1 > (total - 1) / size) {
            return Page.succeed(ImmutableList.of(), total, current, size);
        }
        int start = (int) ((current - 1) * size);
        return Page.succeed(filtered.subList(start, start + (int) Math.min(size, total - start)), total, current, size);
    }

    @Override
    public Optional<GoodsSpu> findFirst(Query<GoodsSpu> query) {
        return findList(query).stream().findFirst();
    }

    @Override
    public synchronized List<GoodsSpu> findList(Query<GoodsSpu> query) {
        Predicate<GoodsSpu> matches = conditions(query, false);
        return rows.values().stream().filter(matches).sorted(orderBy(query)).collect(Collectors.toList());
    }

    @Override
    public synchronized boolean update(AggregateRoot<?> aggregate, Query<GoodsSpu> query) {
        Predicate<GoodsSpu> matches = conditions(query, true);
        if (!(aggregate instanceof GoodsSpu) || !findById((Long) aggregate.id()).filter(matches).isPresent()) {
            return false;
        }
        replace((GoodsSpu) aggregate);
        return true;
    }

    @Override
    public synchronized boolean deleteByQuery(Query<GoodsSpu> query) {
        Predicate<GoodsSpu> matches = conditions(query, true);
        List<GoodsSpu> selected = rows.values().stream().filter(matches)
                .filter(goods -> GoodsStatus.of(goods) != GoodsStatus.DELETED).collect(ImmutableList.toImmutableList());
        selected.forEach(this::deleteGoods);
        return !selected.isEmpty();
    }

    private Predicate<GoodsSpu> conditions(Query<GoodsSpu> query, boolean write) {
        query.requireEntityQuery();
        if (query.hasSet() || query.hasSelect() || query.hasGroupBy() || StrKit.isNotBlank(query.getHaving())
                || query.isIgnoreTenantId() || !query.getOrConditions().isEmpty() || (write && query.hasOrderBy())) {
            throw new IllegalArgumentException("独立商品仓储不支持该查询选项");
        }
        List<LambdaCondition> where = query.getWhereConditions();
        if (write && where.stream().noneMatch(condition -> !"tenantId".equals(condition.property())
                && !"deleted".equals(condition.property()))) {
            throw new IllegalArgumentException("商品条件写入必须指定筛选条件");
        }
        Predicate<GoodsSpu> matches = goods -> true;
        for (LambdaCondition condition : where) {
            matches = matches.and(predicate(condition));
        }
        return matches;
    }

    private Predicate<GoodsSpu> predicate(LambdaCondition condition) {
        String property = condition.property();
        String operator = condition.operator();
        Object value = condition.value();
        if (condition.propertyRef().isDomain() && condition.propertyRef().ownerType() == GoodsSku.class
                && "salePriceCent".equals(property) && value instanceof BigDecimal
                && (">=".equals(operator) || "<=".equals(operator))) {
            return goods -> {
                int order = BigDecimal.valueOf(goods.getSkus().get(0).getSalePriceCent()).compareTo((BigDecimal) value);
                return ">=".equals(operator) ? order >= 0 : order <= 0;
            };
        }
        if (!condition.propertyRef().isDomain() || condition.propertyRef().ownerType() != GoodsSpu.class) {
            throw new IllegalArgumentException("仅允许商品领域属性");
        }
        if ("LIKE".equals(operator) && "spuName".equals(property) && value instanceof String) {
            return goods -> goods.getSpuName().contains((String) value);
        }
        if ("=".equals(operator)) {
            switch (property) {
                case "id":
                    return goods -> Objects.equals(goods.id(), value);
                case "tenantId":
                    return goods -> Objects.equals(goods.getTenantId(), value);
                case "spuCode":
                    return goods -> Objects.equals(goods.getSpuCode(), value);
                case "spuName":
                    return goods -> Objects.equals(goods.getSpuName(), value);
                case "deleted":
                    return goods -> Objects.equals(goods.getDeleted(), value);
                case "reviewState":
                    return goods -> Objects.equals(goods.getReviewState(), value);
                case "isOnSale":
                    return goods -> Objects.equals(goods.getIsOnSale(), value);
                default:
                    break;
            }
        }
        throw new IllegalArgumentException("独立商品仓储不支持条件 " + property + " " + operator);
    }

    private Comparator<GoodsSpu> orderBy(Query<GoodsSpu> query) {
        Comparator<GoodsSpu> order = (left, right) -> 0;
        for (LambdaCondition condition : query.getOrderByConditions()) {
            Comparator<GoodsSpu> next;
            switch (condition.property()) {
                case "id":
                    next = Comparator.comparing(GoodsSpu::id);
                    break;
                case "createTime":
                case "createdTime":
                    next = Comparator.comparing(GoodsSpu::getCreatedTime);
                    break;
                case "updateTime":
                case "updatedTime":
                    next = Comparator.comparing(GoodsSpu::getUpdatedTime);
                    break;
                case "price":
                    next = Comparator.comparing(goods -> goods.getSkus().get(0).getSalePriceCent());
                    break;
                default:
                    throw new IllegalArgumentException("独立商品仓储不支持该排序");
            }
            order = order.thenComparing("DESC".equals(condition.operator()) ? next.reversed() : next);
        }
        return order.thenComparing(GoodsSpu::id);
    }
}
