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
package io.ddd4j.core.cache;

import java.util.Objects;

import java.util.function.Consumer;

/**
 * 缓存配置（纯 Java 值对象，零框架依赖）。
 *
 * <p>描述缓存的各项参数，由 {@link CacheManager} 在创建缓存时使用。
 * 使用 Builder 模式构建：
 * <pre>{@code
 *   CacheConfig config = CacheConfig.builder()
 *       .maximumSize(10000)
 *       .expireAfterWriteSeconds(300)
 *       .expireAfterAccessSeconds(600)
 *       .refreshAfterWriteSeconds(60)
 *       .cacheType(CacheType.BOTH)
 *       .recordStats(true)
 *       .build();
 *   Cache<String, User> cache = cacheManager.getOrCreateCache("user", config);
 * }</pre>
 *
 * <p>各实现层（ddd4j-cache-core 的 JetCacheAdapter、CaffeineCache 等）
 * 将本配置转换为其底层引擎的具体配置。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CacheConfig {

    /**
     * 默认最大容量
     */
    public static final long DEFAULT_MAXIMUM_SIZE = 1000L;

    /**
     * 缓存名称（业务标识）
     */
    private final String name;
    /**
     * 最大容量
     */
    private final long maximumSize;
    /**
     * 写后过期时间（秒），0 表示不过期
     */
    private final long expireAfterWriteSeconds;
    /**
     * 访问后过期时间（秒），0 表示不过期
     */
    private final long expireAfterAccessSeconds;
    /**
     * 写后刷新时间（秒），0 表示不自动刷新
     */
    private final long refreshAfterWriteSeconds;
    /**
     * 初始容量
     */
    private final int initialCapacity;
    /**
     * 是否记录统计信息
     */
    private final boolean recordStats;
    /**
     * 缓存类型
     */
    private final CacheType cacheType;
    /**
     * 本地缓存限制（多级缓存时本地缓存的最大条目数）
     */
    private final int localLimit;
    /**
     * 是否同步本地缓存（多级缓存时远程变更后是否广播同步本地）
     */
    private final boolean syncLocal;
    /**
     * 移除监听器（键级回调）
     */
    private final transient Consumer<String> removalListener;

    /**
     * 用给定值初始化 <code>CacheConfig</code> 实例。
     *
     * @param builder 移除监听器（键级回调）
     */
    private CacheConfig(Builder builder) {
        this.name = builder.name;
        this.maximumSize = builder.maximumSize;
        this.expireAfterWriteSeconds = builder.expireAfterWriteSeconds;
        this.expireAfterAccessSeconds = builder.expireAfterAccessSeconds;
        this.refreshAfterWriteSeconds = builder.refreshAfterWriteSeconds;
        this.initialCapacity = builder.initialCapacity;
        this.recordStats = builder.recordStats;
        this.cacheType = builder.cacheType;
        this.localLimit = builder.localLimit;
        this.syncLocal = builder.syncLocal;
        this.removalListener = builder.removalListener;
    }

    /**
     * 创建 Builder。
     *
     * @param name 缓存名称（业务标识，不可为空）
     * @return Builder 实例
     */
    public static Builder builder(String name) {
        return new Builder(name);
    }

    /**
     * 创建 Builder（从已有配置复制）。
     *
     * @param source 源配置
     * @return Builder 实例
     */
    public static Builder builder(CacheConfig source) {
        return new Builder(source);
    }

    // ==================== Getters ====================

    /**
     * 获取缓存名称。
     *
     * @return 缓存名称
     */
    public String getName() {
        return name;
    }

    /**
     * 获取最大容量。
     *
     * @return 最大容量
     */
    public long getMaximumSize() {
        return maximumSize;
    }

    /**
     * 获取写后过期秒数。
     *
     * @return 写后过期秒数
     */
    public long getExpireAfterWriteSeconds() {
        return expireAfterWriteSeconds;
    }

    /**
     * 获取访问后过期秒数。
     *
     * @return 访问后过期秒数
     */
    public long getExpireAfterAccessSeconds() {
        return expireAfterAccessSeconds;
    }

    /**
     * 获取写后刷新秒数。
     *
     * @return 写后刷新秒数
     */
    public long getRefreshAfterWriteSeconds() {
        return refreshAfterWriteSeconds;
    }

    /**
     * 获取初始容量。
     *
     * @return 初始容量
     */
    public int getInitialCapacity() {
        return initialCapacity;
    }

    /**
     * 获取是否记录统计信息。
     *
     * @return 是否记录统计信息
     */
    public boolean isRecordStats() {
        return recordStats;
    }

    /**
     * 获取缓存类型。
     *
     * @return 缓存类型
     */
    public CacheType getCacheType() {
        return cacheType;
    }

    /**
     * 获取本地缓存最大条目数。
     *
     * @return 本地缓存最大条目数
     */
    public int getLocalLimit() {
        return localLimit;
    }

    /**
     * 获取是否同步本地缓存。
     *
     * @return 是否同步本地缓存
     */
    public boolean isSyncLocal() {
        return syncLocal;
    }

    /**
     * 获取移除监听器。
     *
     * @return 移除监听器
     */
    public Consumer<String> getRemovalListener() {
        return removalListener;
    }

    // ==================== Builder ====================

    /**
     * 缓存配置构建器。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Builder {

        /**
         * 构建后用于注册缓存的名称。
         */
        private final String name;
        /**
         * 缓存允许保留的最大条目数。
         */
        private long maximumSize = DEFAULT_MAXIMUM_SIZE;
        /**
         * 自最后一次写入起的过期秒数。
         */
        private long expireAfterWriteSeconds = 0L;
        /**
         * 自最后一次访问起的过期秒数。
         */
        private long expireAfterAccessSeconds = 0L;
        /**
         * 自写入起允许自动刷新缓存值的秒数。
         */
        private long refreshAfterWriteSeconds = 0L;
        /**
         * 缓存构建后预留的初始条目容量。
         */
        private int initialCapacity = 0;
        /**
         * 是否启用命中、加载等缓存统计。
         */
        private boolean recordStats = false;
        /**
         * 由缓存管理器选择的缓存实现类型。
         */
        private CacheType cacheType = CacheType.LOCAL;
        /**
         * 多级缓存的本地层允许保留的最大条目数。
         */
        private int localLimit = 100;
        /**
         * 是否将远端更新同步到本地缓存。
         */
        private boolean syncLocal = false;
        /**
         * 条目从缓存中移除后接收通知的监听器。
         */
        private Consumer<String> removalListener = null;

        /**
         * 构造器（指定缓存名称）。
         *
         * @param name 缓存名称（业务标识）
         */
        public Builder(String name) {
            if (Objects.isNull(name) || io.ddd4j.kit.lang.StrKit.isEmpty(name)) {
                throw new IllegalArgumentException("缓存名称不能为空");
            }
            this.name = name;
        }

        /**
         * 构造器（从已有配置复制）。
         *
         * @param source 源配置
         */
        public Builder(CacheConfig source) {
            this.name = source.name;
            this.maximumSize = source.maximumSize;
            this.expireAfterWriteSeconds = source.expireAfterWriteSeconds;
            this.expireAfterAccessSeconds = source.expireAfterAccessSeconds;
            this.refreshAfterWriteSeconds = source.refreshAfterWriteSeconds;
            this.initialCapacity = source.initialCapacity;
            this.recordStats = source.recordStats;
            this.cacheType = source.cacheType;
            this.localLimit = source.localLimit;
            this.syncLocal = source.syncLocal;
            this.removalListener = source.removalListener;
        }

        /**
         * 设置最大容量。
         *
         * @param maximumSize 最大条目数
         * @return 当前构建器，供链式配置
         */
        public Builder maximumSize(long maximumSize) {
            this.maximumSize = maximumSize;
            return this;
        }

        /**
         * 设置写后过期时间（秒）。
         *
         * @param seconds 时长，单位为秒；0 表示禁用相应过期或刷新
         * @return 当前构建器，供链式配置
         */
        public Builder expireAfterWriteSeconds(long seconds) {
            this.expireAfterWriteSeconds = seconds;
            return this;
        }

        /**
         * 设置访问后过期时间（秒）。
         *
         * @param seconds 时长，单位为秒；0 表示禁用相应过期或刷新
         * @return 当前构建器，供链式配置
         */
        public Builder expireAfterAccessSeconds(long seconds) {
            this.expireAfterAccessSeconds = seconds;
            return this;
        }

        /**
         * 设置写后刷新时间（秒）。
         *
         * @param seconds 时长，单位为秒；0 表示禁用相应过期或刷新
         * @return 当前构建器，供链式配置
         */
        public Builder refreshAfterWriteSeconds(long seconds) {
            this.refreshAfterWriteSeconds = seconds;
            return this;
        }

        /**
         * 设置初始容量。
         *
         * @param initialCapacity 初始容量
         * @return 当前构建器，供链式配置
         */
        public Builder initialCapacity(int initialCapacity) {
            this.initialCapacity = initialCapacity;
            return this;
        }

        /**
         * 设置是否记录统计信息。
         *
         * @param recordStats 是否记录统计信息
         * @return 当前构建器，供链式配置
         */
        public Builder recordStats(boolean recordStats) {
            this.recordStats = recordStats;
            return this;
        }

        /**
         * 设置缓存类型。
         *
         * @param cacheType 缓存类型
         * @return 当前构建器，供链式配置
         */
        public Builder cacheType(CacheType cacheType) {
            this.cacheType = cacheType;
            return this;
        }

        /**
         * 设置本地缓存限制（多级缓存时本地缓存最大条目数）。
         *
         * @param localLimit 本地缓存最大条目数
         * @return 当前构建器，供链式配置
         */
        public Builder localLimit(int localLimit) {
            this.localLimit = localLimit;
            return this;
        }

        /**
         * 设置是否同步本地缓存（多级缓存时远程变更是否广播同步本地）。
         *
         * @param syncLocal 是否广播同步本地缓存
         * @return 当前构建器，供链式配置
         */
        public Builder syncLocal(boolean syncLocal) {
            this.syncLocal = syncLocal;
            return this;
        }

        /**
         * 设置移除监听器。
         *
         * @param removalListener 键级移除监听器
         * @return 当前构建器，供链式配置
         */
        public Builder removalListener(Consumer<String> removalListener) {
            this.removalListener = removalListener;
            return this;
        }

        /**
         * 构建不可变的 CacheConfig 实例。
         *
         * @return CacheConfig 实例
         */
        public CacheConfig build() {
            return new CacheConfig(this);
        }

    }

}
