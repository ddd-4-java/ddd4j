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
package io.ddd4j.spring.event;

import io.ddd4j.annotation.cqrs.CreateEvent;
import io.ddd4j.annotation.cqrs.DeleteEvent;
import io.ddd4j.annotation.cqrs.UpdateEvent;
import io.ddd4j.core.cqrs.query.View;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Component;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Spring CQRS 事件处理器注册器。
 *
 * <p>扫描所有 View Bean，识别 {@link CreateEvent} / {@link UpdateEvent} / {@link DeleteEvent}
 * 注解的方法，构建事件类型 → 方法的路由表（注入到 {@code DddEventDispatcher}）。
 *
 * <p>本类实现 {@link SmartInitializingSingleton}，确保所有单例 Bean 初始化完成后
 * 才执行扫描，避免漏掉延迟初始化的 View Bean。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### DDD4J-SPRING : EventHandlerRegistry ###")
@Component
public class SpringEventHandlerRegistry implements SmartInitializingSingleton {

    /**
     * Spring 应用上下文
     */
    private final ApplicationContext applicationContext;
    /**
     * 事件类型到处理器方法的路由表
     */
    private final ConcurrentMap<Class<?>, Method> handlerTable = new ConcurrentHashMap<>();

    /**
     * 创建 Spring 事件处理器注册表。
     *
     * @param applicationContext Spring 应用上下文
     */
    public SpringEventHandlerRegistry(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 在单例 Bean 完成初始化后扫描并注册事件处理器。
     */
    @Override
    public void afterSingletonsInstantiated() {
        Map<String, View> viewBeans = applicationContext.getBeansOfType(View.class);

        for (View view : viewBeans.values()) {
            registerHandlers(view.getClass());
        }
        log.info("CQRS event handler registry initialized: {} event types registered", handlerTable.size());
    }

    /**
     * 扫描指定类的所有方法，注册 @CreateEvent / @UpdateEvent / @DeleteEvent 处理器。
     *
     * @param viewClass 声明事件处理方法的视图类
     */
    private void registerHandlers(Class<?> viewClass) {
        for (Method method : viewClass.getDeclaredMethods()) {
            registerIfAnnotated(method, CreateEvent.class);
            registerIfAnnotated(method, UpdateEvent.class);
            registerIfAnnotated(method, DeleteEvent.class);
        }
    }

    /**
     * 仅在方法带当前注解时解析并登记事件处理路由。
     *
     * @param method         待检查注解并登记的反射方法
     * @param annotationType 当前要识别的注解类型
     */
    private void registerIfAnnotated(Method method, Class<? extends java.lang.annotation.Annotation> annotationType) {
        if (method.isAnnotationPresent(annotationType)) {
            Annotation annotation = AnnotatedElementUtils.getMergedAnnotation(method, annotationType);
            Class<?> eventType = extractEventType(annotation);
            if (Objects.nonNull(eventType)) {
                handlerTable.put(eventType, method);
                log.debug("Registered {} handler: {} -> {}#{}",
                        annotationType.getSimpleName(), eventType.getSimpleName(),
                        method.getDeclaringClass().getSimpleName(), method.getName());
            }
        }
    }

    /**
     * 从注解 {@code value()} 提取事件类型。
     *
     * @param annotation 声明事件处理规则的注解
     * @return 注解声明的事件类型
     */
    private Class<?> extractEventType(java.lang.annotation.Annotation annotation) {
        try {
            return (Class<?>) annotation.annotationType().getMethod("value").invoke(annotation);
        } catch (Exception e) {
            log.error("Failed to extract event type from annotation {}", annotation, e);
            return null;
        }
    }

    /**
     * 查找事件类型对应的处理器方法。
     *
     * @param eventType 事件类型
     * @return 处理器方法（未注册则返回 null）
     */
    public Method findHandler(Class<?> eventType) {
        return handlerTable.get(eventType);
    }

    /**
     * 获取已注册的事件类型与处理器方法。
     *
     * @return 事件处理器映射的副本
     */
    public Map<Class<?>, Method> getHandlerTable() {
        return new HashMap<>(handlerTable);
    }
}
