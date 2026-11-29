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

import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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

    @Test
    void convertsBeansUsingTheCopyRulesOfEachEntryPoint() {
        String namespace = "test-bean-conversion";
        io.ddd4j.kit.lang.MappingKit.map(namespace, SourceBean.class, TargetBean.class);
        MappingKit.map(SourceBean.class, TargetBean.class);
        SourceBean source = new SourceBean();
        List<SourceBean> sources = Collections.singletonList(source);

        TargetBean kitTarget = io.ddd4j.kit.lang.MappingKit.convert(namespace, source);
        List<TargetBean> kitTargets = io.ddd4j.kit.lang.MappingKit.convertList(namespace, sources);
        assertEquals("default", kitTarget.getName());
        assertEquals("default", kitTargets.get(0).getName());

        TargetBean springTarget = MappingKit.convert(source);
        List<TargetBean> springTargets = MappingKit.convert(sources);
        assertNull(springTarget.getName());
        assertNull(springTargets.get(0).getName());
    }

    @Test
    void keepsNullAndEmptyConversionResults() {
        String namespace = "test-empty-conversion";
        SourceBean source = null;
        List<SourceBean> sources = null;

        assertNull(io.ddd4j.kit.lang.MappingKit.convert(namespace, source));
        assertNull(MappingKit.convert(source));
        List<TargetBean> kitTargets = io.ddd4j.kit.lang.MappingKit.convertList(namespace, sources);
        List<TargetBean> springTargets = MappingKit.convert(Collections.<SourceBean>emptyList());
        assertTrue(kitTargets.isEmpty());
        assertTrue(springTargets.isEmpty());
        kitTargets.add(new TargetBean());
        springTargets.add(new TargetBean());
    }

    @Getter
    @Setter
    public static class SourceBean {
        private String name;
    }

    @Getter
    @Setter
    public static class TargetBean {
        private String name = "default";
    }
}
