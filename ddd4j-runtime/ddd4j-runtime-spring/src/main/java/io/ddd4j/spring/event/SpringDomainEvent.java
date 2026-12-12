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

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.spring.context.SpringContext;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEvent;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;

/**
 * Spring 领域事件基类（继承 ApplicationEvent）
 * <p>
 * 仅在 Spring 环境下使用，Quarkus/Javalin 环境使用纯 Java DomainEvent 接口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 */
@Slf4j
public abstract class SpringDomainEvent<T> extends ApplicationEvent {

    /**
     * 事件支持的策略键集合（策略模式）
     */
    @Setter
    @Getter
    private Set<String> supportKeys;
    /**
     * 事件处理结果
     */
    @Setter
    private Object result;

    /**
     * 领域事件构造器
     *
     * @param source 事件内容
     */
    public SpringDomainEvent(T source) {
        super(source);
    }

    /**
     * 领域事件构造器
     *
     * @param source   事件内容
     * @param supportKeys 支持执行的条件，配合supports方法使用
     */
    public SpringDomainEvent(T source, Collection<?> supportKeys) {
        super(source);
        this.supportKeys = new HashSet<>();
        if (Objects.nonNull(supportKeys)) {
            supportKeys.stream().filter(Objects::nonNull).map(String::valueOf).forEach(this.supportKeys::add);
        }
    }

    /**
     * 领域事件构造器
     *
     * @param source  事件内容
     * @param supportKey 支持执行的条件，配合supports方法使用
     */
    public SpringDomainEvent(T source, Object supportKey) {
        super(source);
        this.supportKeys = Objects.isNull(supportKey) ? Set.of() : Collections.singleton(String.valueOf(supportKey));
    }

    /**
     * 供 Spring 事件监听条件按当前发布租户筛选。
     *
     * @param tenantIds 监听器接受的租户
     * @return 有当前租户且命中任一指定租户时为真
     */
    public boolean tenantIn(String... tenantIds) {
        String current = ThreadContext.get(ContextConstants.TENANT_ID);
        return Objects.nonNull(current) && Objects.nonNull(tenantIds) && Arrays.asList(tenantIds).contains(current);
    }

    /**
     * 供 Spring 事件监听条件按事件支持的策略筛选。
     *
     * @param keys 监听器接受的策略键
     * @return 事件与监听器具有共同策略键时为真
     */
    public boolean supports(String... keys) {
        return Objects.nonNull(supportKeys) && Objects.nonNull(keys)
                && Arrays.stream(keys).filter(Objects::nonNull).anyMatch(supportKeys::contains);
    }

    /**
     * \u83b7\u53d6\u4e8b\u4ef6\u6e90
     * @return \u4e8b\u4ef6\u5185\u5bb9
     *
     * @param <S> \u4e8b\u4ef6\u5185\u5bb9\u7c7b\u578b
     */
    @Deprecated
    @SuppressWarnings("unchecked")
    public <S> S get() {
        return (S) source();
    }

    /**
     * 获取事件源
     *
     * @return 事件内容
     */
    @SuppressWarnings("unchecked")
    public T source() {
        return (T) super.getSource();
    }

    /**
     * \u83b7\u53d6\u4e8b\u4ef6\u5904\u7406\u7ed3\u679c\u3002
     * @param <R> \u7ed3\u679c\u7c7b\u578b
     * @return \u5df2\u8bb0\u5f55\u7684\u5904\u7406\u7ed3\u679c
     */
    @SuppressWarnings("unchecked")
    public <R> R result() {
        return (R) this.result;
    }

    /**
     * \u7acb\u5373\u53d1\u5e03\u4e8b\u4ef6
     *
     * @param <R> \u7ed3\u679c\u7c7b\u578b
     * @return \u53d1\u5e03\u540e\u7684\u5904\u7406\u7ed3\u679c
     */
    @SuppressWarnings("unchecked")
    public <R> R publish() {
        SpringContext.getApplicationContext().publishEvent(this);
        return (R) result;
    }

    /**
     * 在当前同步 Spring 事务提交后发布，回滚时不发布。无实际事务时立即发布。
     * 提交回调仅传递注册时的租户。监听失败会向调用方传播，已提交的写入不会回滚。
     *
     * @throws IllegalStateException 当前事务未启用 Spring 事务同步
     */
    public void publishAfterCommit() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            publish();
            return;
        }
        String tenantId = ThreadContext.get(ContextConstants.TENANT_ID);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publishForTenant(tenantId);
            }
        });
    }

    /**
     * 定时发布事件。只传递提交时的租户，监听结束或抛错后恢复调度线程的上下文。
     *
     * @param sendTime 发送时间
     */
    public void publishAt(Date sendTime) {
        ThreadPoolTaskScheduler taskScheduler = SpringContext.getBean("taskScheduler", ThreadPoolTaskScheduler.class);
        String tenantId = ThreadContext.get(ContextConstants.TENANT_ID);
        taskScheduler.schedule(() -> publishForTenant(tenantId), sendTime.toInstant());
    }

    private void publishForTenant(String tenantId) {
        try (var scope = ThreadContext.open(Map.of())) {
            ThreadContext.set(ContextConstants.TENANT_ID, tenantId);
            publish();
        }
    }

    /**
     * 延迟发布事件
     *
     * @param delayMillis 延迟毫秒数
     */
    public void publishIn(long delayMillis) {
        publishAt(new Date(System.currentTimeMillis() + delayMillis));
    }
}
