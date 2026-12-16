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
package io.ddd4j.sample.helidon.cqrs;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.cqrs.command.DefaultCommandBus;
import io.ddd4j.sample.adapter.http.endpoint.CatalogApi;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.helidon.cqrs.adapter.web.resource.CatalogTradeResource;
import io.ddd4j.web.helidon.Ddd4jHelidonExceptionMapper;
import io.ddd4j.web.helidon.Ddd4jHelidonIllegalStateExceptionMapper;

import javax.ws.rs.ApplicationPath;
import javax.ws.rs.core.Application;

import java.util.List;
import java.util.Set;

/**
 * Helidon JAX-RS 应用声明。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApplicationPath("/")
public class HelidonCqrsJaxRsApplication extends Application {

    /**
     * 注册到 JAX-RS 的 CQRS 商品交易资源集合。
     */
    private final Set<Object> catalog;

    /**
     * 注册默认的商品交易 CQRS 资源。
     */
    public HelidonCqrsJaxRsApplication() {
        this(CatalogRuntime.start());
    }

    /**
     * 保存当前 JAX-RS 示例需注册的商品交易资源。
     *
     * @param api 待登记的商品交易资源
     */
    HelidonCqrsJaxRsApplication(CatalogApi api) {
        DefaultCommandBus commands = new DefaultCommandBus(ImmutableList.of(CatalogCqrs.executor(api)));
        catalog = ImmutableSet.of(new CatalogTradeResource(CatalogRuntime.cqrs(api, commands)));
    }

    /**
     * 读取<code>catalog</code> 字段。
     *
     * @return <code>catalog</code> 字段
     */
    @Override
    public Set<Object> getSingletons() {
        return catalog;
    }

    /**
     * 声明由 JAX-RS 框架创建的资源、过滤器或异常映射器。
     *
     * @return 当前应用的 JAX-RS 组件类型
     */
    @Override
    public Set<Class<?>> getClasses() {
        return ImmutableSet.of(Ddd4jHelidonExceptionMapper.class, Ddd4jHelidonIllegalStateExceptionMapper.class);
    }
}
