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
 * 集成事件 Relay 单批处理结果，用于观测读取、发布、跳过与 checkpoint 推进情况。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class RelayBatchResult {

    /**
     * 本批从事件源读取的领域事件数量。
     */
    private final int readCount;
    /**
     * 本批获得 Broker ACK 并发布的集成事件数量。
     */
    private final int publishedCount;
    /**
     * 本批无匹配集成事件而跳过发布的领域事件数量。
     */
    private final int skippedCount;
    /**
     * 本批处理后保存的下一个待读 position。
     */
    private final long nextPosition;

    /**
     * 构造单批处理结果。
     *
     * @param readCount      读取的领域事件数量
     * @param publishedCount 获得 Broker ACK 的集成事件数量
     * @param skippedCount   无匹配跳过的领域事件数量
     * @param nextPosition   处理后的下一个待读 position
     */
    public RelayBatchResult(int readCount, int publishedCount, int skippedCount, long nextPosition) {
        this.readCount = readCount;
        this.publishedCount = publishedCount;
        this.skippedCount = skippedCount;
        this.nextPosition = nextPosition;
    }

    /**
     * 读取的领域事件数量。
     *
     * @return 本批读取数量
     */
    public int readCount() {
        return readCount;
    }

    /**
     * 获得 Broker ACK 并发布的集成事件数量。
     *
     * @return 本批发布数量
     */
    public int publishedCount() {
        return publishedCount;
    }

    /**
     * 无匹配集成事件而跳过的领域事件数量。
     *
     * @return 本批跳过数量
     */
    public int skippedCount() {
        return skippedCount;
    }

    /**
     * 处理后的下一个待读 position。
     *
     * @return 已保存或待保存的 checkpoint 值
     */
    public long nextPosition() {
        return nextPosition;
    }

    /**
     * 生成包含各计数与位置的调试描述。
     *
     * @return 结果摘要字符串
     */
    @Override
    public String toString() {
        return "RelayBatchResult[readCount=" + readCount + ", publishedCount=" + publishedCount
                + ", skippedCount=" + skippedCount + ", nextPosition=" + nextPosition + "]";
    }
}
