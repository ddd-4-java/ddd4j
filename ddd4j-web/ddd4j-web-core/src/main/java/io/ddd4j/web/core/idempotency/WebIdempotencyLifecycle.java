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
package io.ddd4j.web.core.idempotency;

import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.web.core.context.WebRequestContext;
import io.ddd4j.web.core.error.DefaultWebExceptionTranslator;
import io.ddd4j.web.core.error.WebStatusException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;

/**
 * 将 HTTP 幂等键映射到框架无关的幂等状态机。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class WebIdempotencyLifecycle {

    /**
     * 默认幂等租约 TTL（5 分钟）。
     */
    public static final Duration DEFAULT_TTL = Duration.ofMinutes(5);

    /**
     * 获取、完成及释放幂等租约的组件。
     */
    private final IdempotencyGuard guard;
    /**
     * 幂等记录保留的时长。
     */
    private final Duration ttl;

    /**
     * 当前应用声明的业务幂等入口，在创建生命周期时装载一次。
     */
    private final List<ApplicationIdempotencyPolicy> applicationPolicies = new ArrayList<>();

    /**
     * 使用默认 TTL 构造生命周期。
     *
     * @param guard 幂等守卫，不可为 {@code null}
     */
    public WebIdempotencyLifecycle(IdempotencyGuard guard) {
        this(guard, DEFAULT_TTL);
    }

    /**
     * 使用指定 TTL 构造生命周期。
     *
     * @param guard 幂等守卫，不可为 {@code null}
     * @param ttl   租约存活时长，必须为正数
     * @throws IllegalArgumentException TTL 为零或负数时抛出
     */
    public WebIdempotencyLifecycle(IdempotencyGuard guard, Duration ttl) {
        this(guard, ttl, Collections.emptyList());
    }

    /**
     * 在宿主容器提供的策略之后继续使用 SPI 策略，命中任一策略时由业务事务处理请求重放。
     *
     * @param guard 幂等守卫
     * @param ttl 租约存活时长，必须为正数
     * @param policies 按优先级排序的业务策略，构造时复制
     */
    public WebIdempotencyLifecycle(IdempotencyGuard guard, Duration ttl,
                                   List<? extends ApplicationIdempotencyPolicy> policies) {
        this.guard = Objects.requireNonNull(guard, "guard must not be null");
        this.ttl = Objects.requireNonNull(ttl, "ttl must not be null");
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive");
        }
        for (ApplicationIdempotencyPolicy policy : Objects.requireNonNull(policies, "policies must not be null")) {
            applicationPolicies.add(Objects.requireNonNull(policy, "policy must not be null"));
        }
        ServiceLoader.load(ApplicationIdempotencyPolicy.class).forEach(applicationPolicies::add);
    }

    /**
     * 以幂等键申请租约并开启一次幂等作用域。
     *
     * <p>幂等键为空白时视为非幂等请求，直接返回 {@link Optional#empty()}；
     * 租约被占用（重复请求）时抛出 409 冲突异常。
     *
     * <p>匹配 {@link ApplicationIdempotencyPolicy} 的请求由业务事务处理重试，直接返回空作用域。
     *
     * @param context        Web 请求上下文
     * @param idempotencyKey 客户端提供的幂等键
     * @return 开启的作用域；幂等键为空白时为空
     * @throws WebStatusException 重复的幂等请求时抛出
     */
    public Optional<Scope> open(WebRequestContext context, String idempotencyKey) {
        if (StrKit.isBlank(idempotencyKey)) {
            return Optional.empty();
        }
        WebRequestContext requestContext = Objects.requireNonNull(context, "context must not be null");
        for (ApplicationIdempotencyPolicy policy : applicationPolicies) {
            if (policy.handles(requestContext)) {
                return Optional.empty();
            }
        }
        String storageKey = storageKey(requestContext, idempotencyKey.trim());
        Optional<IdempotencyLease> lease = guard.acquireLease(storageKey, ttl);
        if (!lease.isPresent()) {
            throw new WebStatusException(DefaultWebExceptionTranslator.CONFLICT,
                    "Duplicate idempotent request");
        }
        return Optional.of(new Scope(guard, lease.get()));
    }

    /**
     * 从请求范围与客户端幂等键构造存储键。
     *
     * @param context        当前框架调用所携带的请求上下文
     * @param idempotencyKey 由客户端传入的幂等键头值
     * @return 用于隔离不同请求范围的幂等记录键
     */
    private String storageKey(WebRequestContext context, String idempotencyKey) {
        return value(context.tenantId()) + ':' + value(context.method()) + ':' + value(context.path()) + ':'
                + idempotencyKey;
    }

    /**
     * 将可选请求字段归一为存储键使用的值。
     *
     * @param value 当前待写入或解析的值
     * @return 归一化的字符串
     */
    private String value(String value) {
        return StrKit.isBlank(value) ? "_" : value;
    }

    /**
     * 幂等作用域：持有租约并保证 {@link #close()} 前完成或释放。
     *
     * <p>请求成功时调用 {@link #complete()} 落库完成；失败时由 {@link #close()}
     * 释放租约，让后续重试可以重新执行。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Scope implements AutoCloseable {

        /**
         * 获取、完成及释放幂等租约的组件。
         */
        private final IdempotencyGuard guard;
        /**
         * 当前请求持有的幂等租约。
         */
        private final IdempotencyLease lease;
        /**
         * 当前幂等作用域是否已经提交成功状态。
         */
        private boolean completed;
        /**
         * 当前实例是否已关闭。
         */
        private boolean closed;

        /**
         * 记住所获得的幂等租约及其释放入口。
         *
         * @param guard 负责管理当前请求幂等状态的组件
         * @param lease 当前请求已经获得的保护租约
         */
        private Scope(IdempotencyGuard guard, IdempotencyLease lease) {
            this.guard = guard;
            this.lease = lease;
        }

        /**
         * 标记本次幂等请求执行完成（幂等落库）。
         *
         * <p>作用域已关闭或已完成时为空操作。
         */
        public synchronized void complete() {
            if (closed || completed) {
                return;
            }
            guard.complete(lease);
            completed = true;
        }

        /**
         * 关闭作用域：未完成时释放租约，允许后续重试重新执行。
         *
         * <p>重复关闭为空操作，由 {@link AutoCloseable} 契约保证不抛出异常。
         */
        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            if (!completed) {
                guard.release(lease);
            }
            closed = true;
        }
    }
}
