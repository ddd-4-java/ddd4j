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
package io.ddd4j.sample.quarkus.goods.domain;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.kit.lang.SFunction;
import io.ddd4j.kit.lang.StrKit;

import java.math.BigDecimal;

/**
 * 商品充血查询对象（第三轨：Model/Query 快速 CRUD 模式）。
 *
 * <p>继承 ddd4j-core 的 {@link Query} 基类，自动获得充血查询能力：
 * <ul>
 *   <li>{@link #page()} - 分页查询，返回 {@code Page<Goods>}</li>
 *   <li>{@link #list()} - 列表查询，返回 {@code List<Goods>}</li>
 *   <li>{@link #one()} - 单条查询（不存在返回 null）</li>
 *   <li>{@link #oneOpt()} - 单条查询（返回 Optional）</li>
 *   <li>{@link #count()} - 计数</li>
 *   <li>{@link #exist()} / {@link #notExist()} - 存在性判断</li>
 *   <li>{@link #one(String, Object...)} - 断言查询，查不到抛异常</li>
 * </ul>
 *
 * <p>子类只需要绑定到具体的聚合根类型（{@link #repository()}），
 * 即可享受充血查询。所有条件通过显式 getter/setter 暴露，
 * 业务侧可直接以链式或传统方式构造查询条件。
 *
 * <h2>使用示例</h2>
 * <pre>{@code
 * // 1. 链式构建
 * Page<Goods> page = new GoodsQuery()
 *     .setKeyword("iPhone")
 *     .setStatus(GoodsStatus.ON_SALE)
 *     .current(1).size(20)
 *     .orderBy("createTime_DESC")
 *     .page();
 *
 * // 2. 简单计数
 * long count = new GoodsQuery().setStatus(GoodsStatus.ON_SALE).count();
 *
 * // 3. 单条查询
 * Goods product = new GoodsQuery().setCode("SKU-001").one();
 * }</pre>
 *
 * <p>本查询类刻意不依赖 Lombok，更贴近 Quarkus / Jakarta 生态的"显式优于隐式"风格。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsQuery extends Query<Goods> {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 商品编码（精确匹配）。
     */
    private String code;
    /**
     * 商品名称（模糊匹配）。
     */
    private String nameLike;
    /**
     * 商品状态（精确匹配）。
     */
    private GoodsStatus status;
    /**
     * 最低价格（大于等于）。
     */
    private BigDecimal priceMin;
    /**
     * 最高价格（小于等于）。
     */
    private BigDecimal priceMax;

    /**
     * Applies comma-separated, whitelisted sort expressions such as {@code price_DESC}.
     *
     * @param orderBys 逗号分隔的排序表达式
     * @return 当前查询对象
     */
    public GoodsQuery setOrderBys(String orderBys) {
        if (StrKit.isBlank(orderBys)) {
            return this;
        }
        for (String orderBy : orderBys.split(",")) {
            applyOrderBy(orderBy);
        }
        return this;
    }

    /**
     * 将排序表达式解析为商品查询支持的字段及方向。
     *
     * @param orderBy 请求中传入的排序表达式
     */
    private void applyOrderBy(String orderBy) {
        String[] tokens = orderBy.trim().split("_");
        if (tokens.length != 2) {
            return;
        }
        boolean descending = "DESC".equalsIgnoreCase(tokens[1]);
        switch (tokens[0]) {
            case "id":
                applyOrder(descending, Goods::id);
                break;
            case "createTime":
                applyOrder(descending, Goods::getCreateTime);
                break;
            case "updateTime":
                applyOrder(descending, Goods::getUpdateTime);
                break;
            case "price":
                applyOrder(descending, Goods::getPrice);
                break;
            default:
                break;
        }
    }

    /**
     * 按方向为商品查询追加领域属性排序条件。
     *
     * @param descending 是否按降序排列
     * @param property   商品排序所使用的领域属性引用
     */
    private void applyOrder(boolean descending, SFunction<Goods, ?> property) {
        if (descending) {
            orderByDesc(property);
            return;
        }
        orderByAsc(property);
    }

    /**
     * 绑定到 {@link Goods} 聚合根的仓储实例。
     * <p>
     * {@link Query#page()} / {@link #list()} / {@link #one()} 等充血查询方法
     * 会通过本方法获取仓储，再委托给 {@link GoodsRepository}。
     *
     * @return {@link Goods} 聚合根的仓储实例
     */
    @Override
    public Repository<Goods, Long> repository() {
        return RepositoryRegistry.repository(Goods.class);
    }

    /**
     * 获取商品编码。
     *
     * @return 商品编码
     */
    public String getCode() {
        return code;
    }

    /**
     * 设置商品编码。
     *
     * @param code 商品编码
     * @return 当前查询对象
     */
    public GoodsQuery setCode(String code) {
        this.code = code;
        return this;
    }

    /**
     * 获取模糊匹配的商品名称。
     *
     * @return 模糊匹配的商品名称
     */
    public String getNameLike() {
        return nameLike;
    }

    /**
     * 设置模糊匹配的商品名称。
     *
     * @param nameLike 模糊匹配的商品名称
     * @return 当前查询对象
     */
    public GoodsQuery setNameLike(String nameLike) {
        this.nameLike = nameLike;
        return this;
    }

    /**
     * 获取商品状态。
     *
     * @return 商品状态
     */
    public GoodsStatus getStatus() {
        return status;
    }

    /**
     * 设置商品状态。
     *
     * @param status 商品状态
     * @return 当前查询对象
     */
    public GoodsQuery setStatus(GoodsStatus status) {
        this.status = status;
        return this;
    }

    /**
     * 获取最低价格。
     *
     * @return 最低价格
     */
    public BigDecimal getPriceMin() {
        return priceMin;
    }

    /**
     * 设置最低价格。
     *
     * @param priceMin 最低价格
     * @return 当前查询对象
     */
    public GoodsQuery setPriceMin(BigDecimal priceMin) {
        this.priceMin = priceMin;
        return this;
    }

    /**
     * 获取最高价格。
     *
     * @return 最高价格
     */
    public BigDecimal getPriceMax() {
        return priceMax;
    }

    /**
     * 设置最高价格。
     *
     * @param priceMax 最高价格
     * @return 当前查询对象
     */
    public GoodsQuery setPriceMax(BigDecimal priceMax) {
        this.priceMax = priceMax;
        return this;
    }
}
