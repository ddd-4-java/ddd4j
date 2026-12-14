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
package io.ddd4j.mq.mqttmica;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 订阅必须等到 MQTT CONNACK 完成，避免 mica 将订阅留在仅供重连处理的队列中。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MicaMqttConnectionReadinessTest {

    /**
     * 在测试框架中执行 <code>MicaMqttMQClient.awaitConnected()</code>、<code>readinessChecks.incrementAndGet()</code>，验证该场景。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void waitsForNativeClientConnectionBeforeSubscription() throws Exception {
        AtomicInteger readinessChecks = new AtomicInteger();

        MicaMqttMQClient.awaitConnected(() -> readinessChecks.incrementAndGet() >= 3);

        assertThat(readinessChecks).hasValue(3);
    }
}
