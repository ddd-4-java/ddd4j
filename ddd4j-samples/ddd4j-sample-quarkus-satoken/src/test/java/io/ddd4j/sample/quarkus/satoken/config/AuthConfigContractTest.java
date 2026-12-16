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
package io.ddd4j.sample.quarkus.satoken.config;

import com.google.common.collect.ImmutableSet;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 权限数据提供者在三线上的共同契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class AuthConfigContractTest {

    /**
     * 核对<code>actual</code> 等于 <code>expected</code>，<code>actual.set(0, "changed")</code> 抛出 <code>UnsupportedOperationException.class</code>。
     *
     * @param expected 当前用例设定的期望值
     * @param actual   受测调用或测试环境实际产生的值
     */
    private static void assertReadOnly(List<String> expected, List<String> actual) {
        assertEquals(expected, actual);
        assertThrows(UnsupportedOperationException.class, () -> actual.set(0, "changed"));
    }

    /**
     * 在测试框架中执行 <code>Arrays.asList()</code>、<code>provider.getPermissionList()</code>、<code>provider.getRoleList()</code>，验证该场景。
     */
    @Test
    void permissionAndRoleSnapshotsCannotBeChangedByCallers() {
        RbacService accounts = new RbacService(new InMemoryUserRepository(), new InMemoryRoleRepository(),
                new InMemoryPermissionRepository());
        Set<String> codes = new LinkedHashSet<>(Arrays.asList("user:add", "user:delete", "user:list"));
        codes.forEach(code -> accounts.createPermission(code, code));
        accounts.createRole("admin", "管理员", codes);
        accounts.createRole("user", "用户", ImmutableSet.of("user:list"));
        accounts.createUser("10001", "sample", "管理员", new LinkedHashSet<>(Arrays.asList("admin", "user")), ImmutableSet.of());
        accounts.createUser("10002", "sample", "用户", ImmutableSet.of("user"), ImmutableSet.of());
        SubjectDataProvider provider = accounts;
        AuthPrincipal admin = new AuthPrincipal().setLoginId("10001");
        AuthPrincipal user = new AuthPrincipal().setLoginId("10002");

        assertReadOnly(Arrays.asList("user:add", "user:delete", "user:list"),
                provider.getPermissionList(admin));
        assertReadOnly(Arrays.asList("admin", "user"), provider.getRoleList(admin));
        assertReadOnly(Arrays.asList("user:list"), provider.getPermissionList(user));
        assertReadOnly(Arrays.asList("user"), provider.getRoleList(user));
        accounts.revokeRole("10001", "admin");
        assertReadOnly(Arrays.asList("user"), provider.getRoleList(admin));
        assertReadOnly(Arrays.asList("user:list"), provider.getPermissionList(admin));
        assertEquals(ImmutableList.of(), provider.getPermissionList(new AuthPrincipal().setLoginId("unknown")));
    }
}
