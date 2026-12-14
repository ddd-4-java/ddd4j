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
    /**
     * 按映射名称保存的对象键值转换表。
     */
    private final Map<String, Map<Object, Object>> BEAN_MAPPINGS = new ConcurrentHashMap<>();

    /**
     * 为业务标识登记键值映射。
     *
     * @param biz   业务标识
     * @param key   映射键
     * @param value 映射值
     * @param <K>   映射键类型
     * @param <V>   映射值类型
     */
    public <K, V> void map(String biz, K key, V value) {
        Map<Object, Object> mappings = BEAN_MAPPINGS.computeIfAbsent(biz, k -> new ConcurrentHashMap<>());
        mappings.put(key, value);
    }

    /**
     * 仅当值仍与注册时一致才移除映射，保留其他组件后来写入的值。
     *
     * @param biz   业务标识
     * @param key   已登记的键
     * @param value 注册时的值
     * @return 是否移除了对应关系
     */
    public boolean remove(String biz, Object key, Object value) {
        Map<Object, Object> mappings = BEAN_MAPPINGS.get(biz);
        return Objects.nonNull(mappings) && mappings.remove(key, value);
    }

    /**
     * 读取指定业务标识下的映射值。
     *
     * @param field  业务标识
     * @param source 映射键
     * @param <K>    映射键类型
     * @param <V>    映射值类型
     * @return 对应映射值；不存在时返回 null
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
