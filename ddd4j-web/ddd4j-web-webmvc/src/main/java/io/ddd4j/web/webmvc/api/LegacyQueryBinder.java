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
package io.ddd4j.web.webmvc.api;

import java.util.Collections;
import io.ddd4j.core.cqrs.query.PropertyRef;
import io.ddd4j.core.cqrs.query.PropertySpace;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 将早期字符串查询后缀转换成现有 Lambda/PropertyRef 查询条件。
 *
 * <p>绑定器只生成 ORM 无关的条件，不拼接 SQL。需要 OR、原生 SQL 或 JSON 表达式时，
 * 必须先由查询 AST 和对应 ORM 方言提供安全实现，不能退化成 AND 条件或字符串透传。</p>
 */
public final class LegacyQueryBinder {

    private static final Set<String> QUERY_CONTROL_FIELDS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList("current", "size", "fills")));
    private static final Set<String> UNSUPPORTED_FIELDS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("select", "groupBy", "having", "ors", "keyword", "fields")));
    private static final List<SuffixRule> RULES = Collections.unmodifiableList(Arrays.asList(
            new SuffixRule("NotIn", "NOT_IN", ValueKind.COLLECTION),
            new SuffixRule("NotLike", "NOT_LIKE", ValueKind.SINGLE),
            new SuffixRule("MinEq", ">=", ValueKind.SINGLE),
            new SuffixRule("MaxEq", "<=", ValueKind.SINGLE),
            new SuffixRule("Start", ">=", ValueKind.SINGLE),
            new SuffixRule("End", "<=", ValueKind.SINGLE),
            new SuffixRule("LikeLeft", "LIKE_LEFT", ValueKind.SINGLE),
            new SuffixRule("LikeRight", "LIKE_RIGHT", ValueKind.SINGLE),
            new SuffixRule("Like", "LIKE", ValueKind.SINGLE),
            new SuffixRule("Not", "<>", ValueKind.SINGLE),
            new SuffixRule("Min", ">", ValueKind.SINGLE),
            new SuffixRule("Max", "<", ValueKind.SINGLE),
            new SuffixRule("In", "IN", ValueKind.COLLECTION)));

    private LegacyQueryBinder() {
    }

    /**
     * 按模型 JavaBean 属性白名单绑定旧请求字段。
     *
     * @param query     要追加条件的查询
     * @param modelType 聚合领域类型
     * @param source    原始 HTTP 参数
     */
    public static void bind(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                            Map<String, ?> source) {
        bind(query, modelType, source, beanProperties(modelType));
    }

    /**
     * 按显式属性白名单绑定旧请求字段。
     *
     * @param query             要追加条件的查询
     * @param modelType         聚合领域类型
     * @param source            原始 HTTP 参数
     * @param allowedProperties 允许查询和排序的领域属性
     */
    public static void bind(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                            Map<String, ?> source, Set<String> allowedProperties) {
        Objects.requireNonNull(query, "query must not be null");
        Objects.requireNonNull(modelType, "modelType must not be null");
        Objects.requireNonNull(allowedProperties, "allowedProperties must not be null");
        if (Objects.isNull(source) || source.isEmpty()) {
            return;
        }
        for (Map.Entry<String, ?> entry : source.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (QUERY_CONTROL_FIELDS.contains(key) || "ignoreTenantId".equals(key)
                    && !Boolean.parseBoolean(String.valueOf(value))) {
                continue;
            }
            if (UNSUPPORTED_FIELDS.contains(key) || key.contains("InJson")) {
                throw new IllegalArgumentException("Raw SQL, OR or JSON query is not supported: " + key);
            }
            if ("ignoreTenantId".equals(key)) {
                throw new IllegalArgumentException("Cross-tenant query requires an authorized application scope");
            }
            if ("orderBys".equals(key)) {
                bindOrderBys(query, modelType, value, allowedProperties);
                continue;
            }
            bindCondition(query, modelType, key, value, allowedProperties);
        }
    }

    /**
     * 将单个旧属性后缀转换为一个 ORM 无关条件。
     */
    private static void bindCondition(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                                      String key, Object value, Set<String> allowedProperties) {
        if (key.endsWith("IsNull")) {
            String property = requireAllowed(key.substring(0, key.length() - "IsNull".length()), allowedProperties);
            String operator = Boolean.parseBoolean(String.valueOf(value)) ? "IS_NULL" : "IS_NOT_NULL";
            query.addCondition(true, property(modelType, property), operator, null);
            return;
        }
        for (SuffixRule rule : RULES) {
            if (key.endsWith(rule.suffix)) {
                String property = requireAllowed(key.substring(0, key.length() - rule.suffix.length()),
                        allowedProperties);
                Object conditionValue = rule.valueKind == ValueKind.COLLECTION ? collection(value) : value;
                boolean hasCondition = !(conditionValue instanceof Collection<?>)
                        || !((Collection<?>) conditionValue).isEmpty();
                query.addCondition(hasCondition, property(modelType, property), rule.operator, conditionValue);
                return;
            }
        }
        String property = requireAllowed(key, allowedProperties);
        query.addCondition(true, property(modelType, property), "=", value);
    }

    /**
     * 解析旧排序字符串，字段仍须通过同一个白名单。
     */
    private static void bindOrderBys(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                                     Object value, Set<String> allowedProperties) {
        if (Objects.isNull(value)) {
            return;
        }
        for (String token : String.valueOf(value).split(",")) {
            String orderBy = token.trim();
            if (orderBy.isEmpty()) {
                continue;
            }
            String lower = orderBy.toLowerCase();
            boolean descending = lower.endsWith("_desc");
            boolean ascending = lower.endsWith("_asc");
            String property = orderBy;
            if (descending) {
                property = orderBy.substring(0, orderBy.length() - "_desc".length());
            } else if (ascending) {
                property = orderBy.substring(0, orderBy.length() - "_asc".length());
            }
            requireAllowed(property, allowedProperties);
            query.addOrderBy(property(modelType, property), descending ? "DESC" : "ASC");
        }
    }

    /**
     * 将逗号分隔字符串或集合统一为不可为空的候选值列表。
     */
    private static List<Object> collection(Object value) {
        if (Objects.isNull(value)) {
            return Collections.emptyList();
        }
        List<Object> values = new ArrayList<>();
        if (value instanceof Collection<?>) {
            values.addAll((Collection<?>) value);
        } else if (value.getClass().isArray()) {
            for (Object item : (Object[]) value) {
                values.add(item);
            }
        } else {
            for (String item : String.valueOf(value).split(",")) {
                String trimmed = item.trim();
                if (!trimmed.isEmpty()) {
                    values.add(trimmed);
                }
            }
        }
        return values;
    }

    /**
     * 校验领域属性并返回属性名，未知字段直接失败。
     */
    private static String requireAllowed(String property, Set<String> allowedProperties) {
        if (!allowedProperties.contains(property)) {
            throw new IllegalArgumentException("Query property is not allowed: " + property);
        }
        return property;
    }

    /**
     * 使用领域类型构造类型化属性引用，避免反射执行客户端提供的方法。
     */
    private static <M extends AggregateRoot<?>> PropertyRef property(Class<M> modelType, String property) {
        return new PropertyRef(PropertySpace.DOMAIN, modelType, property);
    }

    /**
     * 只暴露 JavaBean 属性作为默认白名单，不暴露聚合内部事件集合等字段。
     */
    private static Set<String> beanProperties(Class<?> modelType) {
        try {
            Set<String> properties = new LinkedHashSet<>();
            for (PropertyDescriptor descriptor : Introspector.getBeanInfo(modelType, Object.class)
                    .getPropertyDescriptors()) {
                properties.add(descriptor.getName());
            }
            return properties;
        } catch (IntrospectionException exception) {
            throw new IllegalArgumentException("Cannot inspect query properties for " + modelType.getName(), exception);
        }
    }

    private enum ValueKind {
        SINGLE,
        COLLECTION
    }

    /**
     * 单个后缀到操作符的不可变映射。
     */
    private static final class SuffixRule {
        private final String suffix;
        private final String operator;
        private final ValueKind valueKind;

        private SuffixRule(String suffix, String operator, ValueKind valueKind) {
            this.suffix = suffix;
            this.operator = operator;
            this.valueKind = valueKind;
        }
    }
}
