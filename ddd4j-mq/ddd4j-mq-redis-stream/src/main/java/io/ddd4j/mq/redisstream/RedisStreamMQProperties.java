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
package io.ddd4j.mq.redisstream;

import io.ddd4j.mq.MQProperties;
import io.ddd4j.mq.redisstream.jedis.JedisRedisStreamOperations;
import io.ddd4j.mq.redisstream.lettuce.LettuceRedisStreamOperations;
import io.ddd4j.mq.redisstream.redisson.RedissonRedisStreamOperations;
import lombok.Data;
import lombok.EqualsAndHashCode;
import redis.clients.jedis.RedisClient;
import redis.clients.jedis.UnifiedJedis;

import java.util.Objects;

/**
 * Redis Stream adapter configuration.
 *
 * <p>{@link RedisStreamMQProperties} extends {@link MQProperties} —— 复用通用字段（namespace / defaultTopic /
 * autoAck / persist / retries / username / password / database 等），仅声明 Redis Stream 专属字段。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RedisStreamMQProperties extends MQProperties {

    /**
     * Redis 连接 URL（例：{@code redis://localhost:6379} 或 {@code redis://:pwd@host:6379/0}）。
     */
    private String url = "redis://localhost:6379";
    /**
     * 消费者名称
     */
    private String consumerName = "ddd4j";
    /**
     * 单次 XREADGROUP 拉取条数
     */
    private int count = 10;
    /**
     * XREADGROUP 阻塞毫秒数
     */
    private int blockMillis = 1000;
    /**
     * 是否自动创建消费组
     */
    private boolean autoCreateGroup = true;
    /**
     * 是否自动启动消费者
     */
    private boolean autoStartConsumers = true;
    /**
     * 是否启用 Redis 6.2+ XAUTOCLAIM 接管其他消费者遗留的 PEL。
     */
    private boolean autoClaimEnabled = false;
    /**
     * 接管前的最短空闲时间，默认 30 秒。
     */
    private long claimMinIdleMillis = 30_000L;
    /**
     * Redis 客户端后端类型
     */
    private RedisStreamClientType clientType = RedisStreamClientType.JEDIS;

    /**
     * 基于 {@link #url} 创建 Jedis（UnifiedJedis 形态）。
     *
     * @return Jedis 客户端
     */
    public UnifiedJedis newJedis() {
        return RedisClient.create(url);
    }

    /**
     * 基于 {@link #clientType} 创建对应后端的 Stream 操作适配。
     *
     * @return Stream 操作适配器
     */
    public RedisStreamOperations newOperations() {
        switch (clientType) {
            case JEDIS:
                return new JedisRedisStreamOperations(newJedis());
            case REDISSON:
                return new RedissonRedisStreamOperations(url);
            case LETTUCE:
            default:
                return new LettuceRedisStreamOperations(url);
        }
    }

    /**
     * 设置接管前的最短空闲时间。
     *
     * @param claimMinIdleMillis 空闲时间，不能为负数
     */
    public void setClaimMinIdleMillis(long claimMinIdleMillis) {
        if (claimMinIdleMillis < 0) {
            throw new IllegalArgumentException("claimMinIdleMillis must not be negative");
        }
        this.claimMinIdleMillis = claimMinIdleMillis;
    }

    /**
     * 设置客户端类型（null 兜底为 JEDIS）。
     *
     * @param clientType 客户端后端类型
     */
    public void setClientType(RedisStreamClientType clientType) {
        this.clientType = Objects.isNull(clientType) ? RedisStreamClientType.JEDIS : clientType;
    }
}
