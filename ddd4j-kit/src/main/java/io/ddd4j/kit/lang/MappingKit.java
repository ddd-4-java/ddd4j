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
package io.ddd4j.kit.lang;

import cn.hutool.core.collection.CollUtil;
import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * 用于对象映射，按 biz 隔离
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@UtilityClass
public final class MappingKit {
    // Bean容器
    /** \u6309\u6620\u5c04\u540d\u79f0\u4fdd\u5b58\u7684\u5bf9\u8c61\u952e\u503c\u8f6c\u6362\u8868\u3002 */
    private final Map<String, Map<Object, Object>> BEAN_MAPPINGS = new ConcurrentHashMap<>();

    /**
     * \u4e3a\u4e1a\u52a1\u6807\u8bc6\u767b\u8bb0\u952e\u503c\u6620\u5c04\u3002
     * @param biz \u4e1a\u52a1\u6807\u8bc6
     * @param key \u6620\u5c04\u952e
     * @param value \u6620\u5c04\u503c
     * @param <K> \u6620\u5c04\u952e\u7c7b\u578b
     * @param <V> \u6620\u5c04\u503c\u7c7b\u578b
     */
    public <K, V> void map(String biz, K key, V value) {
        Map<Object, Object> mappings = BEAN_MAPPINGS.computeIfAbsent(biz, k -> new ConcurrentHashMap<>());
        mappings.put(key, value);
    }

    /**
     * \u8bfb\u53d6\u6307\u5b9a\u4e1a\u52a1\u6807\u8bc6\u4e0b\u7684\u6620\u5c04\u503c\u3002
     * @param field \u4e1a\u52a1\u6807\u8bc6
     * @param source \u6620\u5c04\u952e
     * @param <K> \u6620\u5c04\u952e\u7c7b\u578b
     * @param <V> \u6620\u5c04\u503c\u7c7b\u578b
     * @return \u5bf9\u5e94\u6620\u5c04\u503c\uff1b\u4e0d\u5b58\u5728\u65f6\u8fd4\u56de null
     */
    public static <K, V> V get(String field, K source) {
        Map<Object, Object> mappings = BEAN_MAPPINGS.get(field);
        if (Objects.isNull(mappings)) {
            return null;
        }
        return (V) mappings.get(source);
    }

    /**
     * 使用 {@link BeanKit} 将对象转换为已注册的目标类型。
     *
     * @param biz    业务标识
     * @param source 源对象
     * @param <T>    目标类型
     * @return 转换后的对象；源对象为 null 时返回 null
     */
    public <T> T convert(String biz, Object source) {
        return convert(biz, source, BeanKit::copy);
    }

    /**
     * 使用指定的拷贝函数转换对象，按源对象的实际类型查找目标类型。
     *
     * @param biz    业务标识
     * @param source 源对象
     * @param copy   接收源对象及已注册目标类型的拷贝函数
     * @param <T>    目标类型
     * @return 转换后的对象；源对象为 null 时返回 null
     */
    public <T> T convert(String biz, Object source, BiFunction<Object, Class<T>, T> copy) {
        if (Objects.isNull(source)) {
            return null;
        }
        return copy.apply(source, get(biz, source.getClass()));
    }

    /**
     * 使用 {@link BeanKit} 按首元素的类型映射转换整个列表。
     *
     * @param biz    业务标识
     * @param source 源对象列表
     * @param <T>    目标元素类型
     * @return 按输入顺序转换的列表；输入为 null 或为空时返回可修改的空列表
     */
    public <T> List<T> convertList(String biz, List<?> source) {
        return convertList(biz, source, BeanKit::copy);
    }

    /**
     * 使用指定的拷贝函数转换列表，目标类型取首元素的实际类型对应的映射。
     *
     * @param biz    业务标识
     * @param source 源对象列表
     * @param copy   接收源列表及已注册目标类型的拷贝函数
     * @param <T>    目标元素类型
     * @return 转换后的列表；输入为 null 或为空时返回可修改的空列表
     */
    public <T> List<T> convertList(String biz, List<?> source, BiFunction<List<?>, Class<T>, List<T>> copy) {
        if (CollUtil.isEmpty(source)) {
            return new ArrayList<>();
        }
        return copy.apply(source, get(biz, source.get(0).getClass()));
    }
}
