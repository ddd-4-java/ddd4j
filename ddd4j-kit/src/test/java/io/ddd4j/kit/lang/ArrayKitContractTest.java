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
package io.ddd4j.kit.lang;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 核对空集合、数组元素类型和可变参数追加顺序。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class ArrayKitContractTest {

    /**
     * 追加元素后保持数组组件类型与输入顺序。
     */
    @Test
    void preservesComponentTypeAndAppendOrder() {
        assertNull(ArrayKit.convert(Collections.<String>emptyList()));
        String[] values = ArrayKit.convert(Arrays.asList("A", "B"));
        assertArrayEquals(new String[]{"A", "B", "C", "D"}, ArrayKit.append(values, "C", "D"));
    }
}
