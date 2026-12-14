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
package io.ddd4j.mq.spring.registry;

import io.ddd4j.mq.annotation.MQEventListener;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Bean 定义阶段的 {@link MQEventListener} 类路径扫描器（从 ddd4j-mq-core 迁出）。
 * <p>
 * 供 Cloud {@code FunctionalConsumerRegistrar} 等在 BeanPostProcessor 之前注册 Stream 函数 Bean 时复用，
 * 与运行时 {@link MQListenerBeanPostProcessor} 形成「早期 BFPP + 晚期 BPP」双阶段发现模型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MQListenerClasspathScanner {

    /**
     * 限制调用方直接创建 <code>MQListenerClasspathScanner</code> 实例。
     */
    private MQListenerClasspathScanner() {
    }

    /**
     * 扫描 Bean 定义注册表中的用户 Bean 类，回调每个 {@link MQEventListener} 方法。
     *
     * @param beanNames            Bean 名称列表
     * @param beanDefinitionLookup BeanDefinition 查找函数
     * @param classLoader          类加载器
     * @param consumer             回调 (beanName, annotatedMethod)
     */
    public static void scanBeanDefinitions(
            Iterable<String> beanNames,
            Function<String, BeanDefinition> beanDefinitionLookup,
            ClassLoader classLoader,
            BiConsumer<String, Method> consumer) {

        for (String beanName : beanNames) {
            BeanDefinition beanDefinition = beanDefinitionLookup.apply(beanName);
            if (Objects.isNull(beanDefinition)) {
                continue;
            }
            Class<?> beanClass = resolveBeanClass(beanDefinition, classLoader);
            if (Objects.isNull(beanClass) || isInfrastructureClass(beanClass)) {
                continue;
            }
            scanClass(beanName, beanClass, consumer);
        }
    }

    /**
     * 扫描单个类上的 {@link MQEventListener} 方法。
     *
     * @param beanName  Bean 名称
     * @param beanClass 待扫描的 Bean 类型
     * @param consumer  发现监听器方法后的回调
     * @return 已发现的监听器方法
     */
    public static List<Method> scanClass(String beanName, Class<?> beanClass, BiConsumer<String, Method> consumer) {
        List<Method> found = new ArrayList<>();
        for (Method method : beanClass.getDeclaredMethods()) {
            MQEventListener annotation = AnnotationUtils.findAnnotation(method, MQEventListener.class);
            if (Objects.isNull(annotation)) {
                continue;
            }
            found.add(method);
            if (Objects.nonNull(consumer)) {
                consumer.accept(beanName, method);
            }
        }
        return Collections.unmodifiableList(found);
    }

    /**
     * 从 BeanDefinition 解析 Class。
     *
     * @param beanDefinition Bean 定义
     * @param classLoader    用于加载 Bean 类型的类加载器
     * @return 解析出的 Bean 类型
     */
    public static Class<?> resolveBeanClass(BeanDefinition beanDefinition, ClassLoader classLoader) {
        String className = beanDefinition.getBeanClassName();
        if (!StringUtils.hasText(className) && Objects.nonNull(beanDefinition.getResolvableType())) {
            Class<?> resolved = beanDefinition.getResolvableType().resolve();
            if (Objects.nonNull(resolved)) {
                return resolved;
            }
        }
        if (!StringUtils.hasText(className)) {
            return null;
        }
        try {
            return ClassUtils.forName(className, classLoader);
        } catch (ClassNotFoundException ex) {
            return null;
        }
    }

    /**
     * 检查 Bean 类型是否属于应跳过业务监听扫描的基础设施。
     *
     * @param clazz 待判断是否为基础设施的 Bean 类型
     * @return 不应扫描该类的监听方法时返回 true
     */
    private static boolean isInfrastructureClass(Class<?> clazz) {
        String name = clazz.getName();
        return name.startsWith("org.springframework")
                || name.startsWith("java.")
                || name.startsWith("jakarta.");
    }
}
