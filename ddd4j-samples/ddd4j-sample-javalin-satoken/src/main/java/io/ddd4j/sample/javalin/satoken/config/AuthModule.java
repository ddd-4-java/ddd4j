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
package io.ddd4j.sample.javalin.satoken.config;

import com.google.inject.AbstractModule;
import com.google.inject.Singleton;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.sample.adapter.http.javalin.goods.GoodsQueryResource;
import io.ddd4j.sample.adapter.http.javalin.goods.GoodsResource;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.domain.rbac.repository.PermissionRepository;
import io.ddd4j.sample.domain.rbac.repository.RoleRepository;
import io.ddd4j.sample.domain.rbac.repository.UserRepository;
import io.ddd4j.sample.infrastructure.goods.InMemoryGoodsSpuRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import io.ddd4j.sample.javalin.satoken.adapter.web.controller.AuthenticationController;
import io.ddd4j.sample.javalin.satoken.adapter.web.controller.AuthorizationController;

/**
 * RBAC + 业务 Guice 模块：注册权限数据源与所有业务服务/资源绑定。
 *
 * <p>Javalin 没有 DI 容器，使用 Google Guice 代替 Spring @Configuration / CDI @ApplicationScoped。
 * RBAC 业务代码（User/Role/Permission/Repository/Service）与 Spring 示例完全一致，
 * 仅路由层（Controller）采用 Javalin {@link io.javalin.apibuilder.ApiBuilder} 风格。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class AuthModule extends AbstractModule {

    /**
     * 为当前认证示例安装用户、角色、权限及主体相关 Guice 绑定。
     */
    @Override
    protected void configure() {
        // ========================= RBAC 模块 =========================
        InMemoryUserRepository userRepository = new InMemoryUserRepository();
        InMemoryRoleRepository roleRepository = new InMemoryRoleRepository();
        InMemoryPermissionRepository permissionRepository = new InMemoryPermissionRepository();

        // 暴露仓储接口到具体实现
        bind(UserRepository.class).toInstance(userRepository);
        bind(RoleRepository.class).toInstance(roleRepository);
        bind(PermissionRepository.class).toInstance(permissionRepository);

        RbacService rbacService = new RbacService(userRepository, roleRepository, permissionRepository);
        bind(RbacService.class).toInstance(rbacService);

        // 注册 SubjectDataProvider：RbacService 本身实现了 SubjectDataProvider
        SubjectDataProvider subjectDataProvider = rbacService;
        bind(SubjectDataProvider.class).toInstance(subjectDataProvider);

        // 绑定 RBAC 控制器
        bind(AuthenticationController.class);
        bind(AuthorizationController.class);


        // ========================= GoodsSpu 模块 =========================
        bind(GoodsSpuRepository.class).to(InMemoryGoodsSpuRepository.class).in(Singleton.class);
        bind(GoodsResource.class);
        bind(GoodsQueryResource.class);

    }

    @com.google.inject.Provides
    @Singleton
    GoodsApplicationService goodsService(GoodsSpuRepository repository) {
        return new GoodsApplicationService(repository);
    }
}
