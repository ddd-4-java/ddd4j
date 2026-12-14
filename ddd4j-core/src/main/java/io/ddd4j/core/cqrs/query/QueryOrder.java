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
import com.google.common.collect.ImmutableList;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.core.ddd.model.metadata.DomainFieldInfo;
import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.kit.lang.StrKit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * 将业务排序键或持久化对象的默认顺序转换成同一组类型化排序条件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class QueryOrder {
    /**
     * 排序表达式通过静态入口解析。
     */
    private QueryOrder() {
    }

    /**
     * 显式排序优先。分组或投影查询由调用方指定顺序，避免引用结果集外的列。
     *
     * @param query    本次查询
     * @param rowType  持久化类型
     * @param property 将注解中的列名或属性名解析为持久化属性
     * @return 本次查询使用的排序，结果不会写回查询对象
     */
    public static List<LambdaCondition> resolve(Query<?> query, Class<?> rowType, Function<String, String> property) {
        if (query.hasOrderBy() || query.hasGroupBy() || query.hasSelect()) {
            return query.getOrderByConditions();
        }
        val annotation = rowType.getAnnotation(OrderBy.class);
        if (Objects.isNull(annotation) || (annotation.value().length == 1 && !StrKit.hasText(annotation.value()[0]))) {
            return ImmutableList.of();
        }
        return parse(annotation.value(), name -> new PropertyRef(PropertySpace.PERSISTENCE, rowType, property.apply(name)));
    }

    /**
     * 解析领域属性及对应的下划线写法。调用方可在写入查询前进一步限制可用的属性。
     *
     * @param model        查询对应的领域类型
     * @param declarations 业务排序键，按优先级排列
     * @return 已解析的领域排序条件
     */
    public static List<LambdaCondition> domain(Class<?> model, String... declarations) {
        if (Objects.isNull(model)) {
            throw new IllegalArgumentException("Declare the query model before sorting");
        }
        val metadata = DomainModelHelper.getModelInfo(model, DeclaredQueryFields.class, name -> name);
        if (Objects.isNull(metadata)) {
            throw new IllegalArgumentException("Unknown domain model: " + model.getName());
        }
        return parse(declarations, name -> {
            String property = Objects.nonNull(metadata.findField(name)) ? name : metadata.getFieldList().stream()
                    .map(DomainFieldInfo::getProperty)
                    .filter(key -> name.equals(StrKit.toUnderlineCase(key)))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown domain sort field: " + name));
            return new PropertyRef(PropertySpace.DOMAIN, model, property);
        });
    }

    /**
     * 按声明顺序分解排序项并解析属性。
     *
     * @param declarations 调用方声明的排序表达式
     * @param property     将声明的属性名解析为属性引用的函数
     * @return 带排序方向的条件列表
     */
    private static List<LambdaCondition> parse(String[] declarations, Function<String, PropertyRef> property) {
        val orders = new ArrayList<LambdaCondition>();
        for (String declaration : declarations) {
            for (String token : declaration.split(",", -1)) {
                String name = token.trim();
                if (!StrKit.hasText(name)) {
                    throw new IllegalArgumentException("Missing sort field");
                }
                String lower = name.toLowerCase(Locale.ROOT);
                boolean desc = lower.endsWith("_desc");
                if (desc || lower.endsWith("_asc")) {
                    name = name.substring(0, name.lastIndexOf('_'));
                }
                val ref = property.apply(name);
                orders.add(desc ? LambdaCondition.desc(ref) : LambdaCondition.asc(ref));
            }
        }
        return orders;
    }
}
