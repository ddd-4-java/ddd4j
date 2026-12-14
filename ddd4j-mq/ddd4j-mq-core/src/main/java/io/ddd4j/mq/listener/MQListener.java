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
package io.ddd4j.mq.listener;

import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.MQClient;
import io.ddd4j.mq.annotation.MQEventListener;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.util.TagMatcher;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * MQ 监听器定义（100% 对齐 base-mq {@code MQListener}）。
 *
 * <p>由框架适配层（如 ddd4j-mq-spring 的 BeanPostProcessor）在容器初始化阶段构建，
 * 供 {@link MQClient#initConsumer} 建立原生消费者，
 * {@link MQClient#consume} 反射调用目标方法。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@NoArgsConstructor
@SuppressWarnings("unchecked")
public class MQListener {

    /**
     * 目标 Bean
     */
    private Object bean;
    /**
     * 监听方法
     */
    private Method method;
    /**
     * 消费者组，默认 {@code ${应用名}_${方法名}}
     */
    private String group;
    /**
     * 命名空间，默认全局 namespace
     */
    private String namespace;
    /**
     * 主题
     */
    private String topic;
    /**
     * 标签表达式（支持 {@code *} / {@code A || B} / {@code * -C}）
     */
    private String tags;
    /**
     * 策略过滤列表，配合 {@link MQEvent#supports(List)}
     */
    private List<String> supports;
    /**
     * namespace/topic/tag 拼接符，为空时由各 broker 决定默认值
     */
    private String separator;
    /**
     * 是否为应用启动所必需的消费者。
     */
    private boolean required = true;

    /**
     * 保留历史八参数构造器（默认 {@code required = true}）。
     *
     * @param bean      目标 Bean
     * @param method    监听方法
     * @param group     消费者组
     * @param namespace 命名空间
     * @param topic     主题
     * @param tags      标签表达式
     * @param supports  策略过滤列表
     * @param separator namespace/topic/tag 拼接符
     */
    public MQListener(Object bean, Method method, String group, String namespace, String topic,
                      String tags, List<String> supports, String separator) {
        this(bean, method, group, namespace, topic, tags, supports, separator, true);
    }

    /**
     * 包含启动必要性的完整构造器（Lombok {@code @Builder} 入口）。
     *
     * @param bean      目标 Bean
     * @param method    监听方法
     * @param group     消费者组
     * @param namespace 命名空间
     * @param topic     主题
     * @param tags      标签表达式
     * @param supports  策略过滤列表
     * @param separator namespace/topic/tag 拼接符
     * @param required  是否为应用启动所必需的消费者
     */
    @Builder
    public MQListener(Object bean, Method method, String group, String namespace, String topic,
                      String tags, List<String> supports, String separator, boolean required) {
        this.bean = bean;
        this.method = method;
        this.group = group;
        this.namespace = namespace;
        this.topic = topic;
        this.tags = tags;
        this.supports = supports;
        this.separator = separator;
        this.required = required;
    }

    /**
     * 从注解与方法元数据构建监听器定义。
     *
     * @param bean   目标 Bean
     * @param method 被 {@link MQEventListener} 标注的监听方法
     * @param ann    方法上的 {@link MQEventListener} 注解
     * @return 构建完成的监听器定义
     */
    public static MQListener of(Object bean, Method method, MQEventListener ann) {
        return MQListener.builder()
                .bean(bean)
                .method(method)
                .group(ann.group())
                .namespace(ann.namespace())
                .topic(ann.topic())
                .tags(ann.tags())
                .supports(Arrays.asList(ann.supports()))
                .separator(ann.separator())
                .required(ann.required())
                .build();
    }

    /**
     * 返回监听方法首个参数类型（约定为 {@link MQEvent} 子类），用于反序列化。
     *
     * @return 消息载荷类型，方法无参数或首参非 {@link MQEvent} 时返回 {@code MQEvent.class}
     */
    public Class<? extends MQEvent> payloadType() {
        if (Objects.isNull(method) || method.getParameterCount() == 0) {
            return MQEvent.class;
        }
        Class<?> first = method.getParameterTypes()[0];
        return MQEvent.class.isAssignableFrom(first) ? (Class<? extends MQEvent>) first : MQEvent.class;
    }

    /**
     * 返回策略匹配支持列表。
     *
     * @return 支持列表，未配置时返回不匹配任何策略的不可修改空列表
     */
    public List<String> supports() {
        return Objects.isNull(supports) ? Collections.emptyList() : supports;
    }

    /**
     * 物理路由键：{@code namespace.topic[.tag]}（与 ddd4j Disruptor
     * {@code DisruptorEvent.getRouteExpression()} 统一规则）。
     *
     * <p><b>路由模型</b></p>
     * <pre>
     *   namespace.topic.tag
     *   └───┬───┘ └─┬─┘ └┬┘
     *    环境隔离  业务分类  细分标签
     * </pre>
     * <ul>
     *   <li>{@code namespace} —— 命名空间，用于多环境 / 多租户隔离</li>
     *   <li>{@code topic} —— 消费线程隔离维度，不同 topic 走不同消费线程池</li>
     *   <li>{@code tag} —— 同 topic 下共享消费线程，做消息过滤</li>
     * </ul>
     *
     * <p>tag 取 {@code tags} 表达式中第一个正向 include（如 {@code "paid || shipped"} → {@code "paid"}），
     * 与 event 端单 tag 对齐。tag 为 null/空/通配 {@code "*"} 时不追加第三段。
     *
     * @param separator 拼接符（由 {@link io.ddd4j.mq.MQClient#defaultConcat()} 传入，确保 listener 与 event 同规则）
     * @return 物理路由键表达式
     */
    public String getRouteExpression(String separator) {
        String sep = StrKit.isEmpty(separator) ? "." : separator;
        String ns = Objects.isNull(namespace) ? "" : namespace;
        String tp = Objects.isNull(topic) ? "" : topic;
        String base = ns + sep + tp;
        if (StrKit.isEmpty(tags) || "*".equals(tags.trim())) {
            return base;
        }
        String firstTag = TagMatcher.findIncludes(tags).stream().findFirst().orElse(null);
        if (StrKit.isEmpty(firstTag)) {
            return base;
        }
        return base + sep + firstTag;
    }

    /**
     * {@link MQListener} 构建器（Lombok {@code @Builder} 生成的骨架，此处显式声明
     * 以固定 {@code required} 默认值为 {@code true}）。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static class MQListenerBuilder {
        /**
         * 启动消息组件失败时是否阻止应用就绪。
         */
        private boolean required = true;
    }

}
