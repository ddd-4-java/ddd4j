/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package io.ddd4j.sample.javalin.satoken.rbac.infrastructure;

import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 三线内存仓储查询列表的快照与可修改契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class InMemoryRepositoryListContractTest {

    /**
     * 验证<code>repository.findAll().size()</code> 等于 <code>1</code>。
     */
    @Test
    void roleQueriesReturnDetachedMutableLists() {
        InMemoryRoleRepository repository = new InMemoryRoleRepository();
        repository.save(new Role("role-1", "operator", "Operator", "", Role.Status.ENABLED));

        List<Role> result = repository.findAll();
        result.clear();

        assertEquals(1, repository.findAll().size());
    }

    /**
     * 验证<code>repository.findAll().size()</code> 等于 <code>1</code>，<code>repository.findByStatus(User.Status.ENABLED).size()</code> 等于 <code>1</code>。
     */
    @Test
    void userQueriesReturnDetachedMutableLists() {
        InMemoryUserRepository repository = new InMemoryUserRepository();
        repository.save(new User("user-1", "alice", "secret", "Alice", User.Status.ENABLED));

        List<User> all = repository.findAll();
        List<User> enabled = repository.findByStatus(User.Status.ENABLED);
        all.clear();
        enabled.clear();

        assertEquals(1, repository.findAll().size());
        assertEquals(1, repository.findByStatus(User.Status.ENABLED).size());
    }

    /**
     * 验证<code>repository.findAll().size()</code> 等于 <code>1</code>，<code>repository.findByModule("order").size()</code> 等于 <code>1</code>。
     */
    @Test
    void permissionQueriesReturnDetachedMutableLists() {
        InMemoryPermissionRepository repository = new InMemoryPermissionRepository();
        repository.save(new Permission("permission-1", "order:read", "Read orders",
                "order", Permission.Status.ENABLED));

        List<Permission> all = repository.findAll();
        List<Permission> byModule = repository.findByModule("order");
        all.clear();
        byModule.clear();

        assertEquals(1, repository.findAll().size());
        assertEquals(1, repository.findByModule("order").size());
    }
}
