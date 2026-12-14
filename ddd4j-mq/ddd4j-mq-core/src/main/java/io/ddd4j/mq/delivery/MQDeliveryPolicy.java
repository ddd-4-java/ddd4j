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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 可靠消息的租约和退避策略。
 *
 * <p>默认值采用 60 秒租约、12 次最多尝试，以及 1 秒到 5 分钟的指数退避。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MQDeliveryPolicy {

    /**
     * 默认投递任务租约时长。
     */
    private static final Duration DEFAULT_LEASE_DURATION = Duration.ofSeconds(60);
    /**
     * 首次失败后等待重试的默认时长。
     */
    private static final Duration DEFAULT_INITIAL_BACKOFF = Duration.ofSeconds(1);
    /**
     * 重试退避时间默认上限。
     */
    private static final Duration DEFAULT_MAX_BACKOFF = Duration.ofMinutes(5);
    /**
     * 默认允许尝试投递的最大次数。
     */
    private static final int DEFAULT_MAX_ATTEMPTS = 12;
    /**
     * 默认重试抖动比例。
     */
    private static final double DEFAULT_JITTER_FACTOR = 0.20D;

    /**
     * 认领投递记录时授予的独占租约时长。
     */
    private final Duration leaseDuration;
    /**
     * 投递最多允许执行的次数。
     */
    private final int maxAttempts;
    /**
     * 计算重试退避时使用的基础时长。
     */
    private final Duration initialBackoff;
    /**
     * 单次重试退避的时长上限。
     */
    private final Duration maxBackoff;
    /**
     * 在基础退避时间上应用的抖动系数。
     */
    private final double jitterFactor;

    /**
     * 可靠消息的租约和退避策略。
     *
     * <p>默认值采用 60 秒租约、12 次最多尝试，以及 1 秒到 5 分钟的指数退避。
     *
     * @param leaseDuration  参数 leaseDuration
     * @param maxAttempts    整型数值
     * @param initialBackoff 参数 initialBackoff
     * @param maxBackoff     最大相关参数
     * @param jitterFactor   双精度数值
     */

    @JsonCreator
    public MQDeliveryPolicy(@JsonProperty("leaseDuration") Duration leaseDuration,
                            @JsonProperty("maxAttempts") int maxAttempts,
                            @JsonProperty("initialBackoff") Duration initialBackoff,
                            @JsonProperty("maxBackoff") Duration maxBackoff,
                            @JsonProperty("jitterFactor") double jitterFactor) {
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        Objects.requireNonNull(initialBackoff, "initialBackoff must not be null");
        Objects.requireNonNull(maxBackoff, "maxBackoff must not be null");
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be greater than zero");
        }
        if (initialBackoff.isZero() || initialBackoff.isNegative()) {
            throw new IllegalArgumentException("initialBackoff must be positive");
        }
        if (maxBackoff.compareTo(initialBackoff) < 0) {
            throw new IllegalArgumentException("maxBackoff must not be less than initialBackoff");
        }
        if (Double.isNaN(jitterFactor) || jitterFactor < 0.0D || jitterFactor > 1.0D) {
            throw new IllegalArgumentException("jitterFactor must be between zero and one");
        }
        this.leaseDuration = leaseDuration;
        this.maxAttempts = maxAttempts;
        this.initialBackoff = initialBackoff;
        this.maxBackoff = maxBackoff;
        this.jitterFactor = jitterFactor;
    }

    /**
     * 返回生产环境默认投递策略。
     *
     * @return 默认策略
     */
    public static MQDeliveryPolicy productionDefault() {
        return new MQDeliveryPolicy(DEFAULT_LEASE_DURATION, DEFAULT_MAX_ATTEMPTS,
                DEFAULT_INITIAL_BACKOFF, DEFAULT_MAX_BACKOFF, DEFAULT_JITTER_FACTOR);
    }

    /**
     * 获取投递租约时长。
     *
     * @return 投递租约时长
     */
    @JsonProperty("leaseDuration")
    public Duration leaseDuration() {
        return leaseDuration;
    }

    /**
     * 获取最多投递尝试次数。
     *
     * @return 最多投递尝试次数
     */
    @JsonProperty("maxAttempts")
    public int maxAttempts() {
        return maxAttempts;
    }

    /**
     * 获取初始退避时长。
     *
     * @return 初始退避时长
     */
    @JsonProperty("initialBackoff")
    public Duration initialBackoff() {
        return initialBackoff;
    }

    /**
     * 获取最大退避时长。
     *
     * @return 最大退避时长
     */
    @JsonProperty("maxBackoff")
    public Duration maxBackoff() {
        return maxBackoff;
    }

    /**
     * 获取退避抖动系数。
     *
     * @return 退避抖动系数
     */
    @JsonProperty("jitterFactor")
    public double jitterFactor() {
        return jitterFactor;
    }

    /**
     * 根据<code>jitterFactor</code>、<code>maxAttempts</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof MQDeliveryPolicy)) {
            return false;
        }
        MQDeliveryPolicy that = (MQDeliveryPolicy) o;
        return maxAttempts == that.maxAttempts
                && Double.compare(that.jitterFactor, jitterFactor) == 0
                && leaseDuration.equals(that.leaseDuration)
                && initialBackoff.equals(that.initialBackoff)
                && maxBackoff.equals(that.maxBackoff);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        int result = leaseDuration.hashCode();
        result = 31 * result + maxAttempts;
        result = 31 * result + initialBackoff.hashCode();
        result = 31 * result + maxBackoff.hashCode();
        result = 31 * result + Double.valueOf(jitterFactor).hashCode();
        return result;
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>leaseDuration</code>、<code>maxAttempts</code>、<code>initialBackoff</code>、<code>maxBackoff</code>、<code>jitterFactor</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "MQDeliveryPolicy[leaseDuration=" + leaseDuration + ", maxAttempts=" + maxAttempts
                + ", initialBackoff=" + initialBackoff + ", maxBackoff=" + maxBackoff
                + ", jitterFactor=" + jitterFactor + ']';
    }

    /**
     * 计算某次失败后的下一次可投递时间。
     *
     * @param attempts           已完成的发送尝试次数，从 1 开始
     * @param failedAt           失败发生时间
     * @param randomUnitInterval [0, 1] 的随机值，由调用方提供以保持测试可重复
     * @return 带抖动的下一次可投递时间
     */
    public Instant nextAvailableAt(int attempts, Instant failedAt, double randomUnitInterval) {
        Objects.requireNonNull(failedAt, "failedAt must not be null");
        if (attempts < 1) {
            throw new IllegalArgumentException("attempts must be greater than zero");
        }
        if (Double.isNaN(randomUnitInterval) || randomUnitInterval < 0.0D || randomUnitInterval > 1.0D) {
            throw new IllegalArgumentException("randomUnitInterval must be between zero and one");
        }
        long baseMillis = exponentialBackoffMillis(attempts);
        double jitter = 1.0D + ((randomUnitInterval * 2.0D - 1.0D) * jitterFactor);
        return failedAt.plusMillis(Math.round(baseMillis * jitter));
    }

    /**
     * 判断某条消息是否应进入死信状态。
     *
     * @param attempts 已完成的发送尝试次数
     * @return 是否耗尽重试次数
     */
    public boolean exhausted(int attempts) {
        return attempts >= maxAttempts;
    }

    /**
     * 按发送次数计算指数退避，并将结果限制在配置上限内。
     *
     * @param attempts 当前累计发送次数
     * @return 退避时间，单位为毫秒
     */
    private long exponentialBackoffMillis(int attempts) {
        long maxMillis = maxBackoff.toMillis();
        long initialMillis = initialBackoff.toMillis();
        int exponent = Math.min(attempts - 1, 62);
        long multiplier = 1L << exponent;
        if (initialMillis > maxMillis / multiplier) {
            return maxMillis;
        }
        return Math.min(initialMillis * multiplier, maxMillis);
    }

    /**
     * 获取投递租约时长。
     *
     * @return 投递租约时长
     */
    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    /**
     * 获取最多投递尝试次数。
     *
     * @return 最多投递尝试次数
     */
    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * 获取初始退避时长。
     *
     * @return 初始退避时长
     */
    public Duration getInitialBackoff() {
        return initialBackoff;
    }

    /**
     * 获取最大退避时长。
     *
     * @return 最大退避时长
     */
    public Duration getMaxBackoff() {
        return maxBackoff;
    }

    /**
     * 获取退避抖动系数。
     *
     * @return 退避抖动系数
     */
    public double getJitterFactor() {
        return jitterFactor;
    }
}
