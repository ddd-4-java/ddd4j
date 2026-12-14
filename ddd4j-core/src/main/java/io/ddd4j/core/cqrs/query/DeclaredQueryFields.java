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

import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import lombok.EqualsAndHashCode;
import io.ddd4j.core.ddd.model.metadata.DomainFieldInfo;
import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.core.ddd.model.metadata.DomainModelInfo;
import io.ddd4j.kit.lang.ReflectKit;
import org.apache.commons.lang3.reflect.FieldUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 缓存查询类到领域属性的映射。字段值每次执行时从当前查询实例读取。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class DeclaredQueryFields {
    /**
     * 查询字段与其匹配条件的绑定，供声明式查询读取字段值时复用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @EqualsAndHashCode
    private static final class Binding {
        /**
         * 读取查询条件值的反射字段。
         */
        private final Field field;
        /**
         * 根据字段名称推导的属性和运算符。
         */
        private final QueryField predicate;

        /**
         * 将查询字段与解析出的谓词配对。
         *
         * @param field     查询对象中声明条件的字段
         * @param predicate 字段对应的条件定义
         */
        Binding(Field field, QueryField predicate) {
            this.field = field;
            this.predicate = predicate;
        }

        /**
         * 读取声明条件的查询字段。
         *
         * @return 用于从查询对象取值的字段
         */
        public Field field() {
            return field;
        }

        /**
         * 读取与字段配对的条件定义。
         *
         * @return 字段对应的属性和运算符
         */
        public QueryField predicate() {
            return predicate;
        }

        /**
         * 列出查询字段及其对应的谓词。
         *
         * @return 字段绑定的可读表示
         */
        @Override
        public String toString() {
            return "Binding[field=" + field + ", predicate=" + predicate + "]";
        }
    }

    /**
     * 按查询类型缓存的字段与条件绑定。
     */
    private static final ClassValue<List<Binding>> BINDINGS = new ClassValue<List<Binding>>() {
        @Override
        protected List<Binding> computeValue(Class<?> type) {
            Class<?> model = Query.modelType(type.asSubclass(Query.class));
            if (Objects.isNull(model)) {
                return ImmutableList.of();
            }
            DomainModelInfo<?> modelInfo = DomainModelHelper.getModelInfo(model, DeclaredQueryFields.class, name -> name);
            if (Objects.isNull(modelInfo)) {
                return ImmutableList.of();
            }
            Set<String> properties = Objects.requireNonNull(modelInfo).getFieldList().stream()
                    .map(DomainFieldInfo::getProperty).collect(Collectors.toSet());
            val bindings = new ArrayList<Binding>();
            val seen = new HashSet<String>();
            for (Field field : FieldUtils.getAllFieldsList(type)) {
                if (field.getDeclaringClass() == Query.class || field.isSynthetic()
                        || Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())
                        || !seen.add(field.getName())) {
                    continue;
                }
                String name = field.getName();
                QueryField predicate = properties.contains(name) ? new QueryField(name, "=") : QueryField.parse(name);
                if (properties.contains(predicate.property())) {
                    bindings.add(new Binding(field, predicate));
                }
            }
            return ImmutableList.copyOf(bindings);
        }
    };

    /**
     * 字段映射由查询类型共享，无需创建解析器实例。
     */
    private DeclaredQueryFields() {}

    /**
     * 将候选查询字段按领域属性归类。
     *
     * @param type   声明查询字段的查询类型
     * @param values 查询字段名及其候选值
     * @return 属性与候选条件的对应关系
     */
    static Map<String, LambdaCondition> alternatives(Class<? extends Query> type, Map<String, ?> values) {
        if (Objects.isNull(values) || values.isEmpty()) {
            return ImmutableMap.of();
        }
        Class<?> model = Query.modelType(type);
        if (Objects.isNull(model)) {
            throw new IllegalArgumentException("Declare the query model before using alternatives");
        }
        val metadata = DomainModelHelper.getModelInfo(model, DeclaredQueryFields.class, name -> name);
        if (Objects.isNull(metadata)) {
            throw new IllegalArgumentException("Declare the query model before using alternatives");
        }
        val group = new LinkedHashMap<String, LambdaCondition>();
        values.forEach((name, value) -> {
            QueryField field = Objects.nonNull(metadata.findField(name)) ? new QueryField(name, "=") : QueryField.parse(name);
            if (Objects.isNull(metadata.findField(field.property())) || Objects.isNull(value)) {
                throw new IllegalArgumentException("Expected a mapped field and a value: " + name);
            }
            if (field.emptyPattern(value)) {
                return;
            }
            LambdaCondition condition = field.condition(model, value);
            if (condition.value() instanceof Collection<?> && ((Collection<?>) condition.value()).isEmpty()) {
                throw new IllegalArgumentException("Empty alternatives for " + name);
            }
            group.put(name, condition);
        });
        return group;
    }

    /**
     * 把查询对象中声明的条件和显式条件合并。
     *
     * @param query    业务查询对象
     * @param explicit 调用方显式添加的条件
     * @return 实际交给仓储的查询条件
     */
    static List<LambdaCondition> conditions(Query<?> query, List<LambdaCondition> explicit) {
        List<Binding> bindings = BINDINGS.get(query.getClass());
        if (bindings.isEmpty()) {
            return explicit;
        }
        List<LambdaCondition> result = new ArrayList<>(explicit);
        Class<?> modelType = Query.modelType(query.getClass());
        for (Binding binding : bindings) {
            Object value = ReflectKit.getFieldValue(query, binding.field());
            if (Objects.nonNull(value) && !binding.predicate().emptyPattern(value)) {
                LambdaCondition condition = binding.predicate().condition(modelType, value);
                if (!(condition.value() instanceof Collection<?> && ((Collection<?>) condition.value()).isEmpty()) && !result.contains(condition)) {
                    result.add(condition);
                }
            }
        }
        return result;
    }
}
