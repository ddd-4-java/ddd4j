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
package io.ddd4j.sample.quarkus.shiro.adapter.web.resource;

import io.ddd4j.core.api.R;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.client.command.UpdateRoleCmd;
import io.ddd4j.sample.client.command.UpdateUserCmd;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;

/**
 * RBAC 管理资源（JAX-RS）：用户 / 角色 / 权限 CRUD。
 *
 * <p>REST 端点：
 * <pre>
 *   GET    /admin/users                    列出全部用户           (login + user:list)
 *   GET    /admin/users/{id}              按 ID 查询用户          (login)
 *   POST   /admin/users                    创建用户               (login + admin role)
 *   PUT    /admin/users/{id}              更新用户               (login + admin role)
 *   DELETE /admin/users/{id}              删除用户               (login + admin role + user:delete)
 *   POST   /admin/users/{id}/roles/{code}  绑定角色到用户          (login + admin role)
 *   DELETE /admin/users/{id}/roles/{code}  解除用户角色           (login + admin role)
 *
 *   GET    /admin/roles                    列出全部角色           (login)
 *   GET    /admin/roles/{code}            按编码查询角色         (login)
 *   POST   /admin/roles                    创建角色               (login + admin role)
 *   PUT    /admin/roles/{code}            更新角色               (login + admin role)
 *   DELETE /admin/roles/{code}            删除角色               (login + admin role)
 *   POST   /admin/roles/{code}/permissions/{pcode}  授予角色权限 (login + admin role)
 *   DELETE /admin/roles/{code}/permissions/{pcode}  解除角色权限 (login + admin role)
 *
 *   GET    /admin/permissions              列出全部权限           (login)
 *   POST   /admin/permissions              创建权限               (login + admin role)
 *   DELETE /admin/permissions/{code}      删除权限               (login + admin role)
 * </pre>
 *
 * <p>本类仅做 HTTP 适配 + 鉴权调用，业务逻辑全部委托 {@link RbacService}。
 * 由于 Apache Shiro 在 Quarkus 中无开箱即用的方法级注解集成，鉴权通过显式调用
 * {@link ShiroAccess#requireLogin()} / {@link ShiroAccess#requirePermission(String)} /
 * {@link ShiroAccess#requireRole(String)} 完成（与 Sa-Token 注解
 * {@code @SaCheckLogin} / {@code @SaCheckPermission} / {@code @SaCheckRole} 行为一致）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/admin")
@Produces(MediaType.APPLICATION_JSON)
public class AuthorizationResource {

    /**
     * 执行基于角色的授权与分配操作的应用服务。
     */
    @Inject
    RbacService rbacService;

    // ============ User CRUD ============

    /**
     * 静态工具：抛出 401/403 响应。
     *
     * @return 表示当前请求未通过身份验证的响应
     */
    static WebApplicationException unauthorized() {
        return new WebApplicationException(Response.status(Response.Status.UNAUTHORIZED)
                .entity(R.of(401, "unauthenticated")).build());
    }

    /**
     * 用诊断原因构造当前示例的访问拒绝结果。
     *
     * @param reason 用于响应拒绝原因的说明
     * @return 拒绝当前请求时返回的业务或 HTTP 错误
     */
    static WebApplicationException forbidden(String reason) {
        return new WebApplicationException(Response.status(Response.Status.FORBIDDEN)
                .entity(R.of(403, reason)).build());
    }

    /**
     * 列出全部用户。
     *
     * @return 用户列表
     */
    @GET
    @Path("/users")
    public R<List<User>> listUsers() {
        ShiroAccess.requireLogin();
        ShiroAccess.requirePermission("user:list");
        return R.ok(rbacService.listUsers());
    }

    /**
     * 按标识查找用户。
     *
     * @param id 资源标识
     * @return 用户
     */
    @GET
    @Path("/users/{id}")
    public R<User> findUser(@PathParam("id") String id) {
        ShiroAccess.requireLogin();
        return R.ok(rbacService.findUser(id));
    }

    /**
     * 创建用户。
     *
     * @param user 用户
     * @return 已创建的用户
     */
    @POST
    @Path("/users")
    @Consumes(MediaType.APPLICATION_JSON)
    public R<User> createUser(User user) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("user created", rbacService.createUser(user));
    }

    /**
     * 更新用户。
     *
     * @param id    资源标识
     * @param patch 用户资料变更，未提供的角色和停用状态保持原值
     * @return 已更新的用户
     */
    @PUT
    @Path("/users/{id}")
    @Consumes(MediaType.APPLICATION_JSON)
    public R<User> updateUser(@PathParam("id") String id, UpdateUserCmd patch) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("user updated", rbacService.updateUser(id, patch));
    }

    /**
     * 删除用户。
     *
     * @param id 资源标识
     * @return 删除结果
     */
    @DELETE
    @Path("/users/{id}")
    public R<Boolean> deleteUser(@PathParam("id") String id) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRoleAndPermission("admin", "user:delete");
        return R.ok("user deleted", rbacService.deleteUser(id));
    }

    // ============ Role CRUD ============

    /**
     * 为用户分配角色。
     *
     * @param id   资源标识
     * @param code 资源编码
     * @return 已更新的用户
     */
    @POST
    @Path("/users/{id}/roles/{code}")
    public R<User> assignRole(@PathParam("id") String id, @PathParam("code") String code) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("role assigned", rbacService.assignRole(id, code));
    }

    /**
     * 撤销用户角色。
     *
     * @param id   资源标识
     * @param code 资源编码
     * @return 已更新的用户
     */
    @DELETE
    @Path("/users/{id}/roles/{code}")
    public R<User> revokeRole(@PathParam("id") String id, @PathParam("code") String code) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("role revoked", rbacService.revokeRole(id, code));
    }

    /**
     * 列出全部角色。
     *
     * @return 角色列表
     */
    @GET
    @Path("/roles")
    public R<List<Role>> listRoles() {
        ShiroAccess.requireLogin();
        return R.ok(rbacService.listRoles());
    }

    /**
     * 按编码查找角色。
     *
     * @param code 资源编码
     * @return 角色
     */
    @GET
    @Path("/roles/{code}")
    public R<Role> findRole(@PathParam("code") String code) {
        ShiroAccess.requireLogin();
        return R.ok(rbacService.findRole(code));
    }

    /**
     * 创建角色。
     *
     * @param role 角色编码
     * @return 已创建的角色
     */
    @POST
    @Path("/roles")
    @Consumes(MediaType.APPLICATION_JSON)
    public R<Role> createRole(Role role) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("role created", rbacService.createRole(role));
    }

    /**
     * 更新角色。
     *
     * @param code  资源编码
     * @param patch 角色资料变更，省略权限编码时保留已有授权
     * @return 已更新的角色
     */
    @PUT
    @Path("/roles/{code}")
    @Consumes(MediaType.APPLICATION_JSON)
    public R<Role> updateRole(@PathParam("code") String code, UpdateRoleCmd patch) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("role updated", rbacService.updateRole(code, patch));
    }

    /**
     * 删除角色。
     *
     * @param code 资源编码
     * @return 删除结果
     */
    @DELETE
    @Path("/roles/{code}")
    public R<Boolean> deleteRole(@PathParam("code") String code) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("role deleted", rbacService.deleteRole(code));
    }

    // ============ Permission CRUD ============

    /**
     * 为角色授予权限。
     *
     * @param code  资源编码
     * @param pcode 权限编码
     * @return 已更新的角色
     */
    @POST
    @Path("/roles/{code}/permissions/{pcode}")
    public R<Role> grantPermission(@PathParam("code") String code, @PathParam("pcode") String pcode) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("permission granted", rbacService.grantPermission(code, pcode));
    }

    /**
     * 撤销角色权限。
     *
     * @param code  资源编码
     * @param pcode 权限编码
     * @return 已更新的角色
     */
    @DELETE
    @Path("/roles/{code}/permissions/{pcode}")
    public R<Role> revokePermission(@PathParam("code") String code, @PathParam("pcode") String pcode) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("permission revoked", rbacService.revokePermission(code, pcode));
    }

    /**
     * 列出全部权限。
     *
     * @return 权限列表
     */
    @GET
    @Path("/permissions")
    public R<List<Permission>> listPermissions() {
        ShiroAccess.requireLogin();
        return R.ok(rbacService.listPermissions());
    }

    /**
     * 创建权限。
     *
     * @param permission 权限编码
     * @return 已创建的权限
     */
    @POST
    @Path("/permissions")
    @Consumes(MediaType.APPLICATION_JSON)
    public R<Permission> createPermission(Permission permission) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("permission created", rbacService.createPermission(permission));
    }

    /**
     * 删除权限。
     *
     * @param code 资源编码
     * @return 删除结果
     */
    @DELETE
    @Path("/permissions/{code}")
    public R<Boolean> deletePermission(@PathParam("code") String code) {
        ShiroAccess.requireLogin();
        ShiroAccess.requireRole("admin");
        return R.ok("permission deleted", rbacService.deletePermission(code));
    }

}
