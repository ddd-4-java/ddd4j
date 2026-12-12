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

import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.kit.lang.ReflectKit;
import org.apache.commons.lang3.reflect.FieldUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 缓存查询类到领域属性的映射。字段值每次执行时从当前查询实例读取。 */
final class DeclaredQueryFields {
    private record Binding(Field field, QueryField predicate) {}
    private static final ClassValue<List<Binding>> BINDINGS = new ClassValue<>() {
        @Override
        protected List<Binding> computeValue(Class<?> type) {
            Class<?> model = Query.modelType(type.asSubclass(Query.class));
            if (Objects.isNull(model)) {
                return List.of();
            }
            Set<String> properties = DomainModelHelper.getModelInfo(model, DeclaredQueryFields.class, name -> name).getFieldList().stream()
                    .map(info -> info.getProperty()).collect(Collectors.toSet());
            var bindings = new ArrayList<Binding>();
            var seen = new HashSet<String>();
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
            return List.copyOf(bindings);
        }
    };

    private DeclaredQueryFields() {}

    static List<LambdaCondition> conditions(Query<?> query, List<LambdaCondition> explicit) {
        List<Binding> bindings = BINDINGS.get(query.getClass());
        if (bindings.isEmpty()) {
            return explicit;
        }
        List<LambdaCondition> result = new ArrayList<>(explicit);
        Class<?> modelType = Query.modelType(query.getClass());
        for (Binding binding : bindings) {
            Object value = ReflectKit.getFieldValue(query, binding.field);
            if (Objects.nonNull(value)) {
                LambdaCondition condition = binding.predicate.condition(modelType, value);
                if (!(condition.value() instanceof Collection<?> items && items.isEmpty()) && !result.contains(condition)) {
                    result.add(condition);
                }
            }
        }
        return result;
    }
}
