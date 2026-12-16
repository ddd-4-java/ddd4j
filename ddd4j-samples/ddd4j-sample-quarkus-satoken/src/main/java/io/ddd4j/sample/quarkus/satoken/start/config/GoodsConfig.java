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
package io.ddd4j.sample.quarkus.satoken.start.config;

import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.infrastructure.goods.InMemoryGoodsSpuRepository;
import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * 仅为独立商品演示装配仓储和用例，交易目录使用宿主选择的持久化实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Singleton
@IfBuildProperty(name = "sample.goods.standalone", stringValue = "true")
public class GoodsConfig {

    @Produces
    @Singleton
    InMemoryGoodsSpuRepository repository() {
        return new InMemoryGoodsSpuRepository();
    }

    @Produces
    @Singleton
    GoodsApplicationService goods(InMemoryGoodsSpuRepository repository) {
        return new GoodsApplicationService(repository);
    }
}
