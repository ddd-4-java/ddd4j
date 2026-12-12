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

import lombok.Getter;
import lombok.Setter;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证通用 Bean 映射与拷贝契约。
 */
class MappingKitTest {

    @Test
    void removesOnlyTheExpectedMapping() {
        String namespace = "conditional-remove";
        MappingKit.map(namespace, SourceBean.class, TargetBean.class);
        MappingKit.remove(namespace, SourceBean.class, String.class);
        assertEquals(TargetBean.class, MappingKit.get(namespace, SourceBean.class));
        assertTrue(MappingKit.remove(namespace, SourceBean.class, TargetBean.class));
        assertNull(MappingKit.get(namespace, SourceBean.class));
    }

    @Test
    void isolatesMappingsByNamespace() {
        MappingKit.map("isolated-string-mapping", SourceBean.class, String.class);
        MappingKit.map("isolated-integer-mapping", SourceBean.class, Integer.class);

        assertEquals(String.class, MappingKit.get("isolated-string-mapping", SourceBean.class));
        assertEquals(Integer.class, MappingKit.get("isolated-integer-mapping", SourceBean.class));
        assertNull(MappingKit.get("unregistered-mapping", SourceBean.class));
    }

    @Test
    void preservesDefaultsWhenCopyingNullProperties() {
        String namespace = "default-copy-mapping";
        MappingKit.map(namespace, SourceBean.class, TargetBean.class);
        SourceBean source = new SourceBean();

        TargetBean target = MappingKit.convert(namespace, source);
        List<TargetBean> targets = MappingKit.convertList(namespace, Collections.singletonList(source));

        assertEquals("default", target.getName());
        assertEquals("default", targets.get(0).getName());
    }

    @Test
    void honorsCustomCopyFunctions() {
        String namespace = "custom-copy-mapping";
        MappingKit.map(namespace, SourceBean.class, TargetBean.class);
        SourceBean source = new SourceBean();

        TargetBean target = MappingKit.convert(namespace, source,
                (bean, type) -> BeanKit.copy(bean, type, new String[0]));
        List<TargetBean> targets = MappingKit.convertList(namespace, Collections.singletonList(source),
                (beans, type) -> BeanKit.copy(beans, type, new String[0]));

        assertNull(target.getName());
        assertNull(targets.get(0).getName());
    }

    @Test
    void keepsNullAndEmptyConversionResults() {
        String namespace = "empty-copy-mapping";

        assertNull(MappingKit.convert(namespace, null));
        List<TargetBean> nullInput = MappingKit.convertList(namespace, null);
        List<TargetBean> emptyInput = MappingKit.convertList(namespace, Collections.emptyList());

        assertTrue(nullInput.isEmpty());
        assertTrue(emptyInput.isEmpty());
        nullInput.add(new TargetBean());
        emptyInput.add(new TargetBean());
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
