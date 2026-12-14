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
package io.ddd4j.core.ddd.event;

import com.fasterxml.jackson.annotation.JsonValue;
import io.ddd4j.kit.lang.StrKit;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/**
 * 全局唯一事件标识。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class EventId implements Serializable {

    /**
     * Java 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 事件 UUID。
     */
    private final UUID value;

    /**
     * 创建随机事件标识。
     */
    public EventId() {
        this(UUID.randomUUID());
    }

    /**
     * 使用 UUID 创建事件标识。
     *
     * @param value UUID 值
     */
    public EventId(UUID value) {
        this.value = Objects.requireNonNull(value, "value must not be null");
    }

    /**
     * 解析事件标识。
     *
     * @param value UUID 文本；{@code null} 返回 {@code null}
     * @return 事件标识或 {@code null}
     */
    public static EventId valueOf(String value) {
        if (StrKit.isBlank(value)) {
            return null;
        }
        return new EventId(UUID.fromString(value));
    }

    /**
     * 返回 UUID 值。
     *
     * @return UUID 值
     */
    public UUID asUuid() {
        return value;
    }

    /**
     * 返回 UUID 文本。
     *
     * @return UUID 文本
     */
    @JsonValue
    public String asString() {
        return value.toString();
    }

    /**
     * 根据<code>value</code>比较对象的值是否相等。
     *
     * @param object 用于此操作的 <code>object</code>（<code>Object</code>）
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object object) {
        if (this == object) {
            return true;
        }
        if (!(object instanceof EventId)) {
            return false;
        }
        EventId that = (EventId) object;
        return Objects.equals(value, that.value);
    }

    /**
     * 用<code>value</code>计算哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(value);
    }

    /**
     * 生成用于调试和日志的对象描述。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return asString();
    }

}
