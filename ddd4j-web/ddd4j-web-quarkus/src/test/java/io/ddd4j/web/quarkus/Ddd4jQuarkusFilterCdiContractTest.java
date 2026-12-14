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
package io.ddd4j.web.quarkus;

import io.quarkus.arc.Arc;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 通过 <code>Arc.container()</code> 验证 <code>Ddd4jQuarkusFilterCdiContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@QuarkusTest
class Ddd4jQuarkusFilterCdiContractTest {

    /**
     * 验证<code>Arc.container().instance(Ddd4jQuarkusWebFilter.class).isAvailable()</code>为真。
     */
    @Test
    void filterIsDiscoveredByCdi() {
        assertTrue(Arc.container().instance(Ddd4jQuarkusWebFilter.class).isAvailable());
    }
}
