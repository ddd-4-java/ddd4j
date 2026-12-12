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
package io.ddd4j.core.ddd.repository;

import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.kit.lang.MappingKit;
import io.ddd4j.kit.lang.StrKit;
import org.apache.commons.lang3.reflect.TypeUtils;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 仓储注册表（纯 Java，零 ORM 耦合）。
 * <p>
 * 替代旧 ddd4j 的 {@code BaseRepository.REPOSITORY_INSTANCES} 静态 Map。
 * 通过 {@link BaseContext}（全局默认）+ {@link ThreadContext}（请求级覆盖）
 * 两级上下文查找仓储实例。
 *
 * <p><b>框架适配层注册方式</b></p>
 * <pre>{@code
 * // Spring 启动期（SpringContextBridge）
 * RepositoryRegistry.register(Order.class, orderRepository);
 *
 * // 或直接通过 BaseContext
 * BaseContext.inject("ddd4j.repository." + Order.class.getName(),
 *                     Repository.class, orderRepository);
 * }</pre>
 *
 * <p><b>聚合根充血查找</b></p>
 * <pre>{@code
 * // 在 AggregateRoot 内部自动调用
 * Repository<Order, OrderId> repo = RepositoryRegistry.repository(Order.class);
 *
 * // 查找优先级：ThreadContext → BaseContext
 * }</pre>
 *
 * <p><b>多租户覆盖</b></p>
 * <p>
 * 通过 {@link ThreadContext} 可为当前请求注入租户专属仓储：
 * <pre>{@code
 * // 拦截器：当前请求用 tenantB 的仓储
 * ThreadContext.inject(RepositoryRegistry.key(Order.class), Repository.class, tenantBRepo);
 * }</pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 4.0.0
 */
@SuppressWarnings({"rawtypes"})
public final class RepositoryRegistry {

    /**
     * key 前缀
     */
    private static final String PREFIX = "ddd4j.repository.";

    /**
     * 按注册键查找当前仓储实例的映射。
     */
    private static final Map<Class<?>, Repository> INSTANCES = new ConcurrentHashMap<>();

    /**
     * Query 类型到仓储实例的轻量映射，支持 query.list()/page()/delete() 默认可用。
     */
    private static final Map<Class<?>, Repository> QUERY_INSTANCES = new ConcurrentHashMap<>();

    /**
     * 限制调用方直接创建 <code>RepositoryRegistry</code> 实例。
     */
    private RepositoryRegistry() {
    }

    /**
     * 生成 SPI key。
     *
     * @param modelClass 聚合根类型
     * @return key 字符串
     */
    public static String key(Class<?> modelClass) {
        return PREFIX + modelClass.getName();
    }

    /**
     * 从业务仓储的实际泛型解析默认查询，支持中间泛型基类。
     * @param repositoryType 实际仓储类
     * @param base 声明查询泛型的仓储基类
     * @param index 查询类型在基类中的位置
     * @param <M> 领域模型
     * @return 业务查询类，声明 Query&lt;M&gt; 时返回公共基类供注册逻辑跳过
     */
    @SuppressWarnings("unchecked")
    public static <M extends AggregateRoot<?>> Class<? extends Query<M>> resolveQueryClass(
            Class<?> repositoryType, Class<?> base, int index) {
        Class<?> type = TypeUtils.getRawType(base.getTypeParameters()[index], repositoryType);
        if (Objects.isNull(type) || !Query.class.isAssignableFrom(type)) {
            throw new IllegalArgumentException("Declare a query type on " + repositoryType.getName());
        }
        return (Class<? extends Query<M>>) type;
    }

    /**
     * 注册宿主管理的同步仓储及其类型映射。未声明具体 Query 时仅按聚合查找实例。
     *
     * @param modelClass 聚合类型
     * @param persistenceClass 持久化类型
     * @param queryClass 默认业务查询类型，可为空
     * @param repository 宿主管理的仓储
     * @param <M> 聚合类型
     */
    public static <M extends AggregateRoot<?>> void register(Class<M> modelClass, Class<?> persistenceClass,
            Class<? extends Query<M>> queryClass, Repository<M, ?> repository) {
        if (Objects.isNull(modelClass)) {
            return;
        }
        registerMappings(modelClass, persistenceClass, queryClass);
        if (Objects.nonNull(queryClass) && !Query.class.equals(queryClass)) {
            register(modelClass, queryClass, repository);
        } else {
            register(modelClass, repository);
        }
    }

    /**
     * 仅登记类型。持有租户、事务或连接的仓储不能作为进程级默认实例。
     * @param modelClass 聚合类型
     * @param persistenceClass 持久化类型
     * @param queryClass 默认业务查询类型，可为空
     */
    public static void registerMappings(Class<?> modelClass, Class<?> persistenceClass,
                                        Class<? extends Query> queryClass) {
        MappingKit.map("MODEL_NAME", StrKit.uncapitalize(modelClass.getSimpleName()), modelClass);
        if (Objects.nonNull(persistenceClass)) {
            MappingKit.map("MODEL_PO", modelClass, persistenceClass);
            MappingKit.map("MODEL_PO", persistenceClass, modelClass);
        }
        if (Objects.nonNull(queryClass) && !Query.class.equals(queryClass)) {
            MappingKit.map("MODEL_QUERY", modelClass, queryClass);
            MappingKit.map("MODEL_QUERY", queryClass, modelClass);
        }
    }

    /**
     * 从仓储的映射泛型取得聚合与行类型，登记类型后返回作用域查找使用的聚合类型。
     * @param mapper 当前仓储
     * @param queryClass 默认业务查询类型，可为空
     * @param <M> 聚合类型
     * @return 聚合类型
     */
    @SuppressWarnings("unchecked")
    public static <M extends AggregateRoot<?>> Class<M> registerMappings(
            DomainObjectMapper<M, ?> mapper, Class<? extends Query<M>> queryClass) {
        Class<?> model = TypeUtils.getRawType(DomainObjectMapper.class.getTypeParameters()[0], mapper.getClass());
        Class<?> row = TypeUtils.getRawType(DomainObjectMapper.class.getTypeParameters()[1], mapper.getClass());
        registerMappings(Objects.requireNonNull(model, "Unresolved aggregate type"), row, queryClass);
        return (Class<M>) model;
    }

    /**
     * 注册仓储实例到全局上下文。
     * <p>
     * 通常由框架适配层（Spring/Quarkus/Guice）在启动期调用。
     *
     * @param modelClass 聚合根类型
     * @param repository 仓储实例
     * @param <M>        聚合根类型
     */
    public static <M extends AggregateRoot<?>> void register(
            Class<M> modelClass, Repository repository) {
        BaseContext.inject(key(modelClass), Repository.class, repository);
        INSTANCES.put(modelClass, repository);
    }

    /**
     * 注册聚合根与查询对象到同一个仓储实例。
     *
     * @param modelClass 聚合根类型
     * @param queryClass 查询对象类型
     * @param repository 仓储实例
     * @param <M>        聚合根类型
     */
    public static <M extends AggregateRoot<?>> void register(
            Class<M> modelClass, Class<? extends Query> queryClass, Repository repository) {
        register(modelClass, repository);
        BaseContext.inject(key(queryClass), Repository.class, repository);
        QUERY_INSTANCES.put(queryClass, repository);
    }

    /**
     * 将同步仓储绑定到当前调用，支持嵌套、异常恢复和事务连接的正确作用域。
     *
     * @param <M> 领域聚合类型
     * @param <T> 作用域操作的结果类型
     * @param modelClass 当前聚合类型
     * @param repository 仅在本次同步调用内可见的仓储
     * @param action 在当前仓储作用域内执行的操作
     * @return 作用域回调的返回值
     */
    public static <M extends AggregateRoot<?>, T> T withRepository(
            Class<M> modelClass, Repository<M, ?> repository, Supplier<T> action) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(action, "action");
        String key = key(modelClass);
        Object previous = ThreadContext.get(key);
        ThreadContext.inject(key, Repository.class, repository);
        try {
            return action.get();
        } finally {
            if (Objects.isNull(previous)) {
                ThreadContext.remove(key);
            } else {
                ThreadContext.set(key, previous);
            }
        }
    }

    /**
     * 查找聚合根类型的仓储实例。
     * <p>
     * 查找顺序：
     * <ol>
     *   <li>{@link ThreadContext}（线程级，请求级覆盖）</li>
     *   <li>{@link BaseContext}（JVM 级全局默认）</li>
     *   <li>静态 {@link #INSTANCES}（向后兼容）</li>
     * </ol>
     *
     * @param <M>        聚合根类型
     * @param modelClass 聚合根类型
     * @return 仓储实例
     * @throws BizRuntimeException 未找到匹配的仓储
     */
    public static <M extends AggregateRoot<?>> Repository repository(Class<M> modelClass) {
        String spiKey = key(modelClass);

        // 1. 线程级覆盖
        Optional<Repository> threadScoped = ThreadContext.get(spiKey, Repository.class)
                .map(r -> (Repository) r);
        if (threadScoped.isPresent()) {
            return threadScoped.get();
        }

        // 2. 全局默认
        Optional<Repository> globalScoped = BaseContext.get(spiKey, Repository.class)
                .map(r -> (Repository) r);
        if (globalScoped.isPresent()) {
            return globalScoped.get();
        }

        // 3. 静态实例表（向后兼容）
        Repository instance = INSTANCES.get(modelClass);
        if (Objects.nonNull(instance)) {
            return (Repository) instance;
        }

        throw new BizRuntimeException(
                "Repository not found for aggregate {}. Register it via RepositoryRegistry.register({}, repository) " +
                        "or ensure the framework adapter is configured.",
                modelClass.getSimpleName(), modelClass.getSimpleName());
    }

    /**
     * 根据 Query 类型查找仓储实例。
     *
     * @param queryClass 查询对象类型
     * @return 仓储实例
     */
    public static Repository repositoryForQuery(Class<? extends Query> queryClass) {
        String spiKey = key(queryClass);

        Optional<Repository> threadScoped = ThreadContext.get(spiKey, Repository.class)
                .map(r -> (Repository) r);
        if (threadScoped.isPresent()) {
            return threadScoped.get();
        }

        Class<?> modelType = Query.modelType(queryClass);
        if (Objects.nonNull(modelType)) {
            Optional<Repository> scopedModel = ThreadContext.get(key(modelType), Repository.class);
            if (scopedModel.isPresent()) {
                return scopedModel.get();
            }
        }

        Optional<Repository> globalScoped = BaseContext.get(spiKey, Repository.class)
                .map(r -> (Repository) r);
        if (globalScoped.isPresent()) {
            return globalScoped.get();
        }

        Repository instance = QUERY_INSTANCES.get(queryClass);
        if (Objects.nonNull(instance)) {
            return instance;
        }

        throw new BizRuntimeException(
                "Repository not found for query {}. Register it via RepositoryRegistry.register(modelClass, {}, repository) " +
                        "or override Query.repository().",
                queryClass.getSimpleName(), queryClass.getSimpleName());
    }

    /**
     * 移除已注册的仓储实例（用于测试清理）。
     *
     * @param modelClass 聚合根类型
     */
    public static void unregister(Class<?> modelClass) {
        BaseContext.remove(key(modelClass));
        INSTANCES.remove(modelClass);
    }

    /**
     * 移除查询类型映射（用于测试清理）。
     *
     * @param queryClass 查询对象类型
     */
    public static void unregisterQuery(Class<?> queryClass) {
        BaseContext.remove(key(queryClass));
        QUERY_INSTANCES.remove(queryClass);
    }

    /**
     * 清除所有已注册的仓储实例（用于测试清理）。
     *
     * <p>同时清除 {@link BaseContext} 中的注册项和静态 {@link #INSTANCES} / {@link #QUERY_INSTANCES} 映射。
     * 调用后所有通过 {@link #repository} / {@link #repositoryForQuery} 的查找将抛出异常。
     */
    public static void clear() {
        INSTANCES.keySet().forEach(clazz -> BaseContext.remove(key(clazz)));
        QUERY_INSTANCES.keySet().forEach(clazz -> BaseContext.remove(key(clazz)));
        INSTANCES.clear();
        QUERY_INSTANCES.clear();
    }
}
