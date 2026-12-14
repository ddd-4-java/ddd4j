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
package io.ddd4j.runtime.testkit;

import io.ddd4j.core.health.ReadinessReport;

import java.util.Map;

/**
 * 各运行时适配器用于共享生命周期测试的最小控制面。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface RuntimeContract extends AutoCloseable {

    /**
     * 启动运行时。
     */
    void start();

    /**
     * 获取运行时注册的服务键与接口类型。
     *
     * @return 运行时注册的服务键与接口类型
     */
    Map<String, Class<?>> services();

    /**
     * 获取当前就绪状态。
     *
     * @return 当前就绪状态
     */
    ReadinessReport readiness();

    /**
     * 结束当前组件持有的资源。
     */
    @Override
    void close();
}
