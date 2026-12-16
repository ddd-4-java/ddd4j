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
package io.ddd4j.sample.javalin.shiro.adapter.web.controller;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.inject.Inject;
import io.ddd4j.core.api.R;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.javalin.http.Context;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 授权管理控制器：用户 / 角色 / 权限的 CRUD。
 *
 * <p>本控制器演示 RBAC 体系下的授权元数据管理能力。
 * 所有写操作均通过 {@link SubjectKit#hasRole} / {@link SubjectKit#hasPermission} 做权限校验：
 * <ul>
 *   <li>创建/更新/删除用户 → 需要 {@code admin} 角色</li>
 *   <li>创建/更新/删除角色 → 需要 {@code admin} 角色</li>
 *   <li>创建/删除权限 → 需要 {@code admin} 角色</li>
 * </ul>
 *
 * <p>路由注册在 {@link io.ddd4j.sample.javalin.shiro.JavalinShiroApplication} 中完成。
 *
 * <p>本控制器与 {@code ddd4j-sample-javalin-satoken} 的 AuthorizationController 业务代码<b>完全一致</b>，
 * 仅 HTTP 适配层（Javalin lambda）适配不同框架。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class AuthorizationController {

    /**
     * 执行基于角色的授权与分配操作的应用服务。
     */
    private final RbacService rbacService;

    /**
     * 创建授权控制器。
     *
     * @param rbacService RBAC 服务
     */
    @Inject
    public AuthorizationController(RbacService rbacService) {
        this.rbacService = rbacService;
    }

    // ============================ User CRUD ============================

    /**
     * 数组 → Set 转换（保留顺序）。
     *
     * @param arr 待转换的数组
     * @return 数组中的不同元素组成的集合
     */
    private static Set<String> toSet(String[] arr) {
        if (Objects.isNull(arr)) {
            return new LinkedHashSet<>();
        }
        Set<String> set = new LinkedHashSet<>();
        for (String s : arr) {
            set.add(s);
        }
        return set;
    }

    /**
     * 把账号实体映射为不含口令的对外结果。
     *
     * @param user 待保存或对外返回的账号实体
     * @return 账号展示对象
     */
    private static UserView toUserView(User user) {
        return new UserView(user.getId(), user.getDisplayName(),
                new LinkedHashSet<>(user.getRoleCodes()),
                new LinkedHashSet<>(user.directPermissions()));
    }

    /**
     * 把角色实体及其分配权限映射为对外结果。
     *
     * @param role 待保存或对外返回的角色实体
     * @return 角色展示对象
     */
    private static RoleView toRoleView(Role role) {
        return new RoleView(role.getCode(), role.getDisplayName(), new LinkedHashSet<>(role.getPermissionCodes()));
    }

    /**
     * 把权限实体映射为对外返回的权限说明。
     *
     * @param permission 待保存或对外返回的权限实体
     * @return 权限展示对象
     */
    private static PermissionView toPermissionView(Permission permission) {
        return new PermissionView(permission.getCode(), permission.getDescription());
    }

    /**
     * GET /auth/users —— 查询用户列表（需要 user:list 权限）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void listUsers(Context ctx) {
        if (!SubjectKit.hasPermission("user:list")) {
            ctx.status(403).json(R.of(403, "forbidden: requires user:list"));
            return;
        }
        Collection<User> users = rbacService.listUsers();
        ctx.json(R.ok(users.stream().map(AuthorizationController::toUserView).collect(Collectors.toList())));
    }

    // ============================ Role CRUD ============================

    /**
     * GET /auth/users/{id} —— 查询单个用户。
     *
     * @param ctx Javalin 请求上下文
     */
    public void getUser(Context ctx) {
        if (!SubjectKit.hasPermission("user:list")) {
            ctx.status(403).json(R.of(403, "forbidden: requires user:list"));
            return;
        }
        String loginId = ctx.pathParam("id");
        User user = rbacService.findByLoginId(loginId);
        ctx.json(R.ok(toUserView(user)));
    }

    /**
     * POST /auth/users —— 创建用户（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void createUser(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        CreateUserRequest req = ctx.bodyAsClass(CreateUserRequest.class);
        User user = rbacService.createUser(
                req.loginId(),
                req.password(),
                req.displayName(),
                toSet(req.roles()),
                toSet(req.permissions()));
        ctx.status(201).json(R.ok("user created", toUserView(user)));
    }

    /**
     * PUT /auth/users/{id} —— 更新用户（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void updateUser(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String loginId = ctx.pathParam("id");
        UpdateUserRequest req = ctx.bodyAsClass(UpdateUserRequest.class);
        User user = rbacService.updateUser(
                loginId,
                req.displayName(),
                req.password(),
                Objects.nonNull(req.roles()) ? toSet(req.roles()) : null,
                Objects.nonNull(req.permissions()) ? toSet(req.permissions()) : null);
        ctx.json(R.ok("user updated", toUserView(user)));
    }

    /**
     * DELETE /auth/users/{id} —— 删除用户（需要 admin 角色 + user:delete 权限组合）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void deleteUser(Context ctx) {
        // 组合校验：必须同时拥有 admin 角色 + user:delete 权限
        if (!SubjectKit.hasRole("admin") || !SubjectKit.hasPermission("user:delete")) {
            ctx.status(403).json(R.of(403, "forbidden: requires admin role and user:delete permission"));
            return;
        }
        String loginId = ctx.pathParam("id");
        if (!rbacService.deleteUser(loginId)) {
            throw new NoSuchElementException("user not found: " + loginId);
        }
        ctx.json(R.ok("user deleted", Collections.singletonMap("loginId", loginId)));
    }

    // ============================ Permission CRUD ============================

    /**
     * GET /auth/roles —— 查询角色列表（需要 role:list 权限）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void listRoles(Context ctx) {
        if (!SubjectKit.hasPermission("role:list")) {
            ctx.status(403).json(R.of(403, "forbidden: requires role:list"));
            return;
        }
        Collection<Role> roles = rbacService.listRoles();
        ctx.json(R.ok(roles.stream().map(AuthorizationController::toRoleView).collect(Collectors.toList())));
    }

    /**
     * POST /auth/roles —— 创建角色（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void createRole(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        CreateRoleRequest req = ctx.bodyAsClass(CreateRoleRequest.class);
        Role role = rbacService.createRole(req.code(), req.name(), toSet(req.permissions()));
        ctx.status(201).json(R.ok("role created", toRoleView(role)));
    }

    /**
     * PUT /auth/roles/{code} —— 更新角色（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void updateRole(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String code = ctx.pathParam("code");
        UpdateRoleRequest req = ctx.bodyAsClass(UpdateRoleRequest.class);
        Role role = rbacService.updateRole(code, req.name(),
                Objects.nonNull(req.permissions()) ? toSet(req.permissions()) : null);
        ctx.json(R.ok("role updated", toRoleView(role)));
    }

    // ============================ 私有工具方法 ============================

    /**
     * DELETE /auth/roles/{code} —— 删除角色（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void deleteRole(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String code = ctx.pathParam("code");
        if (!rbacService.deleteRole(code)) {
            throw new NoSuchElementException("role not found: " + code);
        }
        ctx.json(R.ok("role deleted", Collections.singletonMap("code", code)));
    }

    /**
     * GET /auth/permissions —— 查询权限列表（需要 permission:list 权限）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void listPermissions(Context ctx) {
        if (!SubjectKit.hasPermission("permission:list")) {
            ctx.status(403).json(R.of(403, "forbidden: requires permission:list"));
            return;
        }
        Collection<Permission> perms = rbacService.listPermissions();
        ctx.json(R.ok(perms.stream().map(AuthorizationController::toPermissionView).collect(Collectors.toList())));
    }

    /**
     * POST /auth/permissions —— 创建权限（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void createPermission(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        CreatePermissionRequest req = ctx.bodyAsClass(CreatePermissionRequest.class);
        Permission perm = rbacService.createPermission(req.code(), req.description());
        ctx.status(201).json(R.ok("permission created", toPermissionView(perm)));
    }

    /**
     * DELETE /auth/permissions/{code} —— 删除权限（需要 admin 角色）。
     *
     * @param ctx Javalin 请求上下文
     */
    public void deletePermission(Context ctx) {
        if (!requireAdmin(ctx)) {
            return;
        }
        String code = ctx.pathParam("code");
        if (!rbacService.deletePermission(code)) {
            throw new NoSuchElementException("permission not found: " + code);
        }
        ctx.json(R.ok("permission deleted", Collections.singletonMap("code", code)));
    }

    /**
     * 校验当前会话是否为 admin 角色，否则直接返回 403 响应。
     *
     * @param ctx 用于读取认证上下文的当前请求
     * @return 当前主体拥有管理员角色时返回 true，拒绝请求后返回 false
     */
    private boolean requireAdmin(Context ctx) {
        if (!SubjectKit.hasRole("admin")) {
            ctx.status(403).json(R.of(403, "forbidden: requires admin role"));
            return false;
        }
        return true;
    }

    // ============================ DTO 视图对象 ============================

    /**
     * 创建用户请求。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    public static class CreateUserRequest {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 用来识别账号的登录标识。
         */
        private String loginId;

        /**
         * 当前登录或账号创建请求提供的口令。
         */
        @ToString.Exclude
        private String password;

        /**
         * 账号在示例接口中使用的显示名称。
         */
        private String displayName;

        /**
         * 当前账号持有或待分配的角色编码。
         */
        private String[] roles;

        /**
         * 当前角色或主体关联的权限编码。
         */
        private String[] permissions;

        /**
         * 创建创建用户请求。
         *
         * @param loginId     登录标识
         * @param password    密码
         * @param displayName 显示名称
         * @param roles       角色编码集合
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public CreateUserRequest(@JsonProperty("loginId") String loginId, @JsonProperty("password") String password, @JsonProperty("displayName") String displayName, @JsonProperty("roles") String[] roles, @JsonProperty("permissions") String[] permissions) {
            this.loginId = loginId;
            this.password = password;
            this.displayName = displayName;
            this.roles = roles;
            this.permissions = permissions;
        }

        /**
         * 读取登录标识。
         *
         * @return 登录标识
         */
        @JsonProperty("loginId")
        public String loginId() {
            return loginId;
        }

        /**
         * 读取密码。
         *
         * @return 密码
         */
        @JsonProperty("password")
        public String password() {
            return password;
        }

        /**
         * 读取显示名称。
         *
         * @return 显示名称
         */
        @JsonProperty("displayName")
        public String displayName() {
            return displayName;
        }

        /**
         * 读取角色编码集合。
         *
         * @return 角色编码集合
         */
        @JsonProperty("roles")
        public String[] roles() {
            return roles;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public String[] permissions() {
            return permissions;
        }

    }

    /**
     * 更新用户请求。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    public static class UpdateUserRequest {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 账号在示例接口中使用的显示名称。
         */
        private String displayName;

        /**
         * 当前登录或账号创建请求提供的口令。
         */
        @ToString.Exclude
        private String password;

        /**
         * 当前账号持有或待分配的角色编码。
         */
        private String[] roles;

        /**
         * 当前角色或主体关联的权限编码。
         */
        private String[] permissions;

        /**
         * 创建更新用户请求。
         *
         * @param displayName 显示名称
         * @param password    密码
         * @param roles       角色编码集合
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public UpdateUserRequest(@JsonProperty("displayName") String displayName, @JsonProperty("password") String password, @JsonProperty("roles") String[] roles, @JsonProperty("permissions") String[] permissions) {
            this.displayName = displayName;
            this.password = password;
            this.roles = roles;
            this.permissions = permissions;
        }

        /**
         * 读取显示名称。
         *
         * @return 显示名称
         */
        @JsonProperty("displayName")
        public String displayName() {
            return displayName;
        }

        /**
         * 读取密码。
         *
         * @return 密码
         */
        @JsonProperty("password")
        public String password() {
            return password;
        }

        /**
         * 读取角色编码集合。
         *
         * @return 角色编码集合
         */
        @JsonProperty("roles")
        public String[] roles() {
            return roles;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public String[] permissions() {
            return permissions;
        }

    }

    /**
     * 创建角色请求。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    public static class CreateRoleRequest {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前请求或结果使用的业务编码。
         */
        private String code;

        /**
         * 当前请求或结果使用的显示名称。
         */
        private String name;

        /**
         * 当前角色或主体关联的权限编码。
         */
        private String[] permissions;

        /**
         * 创建创建角色请求。
         *
         * @param code        编码
         * @param name        名称
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public CreateRoleRequest(@JsonProperty("code") String code, @JsonProperty("name") String name, @JsonProperty("permissions") String[] permissions) {
            this.code = code;
            this.name = name;
            this.permissions = permissions;
        }

        /**
         * 读取编码。
         *
         * @return 编码
         */
        @JsonProperty("code")
        public String code() {
            return code;
        }

        /**
         * 读取名称。
         *
         * @return 名称
         */
        @JsonProperty("name")
        public String name() {
            return name;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public String[] permissions() {
            return permissions;
        }

    }

    /**
     * 更新角色请求。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    public static class UpdateRoleRequest {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前请求或结果使用的显示名称。
         */
        private String name;

        /**
         * 当前角色或主体关联的权限编码。
         */
        private String[] permissions;

        /**
         * 创建更新角色请求。
         *
         * @param name        名称
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public UpdateRoleRequest(@JsonProperty("name") String name, @JsonProperty("permissions") String[] permissions) {
            this.name = name;
            this.permissions = permissions;
        }

        /**
         * 读取名称。
         *
         * @return 名称
         */
        @JsonProperty("name")
        public String name() {
            return name;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public String[] permissions() {
            return permissions;
        }

    }

    /**
     * 创建权限请求。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    public static class CreatePermissionRequest {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前请求或结果使用的业务编码。
         */
        private String code;

        /**
         * 当前角色或权限定义的说明。
         */
        private String description;

        /**
         * 创建创建权限请求。
         *
         * @param code        编码
         * @param description 描述
         */
        @JsonCreator()
        public CreatePermissionRequest(@JsonProperty("code") String code, @JsonProperty("description") String description) {
            this.code = code;
            this.description = description;
        }

        /**
         * 读取编码。
         *
         * @return 编码
         */
        @JsonProperty("code")
        public String code() {
            return code;
        }

        /**
         * 读取描述。
         *
         * @return 描述
         */
        @JsonProperty("description")
        public String description() {
            return description;
        }

    }

    /**
     * 用户视图。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public final static class UserView {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 用来识别账号的登录标识。
         */
        private final String loginId;

        /**
         * 账号在示例接口中使用的显示名称。
         */
        private final String displayName;

        /**
         * 当前账号持有或待分配的角色编码。
         */
        private final Set<String> roles;

        /**
         * 对外返回的账号权限编码集合。
         */
        private final Set<String> permissions;

        /**
         * 创建用户视图。
         *
         * @param loginId     登录标识
         * @param displayName 显示名称
         * @param roles       角色编码集合
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public UserView(@JsonProperty("loginId") String loginId, @JsonProperty("displayName") String displayName, @JsonProperty("roles") Set<String> roles, @JsonProperty("permissions") Set<String> permissions) {
            this.loginId = loginId;
            this.displayName = displayName;
            this.roles = roles;
            this.permissions = permissions;
        }

        /**
         * 获取登录标识。
         *
         * @return 登录标识
         */
        public String getLoginId() {
            return loginId;
        }

        /**
         * 获取显示名称。
         *
         * @return 显示名称
         */
        public String getDisplayName() {
            return displayName;
        }

        /**
         * 获取角色编码集合。
         *
         * @return 角色编码集合
         */
        public Set<String> getRoles() {
            return roles;
        }

        /**
         * 获取权限编码集合。
         *
         * @return 权限编码集合
         */
        public Set<String> getPermissions() {
            return permissions;
        }

        /**
         * 读取登录标识。
         *
         * @return 登录标识
         */
        @JsonProperty("loginId")
        public String loginId() {
            return loginId;
        }

        /**
         * 读取显示名称。
         *
         * @return 显示名称
         */
        @JsonProperty("displayName")
        public String displayName() {
            return displayName;
        }

        /**
         * 读取角色编码集合。
         *
         * @return 角色编码集合
         */
        @JsonProperty("roles")
        public Set<String> roles() {
            return roles;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public Set<String> permissions() {
            return permissions;
        }

        /**
         * 根据<code>loginId</code>、<code>displayName</code>、<code>roles</code>、<code>permissions</code>比较对象的值是否相等。
         *
         * <p>只比较运行时类型相同的对象。</p>
         *
         * @param obj 用来比较或转换的输入对象
         * @return 对象满足此实现的相等条件时为真
         */
        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (Objects.isNull(obj) || getClass() != obj.getClass()) {
                return false;
            }
            UserView other = (UserView) obj;
            return Objects.equals(this.loginId, other.loginId) && Objects.equals(this.displayName, other.displayName) && Objects.equals(this.roles, other.roles) && Objects.equals(this.permissions, other.permissions);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            int result = 1;
            result = 59 * result + (Objects.isNull(loginId) ? 43 : loginId.hashCode());
            result = 59 * result + (Objects.isNull(displayName) ? 43 : displayName.hashCode());
            result = 59 * result + (Objects.isNull(roles) ? 43 : roles.hashCode());
            result = 59 * result + (Objects.isNull(permissions) ? 43 : permissions.hashCode());
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>loginId</code>、<code>displayName</code>、<code>roles</code>、<code>permissions</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "AuthorizationController.UserView(loginId=" + loginId + ", displayName=" + displayName + ", roles=" + roles + ", permissions=" + permissions + ")";
        }
    }

    /**
     * 角色视图。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public final static class RoleView {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前请求或结果使用的业务编码。
         */
        private final String code;

        /**
         * 当前请求或结果使用的显示名称。
         */
        private final String name;

        /**
         * 对外返回的角色权限编码集合。
         */
        private final Set<String> permissions;

        /**
         * 创建角色视图。
         *
         * @param code        编码
         * @param name        名称
         * @param permissions 权限编码集合
         */
        @JsonCreator()
        public RoleView(@JsonProperty("code") String code, @JsonProperty("name") String name, @JsonProperty("permissions") Set<String> permissions) {
            this.code = code;
            this.name = name;
            this.permissions = permissions;
        }

        /**
         * 获取角色编码。
         *
         * @return 角色编码
         */
        public String getCode() {
            return code;
        }

        /**
         * 获取角色名称。
         *
         * @return 角色名称
         */
        public String getName() {
            return name;
        }

        /**
         * 获取权限编码集合。
         *
         * @return 权限编码集合
         */
        public Set<String> getPermissions() {
            return permissions;
        }

        /**
         * 读取编码。
         *
         * @return 编码
         */
        @JsonProperty("code")
        public String code() {
            return code;
        }

        /**
         * 读取名称。
         *
         * @return 名称
         */
        @JsonProperty("name")
        public String name() {
            return name;
        }

        /**
         * 读取权限编码集合。
         *
         * @return 权限编码集合
         */
        @JsonProperty("permissions")
        public Set<String> permissions() {
            return permissions;
        }

        /**
         * 根据<code>code</code>、<code>name</code>、<code>permissions</code>比较对象的值是否相等。
         *
         * <p>只比较运行时类型相同的对象。</p>
         *
         * @param obj 用来比较或转换的输入对象
         * @return 对象满足此实现的相等条件时为真
         */
        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (Objects.isNull(obj) || getClass() != obj.getClass()) {
                return false;
            }
            RoleView other = (RoleView) obj;
            return Objects.equals(this.code, other.code) && Objects.equals(this.name, other.name) && Objects.equals(this.permissions, other.permissions);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            int result = 1;
            result = 59 * result + (Objects.isNull(code) ? 43 : code.hashCode());
            result = 59 * result + (Objects.isNull(name) ? 43 : name.hashCode());
            result = 59 * result + (Objects.isNull(permissions) ? 43 : permissions.hashCode());
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>code</code>、<code>name</code>、<code>permissions</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "AuthorizationController.RoleView(code=" + code + ", name=" + name + ", permissions=" + permissions + ")";
        }
    }

    /**
     * 权限视图。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public final static class PermissionView {

        /**
         * Java 序列化版本标识。
         */
        private static final long serialVersionUID = 0L;

        /**
         * 当前请求或结果使用的业务编码。
         */
        private final String code;

        /**
         * 对外返回的权限描述。
         */
        private final String description;

        /**
         * 创建权限视图。
         *
         * @param code        编码
         * @param description 描述
         */
        @JsonCreator()
        public PermissionView(@JsonProperty("code") String code, @JsonProperty("description") String description) {
            this.code = code;
            this.description = description;
        }

        /**
         * 获取权限编码。
         *
         * @return 权限编码
         */
        public String getCode() {
            return code;
        }

        /**
         * 获取权限描述。
         *
         * @return 权限描述
         */
        public String getDescription() {
            return description;
        }

        /**
         * 读取编码。
         *
         * @return 编码
         */
        @JsonProperty("code")
        public String code() {
            return code;
        }

        /**
         * 读取描述。
         *
         * @return 描述
         */
        @JsonProperty("description")
        public String description() {
            return description;
        }

        /**
         * 根据<code>code</code>、<code>description</code>比较对象的值是否相等。
         *
         * <p>只比较运行时类型相同的对象。</p>
         *
         * @param obj 用来比较或转换的输入对象
         * @return 对象满足此实现的相等条件时为真
         */
        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (Objects.isNull(obj) || getClass() != obj.getClass()) {
                return false;
            }
            PermissionView other = (PermissionView) obj;
            return Objects.equals(this.code, other.code) && Objects.equals(this.description, other.description);
        }

        /**
         * 计算与对象相等条件一致的哈希值。
         *
         * @return 由参与相等比较的状态计算出的哈希值
         */
        @Override
        public int hashCode() {
            int result = 1;
            result = 59 * result + (Objects.isNull(code) ? 43 : code.hashCode());
            result = 59 * result + (Objects.isNull(description) ? 43 : description.hashCode());
            return result;
        }

        /**
         * 生成用于调试和日志的对象描述，包含<code>code</code>、<code>description</code>。
         *
         * @return 表示当前对象状态的字符串
         */
        @Override
        public String toString() {
            return "AuthorizationController.PermissionView(code=" + code + ", description=" + description + ")";
        }
    }

}
