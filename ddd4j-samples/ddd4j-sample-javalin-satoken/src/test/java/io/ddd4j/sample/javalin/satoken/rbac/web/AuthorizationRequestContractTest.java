package io.ddd4j.sample.javalin.satoken.rbac.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.javalin.satoken.adapter.web.controller.AuthorizationController;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 通过 <code>mapper.readValue()</code>、<code>request.userId()</code>、<code>request.username()</code> 验证 <code>AuthorizationRequestContract</code> 的运行行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class AuthorizationRequestContractTest {

    /**
     * 调用 <code>constructed.hashCode()</code>、<code>bean.hashCode()</code>、<code>Modifier.isFinal()</code> 执行当前夹具操作。
     *
     * @param bean        传给 <code>assertEquals()</code> 的 <code>Object</code> 输入
     * @param constructed 传给 <code>assertEquals()</code> 的 <code>Object</code> 输入
     */
    private static void valueContract(Object bean, Object constructed) {
        assertEquals(constructed, bean);
        assertEquals(constructed.hashCode(), bean.hashCode());
        assertFalse(Modifier.isFinal(bean.getClass().getModifiers()));
    }

    /**
     * 验证<code>request.userId()</code> 等于 <code>"u1"</code>，<code>request.username()</code> 等于 <code>"alice"</code>，<code>mapper.readValue(mapper.writeValueAsString(request), AuthorizationController.CreateUserRequest.class)</code> 等于 <code>request</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void createUserRequestRetainsJsonFieldContract() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        AuthorizationController.CreateUserRequest request = mapper.readValue(
                "{\"userId\":\"u1\",\"username\":\"alice\",\"password\":\"secret\",\"realName\":\"Alice\"}",
                AuthorizationController.CreateUserRequest.class);
        assertEquals("u1", request.userId());
        assertEquals("alice", request.username());
        assertEquals("secret", request.password());
        assertEquals("Alice", request.realName());
        assertEquals(request, mapper.readValue(mapper.writeValueAsString(request),
                AuthorizationController.CreateUserRequest.class));
    }

    /**
     * 验证<code>create.userId()</code> 等于 <code>create.getUserId()</code>，<code>create.username()</code> 等于 <code>create.getUsername()</code>，<code>update.toString().contains("new-secret")</code>为假。
     */
    @Test
    void userRequestsRetainBeanAndComponentContracts() {
        AuthorizationController.CreateUserRequest create = new AuthorizationController.CreateUserRequest();
        create.setUserId("u1");
        create.setUsername("alice");
        create.setPassword("secret");
        create.setRealName("Alice");
        assertEquals(create.getUserId(), create.userId());
        assertEquals(create.getUsername(), create.username());
        assertEquals(create.getPassword(), create.password());
        assertEquals(create.getRealName(), create.realName());
        valueContract(create, new AuthorizationController.CreateUserRequest("u1", "alice", "secret", "Alice"));
        assertFalse(create.toString().contains("secret"));

        User.Status status = User.Status.values()[0];
        AuthorizationController.UpdateUserRequest update = new AuthorizationController.UpdateUserRequest();
        update.setRealName("Alice");
        update.setPassword("new-secret");
        update.setStatus(status);
        assertEquals(update.getRealName(), update.realName());
        assertEquals(update.getPassword(), update.password());
        assertEquals(update.getStatus(), update.status());
        valueContract(update, new AuthorizationController.UpdateUserRequest("Alice", "new-secret", status));
        assertFalse(update.toString().contains("new-secret"));
    }

    /**
     * 验证<code>create.roleId()</code> 等于 <code>create.getRoleId()</code>，<code>create.roleCode()</code> 等于 <code>create.getRoleCode()</code>，<code>update.status()</code> 等于 <code>update.getStatus()</code>。
     */
    @Test
    void roleRequestsRetainBeanAndComponentContracts() {
        AuthorizationController.CreateRoleRequest create = new AuthorizationController.CreateRoleRequest();
        create.setRoleId("r1");
        create.setRoleCode("admin");
        create.setRoleName("Admin");
        create.setDescription("manage");
        assertEquals(create.getRoleId(), create.roleId());
        assertEquals(create.getRoleCode(), create.roleCode());
        assertEquals(create.getRoleName(), create.roleName());
        assertEquals(create.getDescription(), create.description());
        valueContract(create, new AuthorizationController.CreateRoleRequest("r1", "admin", "Admin", "manage"));

        Role.Status status = Role.Status.values()[0];
        AuthorizationController.UpdateRoleRequest update = new AuthorizationController.UpdateRoleRequest();
        update.setRoleName("Admin");
        update.setDescription("manage");
        update.setStatus(status);
        assertEquals(update.getRoleName(), update.roleName());
        assertEquals(update.getDescription(), update.description());
        assertEquals(update.getStatus(), update.status());
        valueContract(update, new AuthorizationController.UpdateRoleRequest("Admin", "manage", status));
    }

    /**
     * 验证<code>create.permissionId()</code> 等于 <code>create.getPermissionId()</code>，<code>create.permissionCode()</code> 等于 <code>create.getPermissionCode()</code>，<code>update.status()</code> 等于 <code>update.getStatus()</code>。
     */
    @Test
    void permissionRequestsRetainBeanAndComponentContracts() {
        AuthorizationController.CreatePermissionRequest create = new AuthorizationController.CreatePermissionRequest();
        create.setPermissionId("p1");
        create.setPermissionCode("goods:read");
        create.setPermissionName("Read goods");
        create.setModule("goods");
        assertEquals(create.getPermissionId(), create.permissionId());
        assertEquals(create.getPermissionCode(), create.permissionCode());
        assertEquals(create.getPermissionName(), create.permissionName());
        assertEquals(create.getModule(), create.module());
        valueContract(create, new AuthorizationController.CreatePermissionRequest(
                "p1", "goods:read", "Read goods", "goods"));

        Permission.Status status = Permission.Status.values()[0];
        AuthorizationController.UpdatePermissionRequest update =
                new AuthorizationController.UpdatePermissionRequest();
        update.setPermissionName("Read goods");
        update.setModule("goods");
        update.setStatus(status);
        assertEquals(update.getPermissionName(), update.permissionName());
        assertEquals(update.getModule(), update.module());
        assertEquals(update.getStatus(), update.status());
        valueContract(update, new AuthorizationController.UpdatePermissionRequest("Read goods", "goods", status));
    }

    /**
     * 验证<code>roles.roleIds()</code> 等于 <code>roles.getRoleIds()</code>，<code>permissions.permissionIds()</code> 等于 <code>permissions.getPermissionIds()</code>。
     */
    @Test
    void assignmentRequestsRetainBeanAndComponentContracts() {
        AuthorizationController.AssignRolesRequest roles = new AuthorizationController.AssignRolesRequest();
        roles.setRoleIds(new ArrayList<>(Arrays.asList("admin", "auditor")));
        assertEquals(roles.getRoleIds(), roles.roleIds());
        valueContract(roles, new AuthorizationController.AssignRolesRequest(
                new ArrayList<>(Arrays.asList("admin", "auditor"))));

        AuthorizationController.AssignPermissionsRequest permissions =
                new AuthorizationController.AssignPermissionsRequest();
        permissions.setPermissionIds(new ArrayList<>(Arrays.asList("goods:read", "goods:write")));
        assertEquals(permissions.getPermissionIds(), permissions.permissionIds());
        valueContract(permissions, new AuthorizationController.AssignPermissionsRequest(
                new ArrayList<>(Arrays.asList("goods:read", "goods:write"))));
    }
}
