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
package io.ddd4j.mq.mqtt;

import io.ddd4j.mq.MQProperties;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;

import java.util.Objects;
import java.util.UUID;

/**
 * Eclipse Paho MQTT v3 适配器配置（纯 Java，零 Spring 依赖）。
 *
 * <p>对应 {@code org.eclipse.paho:org.eclipse.paho.client.mqttv3} 原生 MQTT 客户端。
 * 连接/认证/命名空间等通用字段继承自 {@link MQProperties}，本类仅保留 broker 专属字段。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MqttMQProperties extends MQProperties {

    /**
     * MQTT Broker 地址（例：{@code tcp://host:1883} 或 {@code ssl://host:8883}）。
     */
    private String serverUri = "tcp://localhost:1883";
    /**
     * 客户端 ID 前缀
     */
    private String clientIdPrefix = "ddd4j-mq-";
    /**
     * QoS level: 0 (at most once), 1 (at least once), 2 (exactly once).
     */
    private int qos = 1;
    /**
     * 连接代理时是否使用新的 MQTT 会话。
     */
    private boolean cleanSession = true;
    /**
     * MQTT 心跳间隔，单位为秒。
     */
    private int keepAliveSeconds = 30;
    /**
     * 等待 MQTT 连接建立的秒数。
     */
    private int connectionTimeoutSeconds = 30;
    /**
     * MQTT 断线后是否自动尝试重连。
     */
    private boolean automaticReconnect = true;
    /**
     * 单个客户端允许同时未完成的 MQTT 流程数。
     */
    private int maxInflight = 100;
    /**
     * MQTT 遗嘱消息的目标主题。
     */
    private String willTopic;
    /**
     * 客户端异常断开时代理发布的遗嘱内容。
     */
    private String willPayload;
    /**
     * MQTT 遗嘱消息的服务质量等级。
     */
    private int willQos = 0;
    /**
     * 代理是否保留 MQTT 遗嘱消息。
     */
    private boolean willRetained = false;

    /**
     * 为新连接生成唯一客户端标识。
     *
     * @return 新客户端标识
     */
    public String newClientId() {
        return (Objects.isNull(clientIdPrefix) ? "ddd4j-mq-" : clientIdPrefix) + UUID.randomUUID();
    }

    /**
     * 将配置转换为 Paho MQTT 连接选项。
     *
     * @return MQTT 连接选项
     */
    public MqttConnectOptions connectOptions() {
        MqttConnectOptions o = new MqttConnectOptions();
        o.setCleanSession(cleanSession);
        o.setKeepAliveInterval(keepAliveSeconds);
        o.setConnectionTimeout(connectionTimeoutSeconds);
        o.setAutomaticReconnect(automaticReconnect);
        o.setMaxInflight(maxInflight);
        if (Objects.nonNull(getUsername()) && !io.ddd4j.kit.lang.StrKit.isBlank(getUsername())) {
            o.setUserName(getUsername());
        }
        if (Objects.nonNull(getPassword()) && !io.ddd4j.kit.lang.StrKit.isBlank(getPassword())) {
            o.setPassword(getPassword().toCharArray());
        }
        if (Objects.nonNull(willTopic) && !io.ddd4j.kit.lang.StrKit.isBlank(willTopic)) {
            o.setWill(willTopic, Objects.isNull(willPayload) ? new byte[0] : willPayload.getBytes(), willQos, willRetained);
        }
        return o;
    }
}
