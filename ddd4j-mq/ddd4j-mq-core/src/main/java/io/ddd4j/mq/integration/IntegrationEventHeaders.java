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
package io.ddd4j.mq.integration;

/**
 * 集成事件跨 Broker 元数据头，键名独立于 Java 事件类名。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class IntegrationEventHeaders {

    /**
     * 公开事件类型头。
     */
    public static final String EVENT_TYPE = "ddd4j.integration.event.type";
    /**
     * 公开协议版本头。
     */
    public static final String SCHEMA_VERSION = "ddd4j.integration.schema.version";
    /**
     * 来源聚合类型头。
     */
    public static final String AGGREGATE_TYPE = "ddd4j.integration.aggregate.type";
    /**
     * 来源聚合标识头。
     */
    public static final String AGGREGATE_ID = "ddd4j.integration.aggregate.id";
    /**
     * 来源聚合版本头。
     */
    public static final String AGGREGATE_VERSION = "ddd4j.integration.aggregate.version";
    /**
     * 领域事实发生时间头。
     */
    public static final String OCCURRED_AT = "ddd4j.integration.occurred.at";

    /**
     * 消息头名称通过静态常量引用。
     */
    private IntegrationEventHeaders() {
    }
}
