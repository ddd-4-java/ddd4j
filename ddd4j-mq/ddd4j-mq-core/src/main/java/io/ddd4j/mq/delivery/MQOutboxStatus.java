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
package io.ddd4j.mq.delivery;

/**
 * Outbox 消息的可持久化生命周期状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum MQOutboxStatus {

    /**
     * 等待领取或下一次重试。
     */
    PENDING((short) 0),
    /**
     * 已被某个发布实例短期租约领取。
     */
    LEASED((short) 1),
    /**
     * 已由 broker 确认接收。
     */
    PUBLISHED((short) 2),
    /**
     * 重试次数耗尽，等待人工诊断或重放。
     */
    DEAD((short) 3);

    /**
     * 数据库保存的稳定投递状态码。
     */
    private final short code;

    /**
     * 为投递状态指定稳定的持久化编码。
     *
     * @param code 数据库存储使用的状态编码
     */
    MQOutboxStatus(short code) {
        this.code = code;
    }

    /**
     * 获取数据库存储使用的稳定状态编码。
     *
     * @return 数据库存储使用的稳定状态编码
     */
    public short code() {
        return code;
    }

    /**
     * 根据数据库编码恢复状态。
     *
     * @param code 数据库存储的状态编码
     * @return 对应的消息投递状态
     */
    public static MQOutboxStatus fromCode(short code) {
        switch (code) {
            case 0:
                return PENDING;
            case 1:
                return LEASED;
            case 2:
                return PUBLISHED;
            case 3:
                return DEAD;
            default:
                throw new IllegalArgumentException("Unknown outbox status code: " + code);
        }
    }
}
