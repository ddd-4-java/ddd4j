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
package io.ddd4j.spring.util;

import cn.hutool.core.collection.CollUtil;
import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 映射工具类（Spring 适配层）
 *
 * <p>依赖 Spring BeanKit 进行属性拷贝，属于 Spring 适配层。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@UtilityClass
public final class MappingKit {
    /**
     * 在基础工具中隔离 Spring 类型映射与其他业务映射。
     */
    private final String BEAN_MAPPING_NAMESPACE = MappingKit.class.getName();

    /**
     * 注册类型映射关系。
     *
     * @param source 源类型
     * @param target 目标类型
     */
    public void map(Class source, Class target) {
        io.ddd4j.kit.lang.MappingKit.map(BEAN_MAPPING_NAMESPACE, source, target);
    }

    /**
     * 查询源类型对应的目标类型。
     *
     * @param source 源类型
     * @param <T>    目标类型
     * @return 已注册的目标类型
     */
    public <T> Class<T> get(Class source) {
        return io.ddd4j.kit.lang.MappingKit.get(BEAN_MAPPING_NAMESPACE, Objects.requireNonNull(source));
    }

    /**
     * 按已注册的类型映射转换对象。
     *
     * @param source 源对象
     * @param <T>    目标类型
     * @param <S>    源类型
     * @return 转换后的目标对象
     */
    public <T, S> T convert(S source) {
        if (Objects.isNull(source)) {
            return null;
        }
        Class<T> targetClass = get(source.getClass());
        return BeanKit.copy(source, targetClass);
    }

    /**
     * 按已注册的类型映射逐项转换列表。
     *
     * @param source 源对象列表
     * @param <T>    目标类型
     * @param <S>    源类型
     * @return 转换后的目标对象列表
     */
    public <T, S> List<T> convert(List<S> source) {
        if (CollUtil.isEmpty(source)) {
            return new ArrayList<>();
        }
        Class<T> targetClass = get(source.get(0).getClass());
        return BeanKit.copy(source, targetClass);
    }

}
