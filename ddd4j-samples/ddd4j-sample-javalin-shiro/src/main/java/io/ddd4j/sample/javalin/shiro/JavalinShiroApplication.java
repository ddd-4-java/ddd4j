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
package io.ddd4j.sample.javalin.shiro;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.google.common.collect.ImmutableMap;
import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Module;
import io.ddd4j.core.api.R;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.guice.module.GuiceDddModule;
import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.bootstrap.CatalogRuntime;
import io.ddd4j.sample.bootstrap.rbac.RbacConfig;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import io.ddd4j.sample.javalin.shiro.adapter.web.controller.AuthenticationController;
import io.ddd4j.sample.javalin.shiro.adapter.web.controller.AuthorizationController;
import io.ddd4j.sample.javalin.shiro.adapter.web.route.CatalogTradeRoutes;
import io.ddd4j.sample.javalin.shiro.config.AuthConfig;
import io.ddd4j.sample.javalin.shiro.config.AuthModule;
import io.javalin.Javalin;
import io.javalin.apibuilder.ApiBuilder;
import io.javalin.plugin.json.JavalinJackson;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jetty.servlet.FilterHolder;

import javax.servlet.DispatcherType;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Javalin + Guice + Apache Shiro + RBAC 鉴权 + DDD 业务示例启动类。
 *
 * <p>Guice 注入共享的授权服务。宿主注册认证、授权管理与交易路由，
 * 在请求结束时恢复主体和线程上下文，独立商品演示不在启动时注册仓储。</p>
 *
 * <p>应用和 Shiro Realm 共用同一份授权服务。Realm 由本次运行的安全管理器持有，
 * 原生会话绑定和恢复由 {@code NativeAuthLifecycle} 管理。</p>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public class JavalinShiroApplication {

    /**
     * Javalin 监听端口
     */
    public static final int PORT = 7000;

    /**
     * 启动 Javalin Shiro 示例。
     *
     * @param args 命令行参数
     */
    public static void main(String[] args) {
        start(Integer.getInteger("sample.port", PORT));
    }

    /**
     * 在指定端口启动示例 HTTP 服务。
     *
     * @param port HTTP 端口
     * @return 可关闭的真实应用
     */
    public static Application start(int port) {
        return start(port, ignored -> {
        }, config -> {
        }, CatalogRuntime.start());
    }

    /**
     * 组装原生认证过滤器和商品交易路由，然后启动 Javalin。
     *
     * @param port      当前 HTTP 示例要监听的端口
     * @param observer  观察请求结束后原生认证上下文的回调
     * @param configure 调整 Javalin 启动配置的回调
     * @param catalog   当前商品交易入口
     * @return 已启动的 Javalin 认证示例
     */
    static Application start(int port, Consumer<Optional<String>> observer,
                             Consumer<io.javalin.Javalin> configure, CatalogEndpoints catalog) {
        // ==================== 1. 初始化 RBAC + Shiro SecurityManager ====================
        // 先构造 RBAC 仓储和种子数据（Shiro 与 Guice 共享同一份数据）
        InMemoryUserRepository userRepository = new InMemoryUserRepository();
        InMemoryRoleRepository roleRepository = new InMemoryRoleRepository();
        InMemoryPermissionRepository permissionRepository = new InMemoryPermissionRepository();
        RbacService rbacService = new RbacService(userRepository, roleRepository, permissionRepository);
        RbacConfig.initSeedData(rbacService);

        // 初始化 Shiro SecurityManager（基于 RBAC Realm）
        NativeAuthLifecycle lifecycle = new NativeAuthLifecycle(new org.apache.shiro.mgt.DefaultSecurityManager(
                new AuthConfig.RbacRealm(rbacService)), observer);
        try {

            // ==================== 2. 创建 Guice 注入器（共享 RBAC 仓储）====================
            Module authModule = new AuthModule(userRepository, roleRepository, permissionRepository, rbacService);
            Injector injector = Guice.createInjector(GuiceDddModule.basic(), authModule, new com.google.inject.AbstractModule() {
                @Override
                protected void configure() {
                    bind(Subject.class).toInstance(new io.ddd4j.auth.shiro.subject.ShiroSubject());
                }
            });
            lifecycle.attach(injector);


            // ==================== 4. 获取 RBAC 控制器与 Resource 实例 ====================
            AuthenticationController authController = injector.getInstance(AuthenticationController.class);
            AuthorizationController authzController = injector.getInstance(AuthorizationController.class);

            // ==================== 5. 启动 Javalin 并注册路由 ====================
            Javalin app = Javalin.create(javalinConfig -> {
                javalinConfig.showJavalinBanner = false;
                javalinConfig.accessManager((handler, ctx, roles) -> {
                    lifecycle.authenticateOrder(ctx);
                    if (ctx.status() >= 400) {
                        return;
                    }
                    lifecycle.authorizeMatchedOrder(ctx);
                    if (ctx.status() < 400) {
                        handler.handle(ctx);
                    }
                });
                javalinConfig.jsonMapper(new JavalinJackson(JsonMapper.builder().findAndAddModules().build()));
                javalinConfig.configureServletContextHandler(context -> context.addFilter(
                        new FilterHolder(lifecycle), "/*", EnumSet.of(DispatcherType.REQUEST, DispatcherType.ASYNC)));
            });
            app.error(404, lifecycle::authenticateOrder);
            app.error(405, lifecycle::authenticateOrder);
            configure.accept(app);
            app.exception(Exception.class, (failure, ctx) -> ctx.status(500).json(
                        io.ddd4j.core.api.R.of(500, failure.getMessage())));
            app.routes(() -> {
                CatalogTradeRoutes.register(catalog);
                // ========== Authentication 路由 ==========
                ApiBuilder.post("/auth/login", authController::login);
                ApiBuilder.post("/auth/logout", authController::logout);
                ApiBuilder.get("/auth/me", authController::me);
                ApiBuilder.get("/auth/check/permission", authController::checkPermission);
                ApiBuilder.get("/auth/check/role", authController::checkRole);
                ApiBuilder.post("/auth/kickout", authController::kickout);
                ApiBuilder.get("/auth/status", authController::status);

                // ========== Authorization 路由（RBAC 管理） ==========
                // User CRUD
                ApiBuilder.get("/auth/users", authzController::listUsers);
                ApiBuilder.get("/auth/users/{id}", authzController::getUser);
                ApiBuilder.post("/auth/users", authzController::createUser);
                ApiBuilder.put("/auth/users/{id}", authzController::updateUser);
                ApiBuilder.delete("/auth/users/{id}", authzController::deleteUser);

                // Role CRUD
                ApiBuilder.get("/auth/roles", authzController::listRoles);
                ApiBuilder.post("/auth/roles", authzController::createRole);
                ApiBuilder.put("/auth/roles/{code}", authzController::updateRole);
                ApiBuilder.delete("/auth/roles/{code}", authzController::deleteRole);

                // Permission CRUD
                ApiBuilder.get("/auth/permissions", authzController::listPermissions);
                ApiBuilder.post("/auth/permissions", authzController::createPermission);
                ApiBuilder.delete("/auth/permissions/{code}", authzController::deletePermission);

                // ========== 业务接口鉴权示范 ==========
                // POST /auth/orders/{id}/pay —— 业务接口 + 鉴权（order:pay 权限）
                ApiBuilder.post("/auth/orders/{id}/pay", ctx -> {
                    if (!SubjectKit.hasPermission("order:pay")) {
                        ctx.status(403).json(R.of(403, "forbidden: requires order:pay permission"));
                        return;
                    }
                    String id = ctx.pathParam("id");
                    ctx.json(R.ok("order pay authorized", ImmutableMap.of(
                            "orderId", id,
                            "byUser", String.valueOf(SubjectKit.getLoginId()))));
                });

                // Order 路由（通过 EndpointGroup 暴露）

            });

            lifecycle.attach(app);
            app.start(port);
            log.info("Javalin + Shiro + RBAC 鉴权 + DDD 业务示例启动于 http://localhost:{}", PORT);
            return new Application(lifecycle);
        } catch (RuntimeException | Error failure) {
            try {
                lifecycle.close();
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != failure) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /**
     * 可关闭的实际 Javalin/Guice 应用句柄。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Application implements AutoCloseable {
        /**
         * 当前示例拥有和关闭原生认证资源的生命周期组件。
         */
        private final NativeAuthLifecycle lifecycle;

        /**
         * 把认证生命周期关联到可停止的 Javalin 应用包装器。
         *
         * @param lifecycle 由当前应用持有并在关闭时回收的认证生命周期
         */
        private Application(NativeAuthLifecycle lifecycle) {
            this.lifecycle = lifecycle;
        }

        /**
         * 获取实际 HTTP 应用。
         *
         * @return 实际 HTTP 应用
         */
        public Javalin app() {
            return lifecycle.app();
        }

        /**
         * 结束当前组件持有的资源。
         *
         * <p>此实现调用 <code>lifecycle.close()</code>。</p>
         */
        @Override
        public void close() {
            lifecycle.close();
        }
    }

    // ==================== 示例 SPI 实现（仅本示例使用） ====================

    /**
     * 空操作的领域事件发布器：仅记录事件日志，不做真实投递（示例用）。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private static class NoOpDomainEventPublisher implements DomainEventPublisher {
        /**
         * 发布数据。
         *
         * @param <ID>  类型参数。
         * @param event 事件消息。
         */
        @Override
        public <ID extends io.ddd4j.core.ddd.event.EntityId> void publish(
                io.ddd4j.core.ddd.event.DomainEvent<ID> event) {
            if (Objects.isNull(event)) {
                return;
            }
            log.info("[DomainEvent] {}", event.getClass().getSimpleName());
        }

        /**
         * publishAll() 方法。
         *
         * @param <ID>   类型参数。
         * @param events 领域事件集合。
         */
        @Override
        public <ID extends io.ddd4j.core.ddd.event.EntityId> void publishAll(
                java.util.Collection<io.ddd4j.core.ddd.event.DomainEvent<ID>> events) {
            if (Objects.nonNull(events)) {
                events.forEach(this::publish);
            }
        }
    }

}
