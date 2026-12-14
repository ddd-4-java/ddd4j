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

import lombok.val;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.cqrs.query.QueryField;
import io.ddd4j.core.cqrs.query.QueryOrder;
import io.ddd4j.core.ddd.model.AggregateRoot;
import org.springframework.util.StringUtils;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 将早期字符串查询后缀转换成现有 Lambda/PropertyRef 查询条件。
 *
 * <p>绑定器只接受接口允许的属性。分组 OR 由业务代码根据请求构造，HTTP 参数不能直接传入
 * 任意条件组、原生 SQL 或 JSON 表达式。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class LegacyQueryBinder {

    /**
     * 由查询绑定器单独处理的控制参数。
     */
    private static final Set<String> QUERY_CONTROL_FIELDS = ImmutableSet.of("current", "size", "fills");
    /**
     * 旧请求中明确禁止直接绑定的查询选项。
     */
    private static final Set<String> UNSUPPORTED_FIELDS = ImmutableSet.of(
            "select", "groupBy", "having", "ors", "keyword", "fields");
    /**
     * 旧版查询参数通过静态入口绑定。
     */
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
     *
     * @param query             业务查询对象
     * @param modelType         允许请求引用的领域模型类型
     * @param key               带条件后缀的请求字段名
     * @param value             待处理的字段值
     * @param allowedProperties 可用于条件和排序的属性白名单
     */
    private static void bindCondition(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                                      String key, Object value, Set<String> allowedProperties) {
        QueryField field = QueryField.parse(key);
        requireAllowed(field.property(), allowedProperties);
        val condition = field.condition(modelType, value);
        boolean include = !(condition.value() instanceof Collection<?> && ((Collection<?>) condition.value()).isEmpty());
        query.addCondition(include, condition.propertyRef(), condition.operator(), condition.value());
    }

    /**
     * 解析旧排序字符串，字段仍须通过同一个白名单。
     *
     * @param query             业务查询对象
     * @param modelType         允许请求引用的领域模型类型
     * @param value             待处理的字段值
     * @param allowedProperties 可用于条件和排序的属性白名单
     */
    private static void bindOrderBys(Query<?> query, Class<? extends AggregateRoot<?>> modelType,
                                     Object value, Set<String> allowedProperties) {
        if (Objects.isNull(value)) {
            return;
        }
        String[] keys = StringUtils.tokenizeToStringArray(String.valueOf(value), ",");
        val orders = QueryOrder.domain(modelType, keys);
        // 先校验整组排序键，后续键不允许时也不会留下前面的部分排序。
        orders.forEach(order -> requireAllowed(order.property(), allowedProperties));
        orders.forEach(order -> query.addOrderBy(order.propertyRef(), order.operator()));
    }

    /**
     * 校验领域属性，未知字段直接失败。
     *
     * @param property          待校验的领域属性名
     * @param allowedProperties 可用于条件和排序的属性白名单
     */
    private static void requireAllowed(String property, Set<String> allowedProperties) {
        if (!allowedProperties.contains(property)) {
            throw new IllegalArgumentException("Query property is not allowed: " + property);
        }
    }

    /**
     * 只暴露 JavaBean 属性作为默认白名单，不暴露聚合内部事件集合等字段。
     *
     * @param modelType 待提取属性名的领域模型
     * @return 可作为请求筛选和排序字段的属性名集合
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
}
