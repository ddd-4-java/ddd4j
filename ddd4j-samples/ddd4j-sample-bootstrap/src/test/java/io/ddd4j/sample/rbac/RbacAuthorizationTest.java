package io.ddd4j.sample.rbac;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.client.command.UpdatePermissionCmd;
import io.ddd4j.sample.client.command.UpdateRoleCmd;
import io.ddd4j.sample.client.command.UpdateUserCmd;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 以 HTTP 反序列化和授权服务的可见结果验证用户资料与权限生命周期。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class RbacAuthorizationTest {

    private final RbacService service = new RbacService(new InMemoryUserRepository(),
            new InMemoryRoleRepository(), new InMemoryPermissionRepository());
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void omittedFieldsPreserveStatusAndGrantsWhileExplicitEmptyClearsThem() throws Exception {
        service.createPermission("view", "查看");
        service.createRole("reader", "读者", ImmutableSet.of("view"));
        service.createUser("member", "initial", "用户", ImmutableSet.of("reader"), ImmutableSet.of("own"));
        service.updateUser("member", null, null, User.Status.DISABLED);
        User account = service.updateUser("member", mapper.readValue("{\"displayName\":\"新姓名\"}", UpdateUserCmd.class));
        assertEquals("新姓名", account.getDisplayName());
        assertTrue(account.isDisabled());
        assertEquals(ImmutableSet.of("reader"), account.getRoleCodes());
        assertEquals("initial", account.credential());
        assertTrue(service.listPermissionCodesOfUser("member").isEmpty());
        assertTrue(service.listRoleCodesOfUser("member").isEmpty());
        service.updateRole("reader", mapper.readValue("{\"description\":\"阅读\"}", UpdateRoleCmd.class));
        assertEquals(ImmutableSet.of("view"), service.findRole("reader").getPermissionCodes());
        service.updateUser("member", mapper.readValue("{\"disabled\":false}", UpdateUserCmd.class));
        assertEquals(ImmutableSet.of("view", "own"), service.listPermissionCodesOfUser("member"));
        service.updateRole("reader", mapper.readValue("{\"permissionCodes\":[]}", UpdateRoleCmd.class));
        assertEquals(ImmutableSet.of("own"), service.listPermissionCodesOfUser("member"));
        service.updateUser("member", mapper.readValue("{\"roleCodes\":[]}", UpdateUserCmd.class));
        assertTrue(service.listRoleCodesOfUser("member").isEmpty());
        assertEquals(ImmutableSet.of("own"), service.listPermissionCodesOfUser("member"));
    }

    @Test
    void disabledOrDeletedDirectoryEntriesCannotGrantThroughEitherIndex() {
        service.createPermission("p1", "read", "查看", "catalog");
        service.createPermission("p2", "edit", "编辑", "catalog");
        service.createRole("r1", "manager", "管理", "");
        service.assignPermissionsToRole("r1", ImmutableSet.of("p1"));
        service.grantPermission("manager", "edit");
        service.createUser("byId", "initial", "标识", ImmutableSet.of(), ImmutableSet.of("own"));
        service.assignRolesToUser("byId", ImmutableSet.of("r1"));
        service.createUser("byCode", "initial", "编码", ImmutableSet.of("manager"), ImmutableSet.of("own"));
        assertBoth(ImmutableSet.of("read", "edit", "own"));
        service.updatePermission("p1", null, null, Permission.Status.DISABLED);
        service.updatePermission("p2", null, null, Permission.Status.DISABLED);
        assertBoth(ImmutableSet.of("own"));
        service.updatePermission("p2", null, null, Permission.Status.ENABLED);
        assertBoth(ImmutableSet.of("edit", "own"));
        service.updateRole("r1", null, null, Role.Status.DISABLED);
        assertTrue(service.listRoleCodesOfUser("byCode").isEmpty());
        assertTrue(service.listRoleCodesOfUser("byId").isEmpty());
        assertBoth(ImmutableSet.of("own"));
        service.updateRole("r1", null, null, Role.Status.ENABLED);
        service.deletePermission("edit");
        service.deletePermissionById("p1");
        service.createPermission("p1", "read", "查看", "catalog");
        service.createPermission("p2", "edit", "编辑", "catalog");
        assertBoth(ImmutableSet.of("own"));
        service.grantPermission("manager", "edit");
        service.deleteRole("manager");
        service.createRole("r1", "manager", "管理", "");
        service.grantPermission("manager", "edit");
        assertBoth(ImmutableSet.of("own"));
        service.assignRole("byCode", "manager");
        service.deleteRoleById("r1");
        assertTrue(service.findUser("byCode").getRoleCodes().isEmpty());
    }

    @Test
    void loginBasedUpdatesRetainIndependentIdentifiersAndExplicitlyDisabledState() throws Exception {
        service.createPermission("p1", "read", "读", "catalog");
        service.createRole("r1", "reader", "查看", "只读");
        service.assignPermissionsToRole("r1", ImmutableSet.of("p1"));
        service.createUser("u1", "member", "initial", "用户");
        service.assignRolesToUser("u1", ImmutableSet.of("r1"));
        service.updateUser("u1", null, null, User.Status.DISABLED);
        service.updateRole("r1", null, null, Role.Status.DISABLED);
        service.updatePermission("p1", null, null, Permission.Status.DISABLED);
        service.updateUser("u1", "重命名", null, null, null);
        service.updateRole("reader", "读者", null);
        service.updatePermission("read", mapper.readValue("{\"displayName\":\"可读\"}", UpdatePermissionCmd.class));
        assertEquals("member", service.findUser("u1").getUsername());
        assertEquals(ImmutableSet.of("r1"), service.findUser("u1").getRoleIds());
        assertTrue(service.findUser("u1").isDisabled());
        assertEquals("r1", service.findRole("reader").id());
        assertEquals(Role.Status.DISABLED, service.findRole("reader").getStatus());
        assertEquals(ImmutableSet.of("p1"), service.findRole("reader").getPermissionIds());
        assertEquals(Permission.Status.DISABLED, service.findPermission("read").getStatus());
        assertEquals("可读", service.findPermission("read").getDisplayName());
    }

    private void assertBoth(Set<String> expected) {
        assertEquals(expected, service.listPermissionCodesOfUser("byCode"));
        assertEquals(expected, service.listPermissionCodesOfUser("byId"));
    }
}
