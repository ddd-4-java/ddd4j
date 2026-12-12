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
package io.ddd4j.data.event.store.panache.entity;

import java.io.Serializable;
import java.util.Objects;

/**
 * {@link PanacheStoredEventEntity} 的复合主键类。
 *
 * <p>主键由 {@code aggregate_type} + {@code aggregate_id} + {@code version} 组成，
 * 保证同一聚合类型流内的版本号唯一。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public class PanacheStoredEventId implements Serializable {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 聚合类型。
     */
    private String aggregateType;
    /**
     * 聚合标识。
     */
    private String aggregateId;
    /**
     * 事件版本。
     */
    private long version;

    /**
     * 创建空的复合主键，供 JPA 使用。
     */
    public PanacheStoredEventId() {
    }

    /**
     * 创建事件复合主键。
     *
     * @param aggregateType 聚合类型
     * @param aggregateId   聚合标识
     * @param version       事件版本
     */
    public PanacheStoredEventId(String aggregateType, String aggregateId, long version) {
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.version = version;
    }

    /**
     * 返回聚合标识。
     *
     * @return 聚合标识
     */
    public String getAggregateId() {
        return aggregateId;
    }

    /**
     * 返回聚合类型。
     *
     * @return 聚合类型
     */
    public String getAggregateType() {
        return aggregateType;
    }

    /**
     * 返回事件版本。
     *
     * @return 事件版本
     */
    public long getVersion() {
        return version;
    }

    /**
     * 根据<code>aggregateType</code>、<code>aggregateId</code>、<code>version</code>比较对象的值是否相等。
     *
     * <p>只比较运行时类型相同的对象。</p>
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (Objects.isNull(o) || getClass() != o.getClass()) {
            return false;
        }
        PanacheStoredEventId that = (PanacheStoredEventId) o;
        return version == that.version
                && Objects.equals(aggregateType, that.aggregateType)
                && Objects.equals(aggregateId, that.aggregateId);
    }

    /**
     * 用<code>aggregateType</code>、<code>aggregateId</code>、<code>version</code>计算哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(aggregateType, aggregateId, version);
    }
}
