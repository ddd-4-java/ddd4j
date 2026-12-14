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
package io.ddd4j.guice.repository;

import io.ddd4j.core.cqrs.readmodel.ProjectionPosition;
import io.ddd4j.core.cqrs.readmodel.ProjectionPositionRepository;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Guice 环境默认的内存版投影位置仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GuiceInMemoryProjectionPositionRepository implements ProjectionPositionRepository {

    /**
     * 投影位置内存存储
     */
    private final ConcurrentMap<String, ProjectionPosition> store = new ConcurrentHashMap<>();

    /**
     * 查询指定事件流的投影检查点。
     *
     * <p>此实现调用 <code>Optional.ofNullable(store.get(streamId))</code>。</p>
     *
     * @param streamId 投影流 ID
     * @return 与给定流标识对应的投影检查点
     */
    @Override
    public Optional<ProjectionPosition> findByStreamId(String streamId) {
        return Optional.ofNullable(store.get(streamId));
    }

    /**
     * 查询存储中符合条件的记录。
     *
     * <p>此实现调用 <code>Collections.unmodifiableList(new ArrayList&lt;&gt;(store.values()))</code>。</p>
     *
     * @return 满足条件的结果列表
     */
    @Override
    public List<ProjectionPosition> findAll() {
        return Collections.unmodifiableList(new ArrayList<>(store.values()));
    }

    /**
     * 在持久化存储中写入指定事件流的投影检查点。
     *
     * <p>此实现调用 <code>store.put(position.getStreamId(), position)</code>。</p>
     *
     * @param position 投影位置
     * @return 实际返回<code>position</code>
     */
    @Override
    public ProjectionPosition save(ProjectionPosition position) {
        store.put(position.getStreamId(), position);
        return position;
    }

    /**
     * 删除指定事件流的投影检查点。
     *
     * <p>此实现调用 <code>store.remove(streamId)</code>。</p>
     *
     * @param streamId 投影流 ID
     */
    @Override
    public void deleteByStreamId(String streamId) {
        store.remove(streamId);
    }

    /**
     * 将指定流的投影检查点重置为零。
     *
     * <p>此实现调用 <code>store.get(streamId)</code>。</p>
     *
     * @param streamId 投影流 ID
     */
    @Override
    public void resetToZero(String streamId) {
        ProjectionPosition old = store.get(streamId);
        if (Objects.nonNull(old)) {
            store.put(streamId, old.withNextEventNumber(0L));
        }
    }

    /**
     * 获取内存中的投影位置数。
     *
     * @return 位置数
     */
    public int size() {
        return store.size();
    }

    /**
     * 清空内存中的投影位置。
     */
    public void clear() {
        store.clear();
    }

    /**
     * 获取当前投影位置快照。
     *
     * @return 只读位置快照
     */
    public Map<String, ProjectionPosition> snapshot() {
        return Collections.unmodifiableMap(new HashMap<>(store));
    }
}
