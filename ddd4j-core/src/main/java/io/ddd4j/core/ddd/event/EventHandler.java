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
package io.ddd4j.core.ddd.event;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记聚合根 / 实体内部的领域事件处理器方法。
 *
 * <p>ddd4j-core 的 {@link io.ddd4j.core.ddd.model.AggregateRoot#apply(DomainEvent)}
 * 通过反射调用所有标有此注解的方法，完成事件应用到聚合状态。
 * 未标注此注解时回退到 {@code on<EventType>} 命名约定（3.0.x 兼容）。
 *
 * <p><b>使用</b></p>
 * <pre>
 * public class Order extends AggregateRoot&lt;OrderId&gt; {
 *     private Money total;
 *
 *     {@literal @}EventHandler
 *     public void on(OrderCreatedEvent event) {
 *         this.total = event.getTotal();
 *     }
 *
 *     public void pay(Money amount) {
 *         apply(new OrderPaidEvent(id, amount));
 *     }
 * }
 * </pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface EventHandler {

    /**
     * 标记此处理器不参与历史事件回放（{@code loadFromHistory} 时跳过）。
     *
     * @return {@code true} 表示回放时跳过此处理器
     */
    boolean ignoreOnReplay() default false;
}
