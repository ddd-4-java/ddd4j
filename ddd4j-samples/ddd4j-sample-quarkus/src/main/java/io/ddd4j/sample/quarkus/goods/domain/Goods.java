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

import io.ddd4j.core.ddd.model.AggregateRoot;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 商品 PO 实体（第三轨：Model/Query 快速 CRUD 模式）。
 *
 * <p>本类与同包下 {@code ddd4j-sample-rich-model} 中 {@code Order} 聚合形成对比：
 * <ul>
 *   <li>{@code Order} 充血模型：状态机、不变量、事件全部下沉到聚合根方法（{@code pay()} / {@code ship()}）</li>
 *   <li>本类轻量 PO：仅包含数据字段与基本 getter/setter，
 *       业务校验由应用服务（{@code GoodsApplicationService}）统一编排</li>
 * </ul>
 *
 * <p>实体仍继承 {@link AggregateRoot}，因为 ddd4j 的 {@code Repository<M, ID>}
 * 约束仓储只针对聚合根——这是 ddd4j 唯一的领域模型基类。
 * 但本示例的 Goods 不会调用任何充血方法（如 {@code save()} / {@code delete()}），
 * 持久化由应用服务统一编排。
 *
 * <p>本类显式实现 {@code Serializable} 并提供 getter/setter，
 * 以保持 PO 风格（不依赖 Lombok），更贴近 Quarkus 生态习惯。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class Goods extends AggregateRoot<Long> implements Serializable {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 商品主键 ID。
     */
    private Long id;
    /**
     * 商品编码（业务唯一键）。
     */
    private String code;
    /**
     * 商品名称。
     */
    private String name;
    /**
     * 商品价格。
     */
    private BigDecimal price;
    /**
     * 库存数量。
     */
    private Integer stock;
    /**
     * 商品状态。
     */
    private GoodsStatus status;
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 最后更新时间。
     */
    private LocalDateTime updateTime;

    /**
     * 无参构造器（持久化框架需要）。
     */
    public Goods() {
    }

    /**
     * 全参构造器。
     *
     * @param id         商品标识
     * @param code       商品编码
     * @param name       商品名称
     * @param price      商品价格
     * @param stock      库存数量
     * @param status     商品状态
     * @param createTime 创建时间
     * @param updateTime 更新时间
     */
    public Goods(Long id, String code, String name, BigDecimal price, Integer stock,
                 GoodsStatus status, LocalDateTime createTime, LocalDateTime updateTime) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.price = price;
        this.stock = stock;
        this.status = status;
        this.createTime = createTime;
        this.updateTime = updateTime;
    }

    /**
     * 读取商品主键 ID。
     *
     * @return 商品主键 ID
     */
    @Override
    public Long id() {
        return id;
    }

    /**
     * 设置商品标识。
     *
     * @param id 商品标识
     */
    public void setId(Long id) {
        this.id = id;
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
     */
    public void setCode(String code) {
        this.code = code;
    }

    /**
     * 获取商品名称。
     *
     * @return 商品名称
     */
    public String getName() {
        return name;
    }

    /**
     * 设置商品名称。
     *
     * @param name 商品名称
     */
    public void setName(String name) {
        this.name = name;
    }

    /**
     * 获取商品价格。
     *
     * @return 商品价格
     */
    public BigDecimal getPrice() {
        return price;
    }

    /**
     * 设置商品价格。
     *
     * @param price 商品价格
     */
    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    /**
     * 获取库存数量。
     *
     * @return 库存数量
     */
    public Integer getStock() {
        return stock;
    }

    /**
     * 设置库存数量。
     *
     * @param stock 库存数量
     */
    public void setStock(Integer stock) {
        this.stock = stock;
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
     */
    public void setStatus(GoodsStatus status) {
        this.status = status;
    }

    /**
     * 获取创建时间。
     *
     * @return 创建时间
     */
    public LocalDateTime getCreateTime() {
        return createTime;
    }

    /**
     * 设置创建时间。
     *
     * @param createTime 创建时间
     */
    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    /**
     * 获取更新时间。
     *
     * @return 更新时间
     */
    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    /**
     * 设置更新时间。
     *
     * @param updateTime 更新时间
     */
    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }

    /**
     * 根据<code>id</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Goods)) {
            return false;
        }
        Goods product = (Goods) o;
        return Objects.equals(id, product.id);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>id</code>、<code>code</code>、<code>name</code>、<code>price</code>、<code>stock</code>、<code>status</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "Goods{id=" + id + ", code='" + code + "', name='" + name + "', price=" + price
                + ", stock=" + stock + ", status=" + status + '}';
    }
}
