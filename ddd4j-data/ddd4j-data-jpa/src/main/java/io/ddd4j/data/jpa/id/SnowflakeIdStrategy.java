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
package io.ddd4j.data.jpa.id;

import io.ddd4j.kit.lang.IdKit;

/**
 * 雪花 ID 生成策略（编程式入口）。
 *
 * <p>委托 ddd4j 标准工具 {@link IdKit}（基于 Hutool Snowflake 单例）生成分布式 ID，
 * 与 {@link SnowflakeIdGenerator} 及事件表其他适配器使用同一默认入口。
 * 主机地址末字节超出节点号范围时，沿用 Hutool 的默认节点选择。
 *
 * <h2>用法</h2>
 * <pre>
 *   // 编程式生成
 *   Long id = new SnowflakeIdStrategy().generate();
 *
 *   // 或通过 CDI 注入（配合 IdGeneratorProducer + 配置 ddd4j.quarkus.data.id-strategy=snowflake）
 *   {@literal @}Inject IdGenerationStrategy&lt;Long&gt; strategy;
 *   Long id = strategy.generate();
 * </pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @see IdKit#nextSnowflakeId()
 * @see SnowflakeIdGenerator
 * @since 3.3.x
 */
public class SnowflakeIdStrategy implements IdGenerationStrategy<Long> {

    /**
     * 为新持久化行分配雪花标识。
     *
     * @return 当前持久化行的雪花标识
     */
    @Override
    public Long generate() {
        return IdKit.nextSnowflakeId();
    }
}
