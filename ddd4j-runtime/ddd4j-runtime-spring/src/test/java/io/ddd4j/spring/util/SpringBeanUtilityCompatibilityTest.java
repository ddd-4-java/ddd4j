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
package io.ddd4j.spring.util;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 Spring 工具保留已有的边界输入和映射隔离语义。
 */
class SpringBeanUtilityCompatibilityTest {

    @Test
    void convertsColumnNamesWithLegacyEmptyValueRules() {
        assertEquals("userName", BeanKit.changeColumnToFieldName("USER_NAME"));
        assertEquals("null", BeanKit.changeColumnToFieldName("NULL"));
        assertEquals("", BeanKit.changeColumnToFieldName(""));
        assertNull(BeanKit.changeColumnToFieldName("___"));
        assertThrows(NullPointerException.class, () -> BeanKit.changeColumnToFieldName(null));
    }

    @Test
    void keepsNullElementsAndSeparatorsWhenJoining() {
        assertEquals("", BeanKit.listToString(null));
        assertEquals("'a'null'null'", BeanKit.listToString(Arrays.asList("a", null), null, "'"));
    }

    @Test
    void treatsEmptyOptionalAsEmpty() {
        assertTrue(BeanKit.isEmpty(Optional.empty()));
        assertFalse(BeanKit.isEmpty(Optional.of("")));
        assertTrue(BeanKit.isEmpty(new int[0]));
    }

    @Test
    void isolatesSpringTypeMappingsFromOtherNamespaces() {
        Class<?> source = SpringBeanUtilityCompatibilityTest.class;
        io.ddd4j.kit.lang.MappingKit.map("test-business-mapping", source, Integer.class);

        assertNull(MappingKit.get(source));
        MappingKit.map(source, String.class);
        assertEquals(String.class, MappingKit.get(source));
        assertEquals(Integer.class, io.ddd4j.kit.lang.MappingKit.get("test-business-mapping", source));
        assertThrows(NullPointerException.class, () -> MappingKit.get(null));
    }
}
