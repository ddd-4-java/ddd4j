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
package io.ddd4j.sample.adapter.http.goods;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.ddd4j.sample.domain.goods.model.GoodsSku;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 独立商品接口的单规格响应，隐藏交易目录元数据并将分转换为元。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class GoodsResponse {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 0L;

    /**
     * 示例商品的主键。
     */
    private final Long id;

    /**
     * 当前请求或结果使用的业务编码。
     */
    private final String code;

    /**
     * 当前请求或结果使用的显示名称。
     */
    private final String name;

    /**
     * 商品示例使用的销售价格。
     */
    private final BigDecimal price;

    /**
     * 示例商品可用的库存数量。
     */
    private final Integer stock;

    /**
     * 当前商品、账号或权限记录的业务状态。
     */
    private final GoodsStatus status;

    /**
     * 商品创建时间。
     */
    private final LocalDateTime createTime;

    /**
     * 最近一次更新示例商品的时间。
     */
    private final LocalDateTime updateTime;

    /**
     * 从商品的对外可见属性构造 HTTP 响应。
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
    @JsonCreator()
    public GoodsResponse(@JsonProperty("id") Long id, @JsonProperty("code") String code, @JsonProperty("name") String name, @JsonProperty("price") BigDecimal price, @JsonProperty("stock") Integer stock, @JsonProperty("status") GoodsStatus status, @JsonProperty("createTime") LocalDateTime createTime, @JsonProperty("updateTime") LocalDateTime updateTime) {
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
     * 将商品领域对象转换为 HTTP 响应。
     *
     * @param goods 商品领域对象
     * @return 商品 HTTP 响应
     */
    public static GoodsResponse from(GoodsSpu goods) {
        GoodsSpu source = Objects.requireNonNull(goods, "goods must not be null");
        if (source.getSkus().size() != 1 || !"LIMITED".equals(source.getSkus().get(0).getStockMode())) {
            throw new IllegalArgumentException("独立商品响应只接受单个限量规格");
        }
        GoodsSku sku = source.getSkus().get(0);
        return new GoodsResponse(source.id(), source.getSpuCode(), source.getSpuName(),
                BigDecimal.valueOf(sku.getSalePriceCent(), 2), Math.toIntExact(sku.getStockLimit()),
                GoodsStatus.of(source), source.getCreatedTime(), source.getUpdatedTime());
    }

    /**
     * 获取商品标识。
     *
     * @return 商品标识
     */
    @JsonProperty("id")
    public Long id() {
        return id;
    }

    /**
     * 获取商品编码。
     *
     * @return 商品编码
     */
    @JsonProperty("code")
    public String code() {
        return code;
    }

    /**
     * 获取商品名称。
     *
     * @return 商品名称
     */
    @JsonProperty("name")
    public String name() {
        return name;
    }

    /**
     * 获取商品价格。
     *
     * @return 商品价格
     */
    @JsonProperty("price")
    public BigDecimal price() {
        return price;
    }

    /**
     * 获取库存数量。
     *
     * @return 库存数量
     */
    @JsonProperty("stock")
    public Integer stock() {
        return stock;
    }

    /**
     * 获取商品状态。
     *
     * @return 商品状态
     */
    @JsonProperty("status")
    public GoodsStatus status() {
        return status;
    }

    /**
     * 获取创建时间。
     *
     * @return 创建时间
     */
    @JsonProperty("createTime")
    public LocalDateTime createTime() {
        return createTime;
    }

    /**
     * 获取更新时间。
     *
     * @return 更新时间
     */
    @JsonProperty("updateTime")
    public LocalDateTime updateTime() {
        return updateTime;
    }

    /**
     * 根据<code>id</code>、<code>code</code>、<code>name</code>、<code>price</code>、<code>stock</code>、<code>status</code>比较对象的值是否相等。
     *
     * <p>只比较运行时类型相同的对象。</p>
     *
     * @param obj 用来比较或转换的输入对象
     * @return 对象满足此实现的相等条件时为真
     */
    /**
     * Java 调用方按 Bean 属性读取商品编码。
     *
     * @return 商品编码
     */
    public String getCode() {
        return code;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (Objects.isNull(obj) || getClass() != obj.getClass()) {
            return false;
        }
        GoodsResponse other = (GoodsResponse) obj;
        return Objects.equals(this.id, other.id) && Objects.equals(this.code, other.code) && Objects.equals(this.name, other.name) && Objects.equals(this.price, other.price) && Objects.equals(this.stock, other.stock) && Objects.equals(this.status, other.status) && Objects.equals(this.createTime, other.createTime) && Objects.equals(this.updateTime, other.updateTime);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        int result = 0;
        result = 31 * result + Objects.hashCode(id);
        result = 31 * result + Objects.hashCode(code);
        result = 31 * result + Objects.hashCode(name);
        result = 31 * result + Objects.hashCode(price);
        result = 31 * result + Objects.hashCode(stock);
        result = 31 * result + Objects.hashCode(status);
        result = 31 * result + Objects.hashCode(createTime);
        result = 31 * result + Objects.hashCode(updateTime);
        return result;
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>id</code>、<code>code</code>、<code>name</code>、<code>price</code>、<code>stock</code>、<code>status</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "GoodsResponse[id=" + id + ", code=" + code + ", name=" + name + ", price=" + price + ", stock=" + stock + ", status=" + status + ", createTime=" + createTime + ", updateTime=" + updateTime + "]";
    }
}
