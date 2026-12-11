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
package io.ddd4j.core.cqrs.query;

import java.util.Collection;

/**
 * CQRS 读侧视图抽象（ddd4j 唯一推荐）。
 * <p>
 * 取代以下两个历史接口：
 * <ul>
 *   <li>原有的轻量查询标记接口</li>
 *   <li>原有的 JPA 查询抽象</li>
 *   <li>{@code io.ddd4j.core.cqrs.readmodel.ProjectionView}（ddd4j 框架无关投影）</li>
 * </ul>
 *
 * <h2>统一抽象</h2>
 * <p>
 * 本接口同时承担：
 * <ul>
 *   <li><b>框架无关投影单元</b>（继承自 ProjectionView）</li>
 *   <li><b>JPA 实体</b>（与 {@code @Entity} 共存，由业务方决定持久化方式）</li>
 * </ul>
 *
 * <h3>与 {@code ProjectionView} 的关系</h3>
 * <p>
 * 本接口只提供轻量读侧视图的名称与订阅事件类型，不声明事件批处理、调度表达式或检查点语义，
 * 因此不是 {@link io.ddd4j.core.cqrs.readmodel.ProjectionView} 的别名或继承接口。
 * 需要由 {@code ProjectionRunner} 驱动的增量事件投影，应直接实现
 * {@link io.ddd4j.core.cqrs.readmodel.ProjectionView}；仅需标识一个读侧视图及其关注事件时，才使用本接口。
 * </p>
 *
 * <h3>使用示例</h3>
 * <pre>{@code
 * &#64;Entity
 * &#64;Table(name = "order_list_view")
 * public class OrderListView implements View {
 *     &#64;Id private String orderId;
 *     private String status;
 *     private Money total;
 *
 *     // getters / setters
 *
 *     // 事件处理器（Spring/Quarkus 自动注册）
 *     &#64;EventHandler
 *     public void on(OrderCreatedEvent event) {
 *         this.orderId = event.getOrderId().asString();
 *         this.status = "PENDING";
 *         this.total = event.getTotal();
 *     }
 * }
 * }</pre>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
public interface View {

    /**
     * \u89c6\u56fe\u540d\u79f0\u3002
     *
     * @return \u89c6\u56fe\u540d\u79f0
     */
    String getName();

    /**
     * 视图订阅的事件类型集合。
     *
     * @return 事件类型集合
     */
    Collection<String> getEventTypes();
}
