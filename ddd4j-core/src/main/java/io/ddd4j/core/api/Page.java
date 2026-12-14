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
package io.ddd4j.core.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 分页数据对象
 * 实现集合接口，集合操作的是records对象
 *
 * @param <T> 当前页记录类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class Page<T> implements Iterable<T> {

    /**
     * 回写当前页数据列表
     */
    private List<T> records;
    /**
     * 回写总记录数
     */
    private long total;
    /**
     * 回写当前页码，默认 1 代表第一页
     */
    private long current = 1L;
    /**
     * 回写每页大小，默认 10 条每页
     */
    private long size = 10L;
    /**
     * 扩展字段
     */
    private Map<String, Object> extras;

    /**
     * 构造分页对象（仅指定页码和每页大小）。
     *
     * @param current 当前页码
     * @param size    每页大小
     */
    public Page(long current, long size) {
        this.current = current;
        this.size = size;
        this.total = 0L;
        this.records = new ArrayList<>();
    }

    /**
     * 创建成功的分页结果。
     *
     * @param records 当前页数据列表
     * @param total   总记录数
     * @param current 当前页码
     * @param size    每页大小
     * @param <T>     数据类型
     * @return 分页对象
     */
    public static <T> Page<T> succeed(List<T> records, long total, long current, long size) {
        return new Page<>(records, total, current, size, new HashMap<>());
    }

    /**
     * 创建空分页结果。
     *
     * @param <T> 数据类型
     * @return 空分页对象
     */
    public static <T> Page<T> empty() {
        return Page.succeed(new ArrayList<>(), 0L, 0L, 0L);
    }

    /**
     * 通过<code>this.records.isEmpty()</code>、<code>this.records.iterator()</code>处理当前调用。
     *
     * @return 此操作产生的<code>Iterator&lt;T&gt;</code>结果
     */
    @Override
    public Iterator<T> iterator() {
        return Objects.nonNull(this.records) && !this.records.isEmpty() ? this.records.iterator() : Collections.emptyIterator();
    }

    /**
     * 对当前页记录提供拆分迭代器。
     *
     * @return 记录列表的拆分迭代器，未设置记录时为空迭代器
     */
    @Override
    public Spliterator<T> spliterator() {
        return Objects.nonNull(this.records) ? this.records.spliterator() : Spliterators.emptySpliterator();
    }

    /**
     * 对当前页记录按列表顺序执行给定操作。
     *
     * @param action 接收每条记录的操作
     */
    @Override
    public void forEach(Consumer<? super T> action) {
        if (Objects.nonNull(this.records)) {
            this.records.forEach(action);
        }
    }

    /**
     * 判断当前页是否有数据。
     *
     * @return true 表示当前页无数据
     */
    @JsonIgnore
    public boolean isEmpty() {
        return Objects.isNull(this.records) || this.records.isEmpty();
    }

    /**
     * 判断当前页是否包含指定元素。
     *
     * @param o 待检查元素
     * @return true 表示包含
     */
    public boolean contains(Object o) {
        return Objects.nonNull(o) && Objects.nonNull(this.records) && this.records.contains(o);
    }

    /**
     * 向当前页添加元素。
     *
     * @param t 待添加元素
     * @return true 表示添加成功
     */
    public boolean add(T t) {
        return Objects.nonNull(this.records) && this.records.add(t);
    }

    /**
     * 从当前页移除指定元素。
     *
     * @param o 待移除元素
     * @return true 表示移除成功
     */
    public boolean remove(Object o) {
        return Objects.nonNull(this.records) && this.records.remove(o);
    }

    /**
     * 判断当前页是否包含指定集合中的所有元素。
     *
     * @param c 待检查集合
     * @return 全部元素都在当前页时为 true
     */
    public boolean containsAll(Collection<?> c) {
        return Objects.nonNull(this.records) && this.records.containsAll(c);
    }

    /**
     * 向当前页添加指定集合中的所有元素。
     *
     * @param c 待添加集合
     * @return 当前页记录发生变化时为 true
     */
    public boolean addAll(Collection<? extends T> c) {
        return Objects.nonNull(this.records) && this.records.addAll(c);
    }

    /**
     * 从当前页移除指定集合中的所有元素。
     *
     * @param c 待移除集合
     * @return 当前页记录发生变化时为 true
     */
    public boolean removeAll(Collection<?> c) {
        return Objects.nonNull(this.records) && this.records.removeAll(c);
    }

    /**
     * 按条件移除当前页中的元素。
     *
     * @param filter 元素筛选条件
     * @return 当前页记录发生变化时为 true
     */
    public boolean removeIf(Predicate<? super T> filter) {
        return Objects.nonNull(this.records) && this.records.removeIf(filter);
    }

    /**
     * 仅保留当前页中包含在指定集合中的元素。
     *
     * @param c 要保留的元素集合
     * @return 当前页记录发生变化时为 true
     */
    public boolean retainAll(Collection<?> c) {
        return Objects.nonNull(this.records) && this.records.retainAll(c);
    }

    /**
     * 获取当前页数据的流。
     *
     * @return 当前页数据的流；记录为空时为空流
     */
    public Stream<T> stream() {
        return Objects.nonNull(this.records) ? this.records.stream() : Stream.empty();
    }

    /**
     * 对当前页各条记录执行回调，并返回当前页供链式调用。
     *
     * @param action 记录处理回调
     * @return 当前页对象
     */
    public Page<T> peek(Consumer<? super T> action) {
        if (Objects.nonNull(this.records)) {
            this.records.forEach(action);
        }
        return this;
    }

    /**
     * 按当前页顺序转换每条记录。新页保留分页信息和独立的扩展字段映射。
     *
     * @param mapper 单条记录的转换方法
     * @param <R>    转换后的记录类型
     * @return 转换后的新页
     */
    public <R> Page<R> convert(Function<? super T, ? extends R> mapper) {
        Objects.requireNonNull(mapper, "mapper");
        List<R> converted = new ArrayList<>(Objects.isNull(records) ? 0 : records.size());
        forEach(record -> converted.add(mapper.apply(record)));
        return withRecords(converted);
    }

    /**
     * 使用整页批量处理后的记录生成新页。沿用原总数、页码和页大小，浅复制扩展统计。
     *
     * @param replacement 当前页的新记录
     * @param <R>         新记录类型
     * @return 使用给定列表的新页
     */
    public <R> Page<R> withRecords(List<R> replacement) {
        return new Page<>(replacement, total, current, size,
                Objects.isNull(extras) ? new HashMap<>() : new LinkedHashMap<>(extras));
    }

    /**
     * 设置当前页记录。
     *
     * @param records 当前页记录
     * @return 当前页对象
     */
    public Page<T> setRecords(List<T> records) {
        this.records = records;
        return this;
    }

    /**
     * 设置总记录数。
     *
     * @param total 总记录数
     * @return 当前页对象
     */
    public Page<T> setTotal(long total) {
        this.total = total;
        return this;
    }

    /**
     * 设置每页大小。
     *
     * @param size 每页大小
     * @return 当前页对象
     */
    public Page<T> setSize(long size) {
        this.size = size;
        return this;
    }

    /**
     * 设置当前页码。
     *
     * @param current 当前页码
     * @return 当前页对象
     */
    public Page<T> setCurrent(long current) {
        this.current = current;
        return this;
    }

    /**
     * 获取扩展字段映射，首次访问时创建空映射。
     *
     * @return 可写的扩展字段映射
     */
    public Map<String, Object> extras() {
        if (Objects.isNull(extras)) {
            extras = new HashMap<>();
        }
        return extras;
    }
}
