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
package io.ddd4j.core.cqrs.readmodel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ProjectionStatus} 值对象契约测试 + {@link ViewManager#getProjectionStatus(String)} 默认行为测试。
 *
 * @author PartMe.AI
 * @since 2.0.x
 */
@DisplayName("ProjectionStatus")
class ProjectionStatusTest {

    /**
     * 覆盖 <code>值对象构造与校验</code> 场景及其预期行为。
     *
     * @author PartMe.AI
     * @since 2.0.x
     */
    @Nested
    @DisplayName("值对象构造与校验")
    class RecordConstruction {

        /**
         * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>42L</code>，<code>status.lastError()</code>为空。
         */
        @Test
        void 正常构造_所有字段应正确赋值() {
            Instant now = Instant.now();
            ProjectionStatus status = new ProjectionStatus(
                    "orders", 42L, true, now, 10, null
            );

            assertThat(status.streamId()).isEqualTo("orders");
            assertThat(status.nextEventNumber()).isEqualTo(42L);
            assertThat(status.running()).isTrue();
            assertThat(status.lastRunAt()).isEqualTo(now);
            assertThat(status.lastEventCount()).isEqualTo(10);
            assertThat(status.lastError()).isNull();
        }

        /**
         * 验证被测调用 抛出 <code>NullPointerException.class</code>。
         */
        @Test
        void streamId为null_应抛NullPointerException() {
            assertThatThrownBy(() -> new ProjectionStatus(
                    null, 0, false, null, 0, null
            )).isInstanceOf(NullPointerException.class);
        }

        /**
         * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
         */
        @Test
        void nextEventNumber为负数_应抛IllegalArgumentException() {
            assertThatThrownBy(() -> new ProjectionStatus(
                    "orders", -1, false, null, 0, null
            )).isInstanceOf(IllegalArgumentException.class);
        }

        /**
         * 验证被测调用 抛出 <code>IllegalArgumentException.class</code>。
         */
        @Test
        void lastEventCount为负数_应抛IllegalArgumentException() {
            assertThatThrownBy(() -> new ProjectionStatus(
                    "orders", 0, false, null, -1, null
            )).isInstanceOf(IllegalArgumentException.class);
        }

        /**
         * 验证<code>status.lastError()</code> 等于 <code>"connection timeout"</code>。
         */
        @Test
        void lastError可为非null_记录失败信息() {
            ProjectionStatus status = new ProjectionStatus(
                    "orders", 5, false, Instant.now(), 3, "connection timeout"
            );

            assertThat(status.lastError()).isEqualTo("connection timeout");
        }
    }

    /**
     * 覆盖 <code>baseline 工厂方法</code> 场景及其预期行为。
     *
     * @author PartMe.AI
     * @since 2.0.x
     */
    @Nested
    @DisplayName("baseline 工厂方法")
    class BaselineFactory {

        /**
         * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>0L</code>，<code>status.lastError()</code>为空。
         */
        @Test
        void baseline_running为true_应返回正确状态() {
            ProjectionStatus status = ProjectionStatus.baseline("orders", true);

            assertThat(status.streamId()).isEqualTo("orders");
            assertThat(status.nextEventNumber()).isEqualTo(0L);
            assertThat(status.running()).isTrue();
            assertThat(status.lastRunAt()).isNull();
            assertThat(status.lastEventCount()).isEqualTo(0);
            assertThat(status.lastError()).isNull();
        }

        /**
         * 验证<code>status.running()</code>为假。
         */
        @Test
        void baseline_running为false_应返回正确状态() {
            ProjectionStatus status = ProjectionStatus.baseline("orders", false);

            assertThat(status.running()).isFalse();
        }
    }

    /**
     * 覆盖 <code>不可变性与 equals/hashCode</code> 场景及其预期行为。
     *
     * @author PartMe.AI
     * @since 2.0.x
     */
    @Nested
    @DisplayName("不可变性与 equals/hashCode")
    class Immutability {

        /**
         * 验证<code>a</code> 等于 <code>b</code>，<code>a.hashCode()</code> 等于 <code>b.hashCode()</code>。
         */
        @Test
        void 相同字段值_应equals且hashCode相同() {
            Instant now = Instant.now();
            ProjectionStatus a = new ProjectionStatus("orders", 5, true, now, 3, null);
            ProjectionStatus b = new ProjectionStatus("orders", 5, true, now, 3, null);

            assertThat(a).isEqualTo(b);
            assertThat(a.hashCode()).isEqualTo(b.hashCode());
        }

        /**
         * 验证<code>a</code> 不等于 <code>b</code>。
         */
        @Test
        void 不同字段值_应不equals() {
            ProjectionStatus a = ProjectionStatus.baseline("orders", true);
            ProjectionStatus b = ProjectionStatus.baseline("orders", false);

            assertThat(a).isNotEqualTo(b);
        }
    }

    /**
     * 覆盖 <code>ViewManager.getProjectionStatus() 默认行为</code> 场景及其预期行为。
     *
     * @author PartMe.AI
     * @since 2.0.x
     */
    @Nested
    @DisplayName("ViewManager.getProjectionStatus() 默认行为")
    class ViewManagerDefaultBehavior {

        /**
         * 验证<code>status.streamId()</code> 等于 <code>"orders"</code>，<code>status.nextEventNumber()</code> 等于 <code>0L</code>，<code>status.lastError()</code>为空。
         */
        @Test
        void default实现_running为true_应透传isRunning() {
            ViewManager manager = new ViewManager() {
                @Override
                public void start() {
                }

                @Override
                public void stop() {
                }

                @Override
                public boolean isRunning() {
                    return true;
                }

                @Override
                public void triggerOnce() {
                }
            };

            ProjectionStatus status = manager.getProjectionStatus("orders");

            assertThat(status.streamId()).isEqualTo("orders");
            assertThat(status.nextEventNumber()).isEqualTo(0L);
            assertThat(status.running()).isTrue();
            assertThat(status.lastRunAt()).isNull();
            assertThat(status.lastEventCount()).isEqualTo(0);
            assertThat(status.lastError()).isNull();
        }

        /**
         * 验证<code>status.running()</code>为假。
         */
        @Test
        void default实现_running为false_应透传isRunning() {
            ViewManager manager = new ViewManager() {
                @Override
                public void start() {
                }

                @Override
                public void stop() {
                }

                @Override
                public boolean isRunning() {
                    return false;
                }

                @Override
                public void triggerOnce() {
                }
            };

            ProjectionStatus status = manager.getProjectionStatus("orders");

            assertThat(status.running()).isFalse();
        }
    }
}
