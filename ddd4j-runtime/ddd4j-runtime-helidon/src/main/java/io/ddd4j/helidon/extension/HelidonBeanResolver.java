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
package io.ddd4j.helidon.extension;

import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.ddd4j.core.cqrs.readmodel.ProjectionView;
import io.ddd4j.core.health.ReadinessContributor;
import jakarta.enterprise.context.spi.Contextual;
import jakarta.enterprise.context.spi.CreationalContext;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.enterprise.util.TypeLiteral;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 每个 Helidon 扩展实例独占的 CDI 引用集合。查找时合并裸类型与泛型候选，
 * 返回容器代理，并把已取得的上下文留给扩展在启动失败或关闭时释放。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class HelidonBeanResolver {

    /**
     * 容器关闭时需要释放的 CDI 创建上下文。
     */
    private final List<CreationalContext<?>> references = new ArrayList<>();

    /**
     * 在调用释放回调前移交已持有的引用，重复关闭不会再次释放同一批引用。
     *
     * @return 按获取顺序排列、由扩展负责逐一释放的上下文
     */
    List<CreationalContext<?>> drainReferences() {
        List<CreationalContext<?>> owned = new ArrayList<>(references);
        references.clear();
        return owned;
    }

    /**
     * 查找全部投影视图，同一个 Bean 只创建一次引用。
     *
     * @param beanManager 当前部署的 CDI 管理器
     * @return 按发现顺序排列的投影视图
     */
    List<ProjectionView<?>> projectionViews(BeanManager beanManager) {
        List<ProjectionView<?>> views = new ArrayList<>();
        Type viewType = new TypeLiteral<ProjectionView<?>>() {
        }.getType();
        for (Bean<?> viewBean : candidates(beanManager, ProjectionView.class, viewType)) {
            views.add(reference(beanManager, viewBean, viewType, ProjectionView.class));
        }
        return views;
    }

    /**
     * 从 CDI 容器查找并收集命令执行器。
     *
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @return 容器中可解析的命令执行器集合
     */
    List<CommandExecutor<?>> commandExecutors(BeanManager beanManager) {
        List<CommandExecutor<?>> executors = new ArrayList<>();
        Type executorType = new TypeLiteral<CommandExecutor<?>>() {
        }.getType();
        for (Bean<?> bean : candidates(beanManager, CommandExecutor.class, executorType)) {
            CommandExecutor<?> executor = reference(beanManager, bean, executorType, CommandExecutor.class);
            executors.add(executor);
        }
        return executors;
    }

    /**
     * 从 CDI 找到可参与应用就绪检查的贡献者。
     *
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @return 应用的就绪检查贡献者集合
     */
    List<ReadinessContributor> readinessContributors(BeanManager beanManager) {
        List<ReadinessContributor> contributors = new ArrayList<>();
        for (Bean<?> bean : beanManager.getBeans(ReadinessContributor.class)) {
            contributors.add(reference(beanManager, bean, ReadinessContributor.class));
        }
        return contributors;
    }

    /**
     * 从 CDI 中解析指定类型的应用组件。
     *
     * @param <T>         当前容器处理的组件或事件类型
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @param type        要解析的 Bean 类型或 CDI 类型信息
     * @return 解析到的组件实例
     */
    <T> T bean(BeanManager beanManager, Class<T> type) {
        Set<Bean<?>> beans = beanManager.getBeans(type);
        if (beans.isEmpty()) {
            return null;
        }
        Bean<?> bean = beanManager.resolve(beans);
        return reference(beanManager, bean, type);
    }

    /**
     * 合并旧裸类型与具体业务泛型的 CDI 发现结果，同一个 Bean 只注册一次。
     *
     * @param beanManager 用于查询 CDI Bean 的管理器
     * @param rawType     泛型查询失败时用来继续匹配的原始类型
     * @param genericType 用于匹配 Bean 的泛型类型
     * @return 与指定类型匹配的 CDI Bean 集合
     */
    private Set<Bean<?>> candidates(BeanManager beanManager, Class<?> rawType, Type genericType) {
        Set<Bean<?>> beans = new LinkedHashSet<>(beanManager.getBeans(rawType));
        if (!rawType.equals(genericType)) {
            beans.addAll(beanManager.getBeans(genericType));
        }
        return beans;
    }

    /**
     * 仅在装配期检查 CDI 已管理的真实目标；运行时仍调用代理以保留拦截器语义。
     *
     * @param beanManager            用于查询 CDI Bean 的管理器
     * @param lookupType             用于查找 CDI Bean 的类型
     * @param type                   返回组件应实现的类型
     * @param rejectedImplementation 应从查找结果中排除的实现
     * @param <T>                    投影组件的期望类型
     * @return 找到的投影组件引用
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> T projectionBean(BeanManager beanManager, Type lookupType, Class<T> type,
                         Class<?> rejectedImplementation) {
        Set<Bean<?>> beans = candidates(beanManager, type, lookupType);
        if (beans.isEmpty()) {
            return null;
        }
        Bean<?> bean = beanManager.resolve(beans);
        CreationalContext<?> context = beanManager.createCreationalContext(bean);
        references.add(context);
        Type referenceType = bean.getTypes().contains(type) ? type : lookupType;
        T proxy = type.cast(beanManager.getReference(bean, referenceType, context));
        Object target = proxy;
        if (beanManager.isNormalScope(bean.getScope())) {
            // 同一上下文取目标，不创建第二个 Bean；Dependent 本身即真实引用。
            target = beanManager.getContext(bean.getScope()).get((Contextual) bean, (CreationalContext) context);
        }
        if (rejectedImplementation.isInstance(target)) {
            throw new IllegalStateException("Explicit Helidon projection requires a real event source and durable positions");
        }
        return proxy;
    }

    /**
     * 获取 CDI Bean 引用，并登记退出时需释放的 CreationalContext。
     *
     * @param <T>         当前容器处理的组件或事件类型
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @param bean        被选定用于创建引用的 CDI Bean 对象
     * @param type        要解析的 Bean 类型或 CDI 类型信息
     * @return 当前部署可使用的 CDI Bean 引用
     */
    <T> T reference(BeanManager beanManager, Bean<?> bean, Class<T> type) {
        return reference(beanManager, bean, type, type);
    }

    /**
     * 获取 CDI Bean 引用，并登记退出时需释放的 CreationalContext。
     *
     * @param <T>         当前容器处理的组件或事件类型
     * @param beanManager 用来发现或获取 CDI Bean 的管理器
     * @param bean        被选定用于创建引用的 CDI Bean 对象
     * @param lookupType  从 CDI 查找或获取引用时指定的类型
     * @param type        要解析的 Bean 类型或 CDI 类型信息
     * @return 当前部署可使用的 CDI Bean 引用
     */
    private <T> T reference(BeanManager beanManager, Bean<?> bean, Type lookupType, Class<T> type) {
        CreationalContext<?> context = beanManager.createCreationalContext(bean);
        references.add(context);
        Type referenceType = bean.getTypes().contains(type) ? type : lookupType;
        return type.cast(beanManager.getReference(bean, referenceType, context));
    }
}
