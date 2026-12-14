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
package io.ddd4j.data.mq.store.r2dbc.relay;

import reactor.core.publisher.Mono;

/**
 * 响应式 Relay 的进程外 checkpoint 端口，保存值为下一个待读全局 position。
 *
 * <p>同一 Relay 的多实例互斥或条件写由实现保证，本端口不单独提供分布式锁。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ReactiveRelayCheckpointStore {

    /**
     * 读取下一个待读位置，无记录时为 0。
     *
     * @return 持久化位置的响应式结果
     */
    Mono<Long> load();

    /**
     * 保存已确认或已跳过事件之后的位置。
     *
     * @param nextPosition 下一个待读位置
     * @return 持久化完成信号
     */
    Mono<Void> save(long nextPosition);
}
