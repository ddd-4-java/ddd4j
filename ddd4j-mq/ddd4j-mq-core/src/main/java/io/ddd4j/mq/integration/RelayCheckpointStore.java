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
package io.ddd4j.mq.integration;

/**
 * 集成事件 Relay 的全局 position checkpoint 持久化端口。
 *
 * <p>保存值为“下一个待读 position”（已处理水位的开区间上界）：{@link #load()} 返回 0 表示尚未处理任何事件，
 * Relay 只会在领域事件得到 Broker ACK 或被判定无匹配集成事件之后调用 {@link #save(long)} 推进。
 *
 * <p>实现必须把值持久化到进程外存储；多实例并发运行同一 Relay 的互斥或条件写不在本端口承诺内，
 * 需要由实现或部署方通过租约等方式保证同一时刻只有一个活跃实例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface RelayCheckpointStore {

    /**
     * 读取下一个待读的全局 position。
     *
     * @return 尚未处理的起始 position，无记录时返回 0
     */
    long load();

    /**
     * 保存已处理水位，即下一个待读的全局 position。
     *
     * @param nextPosition 已确认或已跳过事件的 position 加一
     */
    void save(long nextPosition);
}
