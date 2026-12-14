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
package io.ddd4j.core.cqrs.query;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 领域统计的单个结果项。属性由适配器映射，别名只作为结果键使用。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@EqualsAndHashCode
public final class QueryProjection {
    /**
     * 用于校验投影标识符的模式。
     */
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    /**
     * 投影的选列或汇总方式。
     */
    private final Kind kind;
    /**
     * 条件或投影引用的领域属性。
     */
    private final String property;
    /**
     * 对外返回投影值时使用的键。
     */
    private final String alias;

    /**
     * 创建选列项并校验业务结果键。
     *
     * @param kind     选列方式
     * @param property 领域属性名，统计行数时允许为空
     * @param alias    业务结果键
     */
    @JsonCreator
    public QueryProjection(@JsonProperty("kind") Kind kind,
                           @JsonProperty("property") String property,
                           @JsonProperty("alias") String alias) {
        Objects.requireNonNull(kind, "kind");
        if (Objects.isNull(alias) || !NAME.matcher(alias).matches()) {
            throw new IllegalArgumentException("Invalid projection alias: " + alias);
        }
        if (Objects.isNull(property) && kind != Kind.COUNT) {
            throw new IllegalArgumentException("Expected a domain property for " + kind);
        }
        this.kind = kind;
        this.property = property;
        this.alias = alias;
    }

    /**
     * 将按位置命名的结果列还原成业务键。驱动可能折叠列名大小写，空的 SUM 也可能被映射为整行 null。
     *
     * @param items 与选列顺序相同的投影项
     * @param row   以 p0、p1 等为键的结果
     * @return 保留大小写和空值的业务结果
     */
    public static Map<String, Object> namedRow(List<QueryProjection> items, Map<String, Object> row) {
        Map<String, Object> named = new LinkedHashMap<String, Object>();
        for (int index = 0; index < items.size(); index++) {
            Object value = Objects.isNull(row) ? null : row.getOrDefault("p" + index, row.get("P" + index));
            named.put(items.get(index).alias(), value);
        }
        return named;
    }

    /**
     * 获取选列方式。
     *
     * @return 选列方式
     */
    @JsonProperty("kind")
    public Kind kind() {
        return kind;
    }

    /**
     * 获取领域属性名。
     *
     * @return 领域属性名，统计行数时允许为空
     */
    @JsonProperty("property")
    public String property() {
        return property;
    }

    /**
     * 获取业务结果键。
     *
     * @return 业务结果键
     */
    @JsonProperty("alias")
    public String alias() {
        return alias;
    }

    /**
     * 展示选列方式、来源属性和业务别名。
     *
     * @return 投影项的文本表示
     */
    @Override
    public String toString() {
        return "QueryProjection[kind=" + kind + ", property=" + property + ", alias=" + alias + "]";
    }

    /**
     * 允许由框架翻译的三种选列方式。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public enum Kind {
        /**
         * 按属性取值，混合统计时作为分组键。
         */
        COLUMN,
        /**
         * 对非空数值求和，无匹配值时返回空值。
         */
        SUM,
        /**
         * 统计匹配行数或指定属性的非空值数量。
         */
        COUNT
    }
}
