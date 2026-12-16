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

import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.bootstrap.rbac.RbacConfig;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

/**
 * 将共享 RBAC 仓储和服务绑定到当前 Quarkus 应用，启动时初始化样例数据。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApplicationScoped
public class RbacLifecycle {

    @Produces
    @Singleton
    final InMemoryUserRepository users = new InMemoryUserRepository();

    @Produces
    @Singleton
    final InMemoryRoleRepository roles = new InMemoryRoleRepository();

    @Produces
    @Singleton
    final InMemoryPermissionRepository permissions = new InMemoryPermissionRepository();

    @Produces
    @Singleton
    final RbacService service = new RbacService(users, roles, permissions);

    private SubjectDataProvider previousData;

    void onStart(@Observes StartupEvent event) {
        previousData = SubjectKit.dataProvider;
        reset();
    }

    /**
     * 清空当前应用的授权仓储，恢复按编码授权的初始数据。
     */
    public synchronized void reset() {
        RbacConfig.reset(users, roles, permissions);
        SubjectKit.setDataProvider(service);
    }

    void onStop(@Observes ShutdownEvent event) {
        if (SubjectKit.dataProvider == service) {
            SubjectKit.setDataProvider(previousData);
        }
    }
}
