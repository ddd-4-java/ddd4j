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
package io.ddd4j.extension.otel;

import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link SqlSpan} SQL span 测试（无 SDK 依赖，纯行为验证）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SqlSpanTest {

    /**
     * 通过 <code>sb.toString()</code> 取得当前测试需要的结果。
     *
     * @param s     传给 <code>s.length()</code> 的 <code>String</code> 输入
     * @param times 本次调用使用的 <code>int</code> 参数 <code>times</code>
     * @return 当前测试使用的结果，取自 <code>sb.toString()</code>
     */
    private static String replicate(String s, int times) {
        StringBuilder sb = new StringBuilder(s.length() * times);
        for (int i = 0; i < times; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    /**
     * 测试执行前执行 <code>OpenTelemetrySdkSetter.set()</code>、<code>OpenTelemetry.noop()</code> 完成资源准备。
     */
    @BeforeEach
    void setUp() {
        OpenTelemetrySdkSetter.set(OpenTelemetry.noop());
    }

    /**
     * 测试结束后执行 <code>OpenTelemetrySdkSetter.set()</code>、<code>OpenTelemetry.noop()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void tearDown() {
        OpenTelemetrySdkSetter.set(OpenTelemetry.noop());
    }

    /**
     * 验证<code>executed</code>为真。
     */
    @Test
    void execute_shouldExecuteRunnable() {
        AtomicBoolean executed = new AtomicBoolean(false);
        SqlSpan.execute("mybatis", "SELECT * FROM orders", () -> {
            executed.set(true);
        });

        assertThat(executed).isTrue();
    }

    /**
     * 验证<code>result</code> 等于 <code>"user-data"</code>。
     */
    @Test
    void execute_withSupplier_shouldReturnValue() {
        String result = SqlSpan.execute("jpa", "SELECT u FROM User u", () -> "user-data");

        assertThat(result).isEqualTo("user-data");
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void execute_withNullStatement_shouldNotThrow() {
        SqlSpan.execute("mybatis", null, () -> {
        });
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>true</code>为真。
     */
    @Test
    void execute_withVeryLongStatement_shouldNotThrow() {
        String longSql = "SELECT * FROM huge_table WHERE " + replicate("a = 1 AND ", 100) + "b = 2";
        SqlSpan.execute("mybatis", longSql, () -> {
        });
        assertThat(true).isTrue();
    }

    /**
     * 验证<code>executed</code>为真。
     */
    @Test
    void execute_whenOtelNotAvailable_shouldStillExecute() {
        OpenTelemetrySdkSetter.set(OpenTelemetry.noop());

        AtomicBoolean executed = new AtomicBoolean(false);
        SqlSpan.execute("mybatis", "SELECT 1", () -> {
            executed.set(true);
        });

        assertThat(executed).isTrue();
    }

    /**
     * 验证被测调用 抛出 <code>RuntimeException.class</code>。
     */
    @Test
    void execute_onException_shouldPropagateException() {
        assertThatThrownBy(() -> SqlSpan.execute("mybatis", "SELECT 1", () -> {
            throw new RuntimeException("SQL error");
        })).isInstanceOf(RuntimeException.class)
                .hasMessage("SQL error");
    }

    /**
     * 验证被测调用 抛出 <code>RuntimeException.class</code>。
     */
    @Test
    void execute_supplierOnException_shouldPropagateException() {
        assertThatThrownBy(() -> SqlSpan.execute("mybatis", "SELECT 1", () -> {
            throw new RuntimeException("SQL error supplier");
        })).isInstanceOf(RuntimeException.class)
                .hasMessage("SQL error supplier");
    }
}
