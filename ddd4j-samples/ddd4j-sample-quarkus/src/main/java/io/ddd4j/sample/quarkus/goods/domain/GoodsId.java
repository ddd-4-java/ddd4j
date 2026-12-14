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

import java.io.Serializable;
import java.util.Objects;

/**
 * 商品标识值对象（第三轨：Model/Query 快速 CRUD 模式）。
 *
 * <p>值对象：不可变、自描述、相等性基于值（而非引用）。
 * 相比直接使用 {@code Long}，值对象能：
 * <ul>
 *   <li>携带校验逻辑（构造时保证非空且为正）</li>
 *   <li>明确业务语义（区分"商品ID"和"订单ID"等普通 Long）</li>
 *   <li>易于在未来迁移到分布式 ID（雪花算法、UUID）</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsId implements Serializable {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 正数商品标识值。
     */
    private final Long value;

    /**
     * 用持久化主键创建商品标识。
     *
     * @param value 构造标识或配置对象的原值
     */
    private GoodsId(Long value) {
        if (Objects.isNull(value) || value <= 0) {
            throw new IllegalArgumentException("goodsId must be positive");
        }
        this.value = value;
    }

    /**
     * 创建商品 ID 值对象。
     *
     * @param value 主键值
     * @return GoodsId 实例
     */
    public static GoodsId of(Long value) {
        return new GoodsId(value);
    }

    /**
     * 获取主键值。
     *
     * @return 主键
     */
    public Long value() {
        return value;
    }

    /**
     * 根据<code>value</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof GoodsId)) {
            return false;
        }
        GoodsId that = (GoodsId) o;
        return Objects.equals(value, that.value);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hashCode(value);
    }

    /**
     * 生成用于调试和日志的对象描述。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "GoodsId{" + value + '}';
    }
}
