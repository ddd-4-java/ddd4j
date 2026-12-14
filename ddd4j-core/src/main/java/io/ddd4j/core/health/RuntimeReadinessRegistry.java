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
package io.ddd4j.core.health;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Core 提供的应用 ReadinessContributor 无框架注册与查询入口。
 *
 * <p>此类不注册 HTTP 端点，也不感知数据库、缓存或消息客户端。具体 Runtime 可以从其容器收集
 * Contributor，或由应用在构建 Runtime 时显式传入。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class RuntimeReadinessRegistry {

    /**
     * 参与运行时就绪状态检查的组件。
     */
    private final List<ReadinessContributor> contributors = new CopyOnWriteArrayList<>();

    /**
     * 创建运行时就绪检查注册表。
     */
    public RuntimeReadinessRegistry() {
        this(List.of());
    }

    /**
     * 使用现有贡献者创建运行时就绪检查注册表。
     *
     * @param contributors 初始就绪检查贡献者
     */
    public RuntimeReadinessRegistry(Collection<? extends ReadinessContributor> contributors) {
        registerAll(contributors);
    }

    /**
     * 注册一个依赖就绪检查器。
     *
     * @param contributor 应用定义的检查器
     * @return 当前注册表，便于组合装配
     */
    public RuntimeReadinessRegistry register(ReadinessContributor contributor) {
        contributors.add(Objects.requireNonNull(contributor, "contributor must not be null"));
        return this;
    }

    /**
     * 注册一组依赖就绪检查器，忽略集合中的空元素。
     *
     * @param contributors 应用定义的检查器集合
     * @return 当前注册表，便于组合装配
     */
    public RuntimeReadinessRegistry registerAll(Collection<? extends ReadinessContributor> contributors) {
        if (Objects.nonNull(contributors)) {
            contributors.stream().filter(Objects::nonNull).forEach(this::register);
        }
        return this;
    }

    /**
     * 取消注册检查器。
     *
     * @param contributor 已注册的检查器
     * @return 是否确实移除了该检查器
     */
    public boolean unregister(ReadinessContributor contributor) {
        return contributors.remove(contributor);
    }

    /**
     * 执行当前注册的检查器并汇总为就绪报告。
     *
     * @return 当前应用是否可以接收流量的报告
     */
    public ReadinessReport readiness() {
        return ReadinessReport.check(contributors);
    }

    /**
     * 返回当前检查器的不可变快照，用于 Runtime 自身健康机制的后续适配。
     *
     * @return 已注册检查器快照
     */
    public List<ReadinessContributor> contributors() {
        return List.copyOf(contributors);
    }
}
