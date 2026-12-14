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

import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableList;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import io.ddd4j.kit.lang.StrKit;

import java.lang.reflect.Array;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * 把声明式查询字段或经过白名单检查的 HTTP 条件映射到已有条件模型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@EqualsAndHashCode
public final class QueryField {
    /**
     * 条件或投影引用的领域属性。
     */
    private final String property;
    /**
     * 应用于字段值的比较运算符。
     */
    private final String operator;

    /**
     * 创建查询字段与运算符的映射。
     *
     * @param property 领域属性名
     * @param operator 条件运算符
     */
    @JsonCreator
    public QueryField(@JsonProperty("property") String property,
                      @JsonProperty("operator") String operator) {
        this.property = property;
        this.operator = operator;
    }

    /**
     * 获取领域属性名。
     *
     * @return 领域属性名
     */
    @JsonProperty("property")
    public String property() {
        return property;
    }

    /**
     * 获取条件运算符。
     *
     * @return 条件运算符
     */
    @JsonProperty("operator")
    public String operator() {
        return operator;
    }

    /**
     * 展示查询属性和比较方式。
     *
     * @return 属性与运算符的文本表示
     */
    @Override
    public String toString() {
        return "QueryField[property=" + property + ", operator=" + operator + "]";
    }

    /**
     * 查询字段后缀与条件运算符的对应关系。
     */
    private static final Map<String, String> SUFFIXES = com.google.common.collect.ImmutableMap.<String, String>builder()
            .put("NotIn", "NOT_IN")
            .put("NotLike", "NOT_LIKE")
            .put("MinEq", ">=")
            .put("MaxEq", "<=")
            .put("Start", ">=")
            .put("End", "<=")
            .put("LikeLeft", "LIKE_LEFT")
            .put("LikeRight", "LIKE_RIGHT")
            .put("Like", "LIKE")
            .put("Not", "<>")
            .put("Min", ">")
            .put("Max", "<")
            .put("In", "IN")
            .put("IsNull", "IS_NULL")
            .build();

    /**
     * 识别最长的已知后缀，普通字段使用等值条件。
     *
     * @param name 查询字段名
     * @return 领域属性和条件运算符
     */
    public static QueryField parse(String name) {
        String suffix = SUFFIXES.keySet().stream()
                .filter(key -> name.length() > key.length() && name.endsWith(key))
                .max(Comparator.comparingInt(String::length)).orElse("");
        return new QueryField(name.substring(0, name.length() - suffix.length()), SUFFIXES.getOrDefault(suffix, "="));
    }

    /**
     * 创建供适配器安全绑定的条件。调用方决定是否跳过空值。
     *
     * @param modelType 领域类型
     * @param value     声明字段值或请求字段值
     * @return WHERE 条件
     */
    public LambdaCondition condition(Class<?> modelType, Object value) {
        PropertyRef ref = new PropertyRef(PropertySpace.DOMAIN, modelType, property);
        if ("IS_NULL".equals(operator)) {
            return new LambdaCondition(ref, Boolean.parseBoolean(String.valueOf(value)) ? "IS_NULL" : "IS_NOT_NULL", null);
        }
        if ("IN".equals(operator) || "NOT_IN".equals(operator)) {
            return new LambdaCondition(ref, operator, values(value));
        }
        return new LambdaCondition(ref, operator, value);
    }

    /**
     * 空的模糊搜索词不限制结果，普通等值条件仍可以匹配空字符串。
     *
     * @param value 待处理的字段值
     * @return 仅当模糊查询值应当忽略时为 {@code true}
     */
    boolean emptyPattern(Object value) {
        return StrKit.isEmpty(value) && operator.contains("LIKE");
    }

    /**
     * 将多值条件规范化为列表。
     *
     * @param value 待处理的字段值
     * @return 供集合运算符逐项绑定的值
     */
    private static List<?> values(Object value) {
        if (Objects.isNull(value)) {
            return ImmutableList.of();
        }
        if (value instanceof Collection<?>) {
            Collection<?> values = (Collection<?>) value;
            return values.stream().distinct().collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        }
        if (value.getClass().isArray()) {
            return IntStream.range(0, Array.getLength(value)).mapToObj(i -> Array.get(value, i)).distinct().collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        }
        return Arrays.stream(String.valueOf(value).split(",")).map(String::trim)
                .filter(StrKit::isNotBlank).distinct().collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }
}
