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
package io.ddd4j.sample.rbac;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.bootstrap.rbac.RbacConfig;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.infrastructure.goods.InMemoryGoodsSpuRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同时验证角色 ID、编码、用户直接授权和宿主数据隔离。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SharedRbacTest {

    @Test
    void idsNeverGrantTheRightsOfAMatchingRoleCode() {
        RbacService service = new RbacService(new InMemoryUserRepository(), new InMemoryRoleRepository(),
                new InMemoryPermissionRepository());
        service.createPermission("p1", "goods:view", "查看", "goods");
        service.createRole("admin", "reader", "读者", "");
        service.assignPermissionsToRole("admin", ImmutableSet.of("p1"));
        service.createRole("manager", "admin", "管理员", "");
        service.grantPermission("admin", "goods:view");
        service.createPermission("p2", "goods:write", "修改", "goods");
        service.grantPermission("admin", "goods:write");
        service.createUser("u1", "alice", "secret", "读者");
        service.assignRolesToUser("u1", ImmutableSet.of("admin"));
        assertEquals(ImmutableSet.of("reader"), service.listRoleCodesOfUser("u1"));
        assertEquals(ImmutableSet.of("goods:view"), service.listPermissionCodesOfUser("u1"));
        service.createUser("bob", "secret", "管理员", ImmutableSet.of("admin"), ImmutableSet.of("user:list"));
        assertEquals(ImmutableSet.of("goods:view", "goods:write", "user:list"), service.listPermissionCodesOfUser("bob"));
        service.revokeRole("bob", "admin");
        assertEquals(ImmutableSet.of("user:list"), service.listPermissionCodesOfUser("bob"));
        service.updateUser("u1", null, null, User.Status.DISABLED);
        assertNull(service.login("alice", "secret"));
        RbacService other = new RbacService(new InMemoryUserRepository(), new InMemoryRoleRepository(),
                new InMemoryPermissionRepository());
        assertTrue(other.listUsers().isEmpty());
    }

    @Test
    void springAccountsKeepTheSamePermissionsWithoutInventingARole() {
        RbacService tokens = RbacConfig.springAccounts(false);
        RbacService sessions = RbacConfig.springAccounts(true);
        Set<String> read = ImmutableSet.of("order:read", "goods:spu:query", "trade:order:query");
        Set<String> write = ImmutableSet.of("order:read", "order:write", "goods:spu:query", "trade:order:query",
                "trade:order:create", "trade:order:pay", "trade:order:fulfill", "goods:spu:create",
                "goods:spu:update", "goods:spu:delete", "goods:spu:sale", "goods:sku:price");
        for (RbacService service : new RbacService[]{tokens, sessions}) {
            assertEquals(ImmutableSet.of("reader"), service.listRoleCodesOfUser("alice"));
            assertEquals(read, service.listPermissionCodesOfUser("alice"));
            assertEquals(write, service.listPermissionCodesOfUser("writer"));
            assertTrue(service.listPermissionCodesOfUser("unknown").isEmpty());
        }
        assertTrue(tokens.listRoleCodesOfUser("writer").isEmpty());
        assertEquals(ImmutableSet.of("writer"), sessions.listRoleCodesOfUser("writer"));
        sessions.revokeRole("writer", "writer");
        assertTrue(sessions.listPermissionCodesOfUser("writer").isEmpty());
        assertEquals(write, tokens.listPermissionCodesOfUser("writer"));
    }

    @Test
    void credentialsAreAcceptedButNeverReturnedToTheHttpClient() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        User account = mapper.readValue("{\"id\":\"demo\",\"username\":\"reader\",\"password\":\"secret\"}", User.class);
        assertEquals("secret", account.credential());
        assertFalse(mapper.valueToTree(account).has("password"));
    }

    @Test
    void goodsQueryRestoresTheCallingRepositoryEvenOnFailure() {
        InMemoryGoodsSpuRepository outer = new InMemoryGoodsSpuRepository();
        InMemoryGoodsSpuRepository inner = new InMemoryGoodsSpuRepository();
        GoodsApplicationService service = new GoodsApplicationService(inner);
        service.create("SKU", "套餐", BigDecimal.TEN, 1);
        RepositoryRegistry.withRepository(GoodsSpu.class, outer, () -> {
            assertEquals(1L, service.countQuery(new GoodsSpuQuery()));
            assertSame(outer, new GoodsSpuQuery().repository());
            GoodsSpuQuery failing = new GoodsSpuQuery() {
                private static final long serialVersionUID = 1L;

                @Override
                public long count() {
                    assertSame(inner, repository());
                    throw new IllegalStateException("查询中断");
                }
            };
            assertThrows(IllegalStateException.class, () -> service.countQuery(failing));
            assertSame(outer, new GoodsSpuQuery().repository());
            return null;
        });
    }
}
