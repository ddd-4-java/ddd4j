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
package io.ddd4j.sample.infrastructure.rbac;

import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.repository.RoleRepository;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 按角色 ID 保存角色，角色编码单独查找。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class InMemoryRoleRepository implements RoleRepository {

    private final ConcurrentHashMap<String, Role> store = new ConcurrentHashMap<>();

    @Override
    public Role save(Role role) {
        Objects.requireNonNull(role, "role");
        store.put(role.id(), role);
        return role;
    }

    @Override
    public Optional<Role> findByCode(String code) {
        return store.values().stream().filter(item -> Objects.equals(item.getCode(), code)).findFirst();
    }

    @Override
    public List<Role> findAll() {
        return new ArrayList<>(store.values());
    }

    @Override
    public boolean deleteByCode(String code) {
        return findByCode(code).map(item -> store.remove(item.id(), item)).orElse(false);
    }

    /**
     * 统计当前仓储中的记录。
     *
     * @return 记录数
     */
    public int size() {
        return store.size();
    }

    /**
     * 列出当前仓储中的角色编码。
     *
     * @return 角色编码的独立副本
     */
    public Set<String> codes() {
        return store.values().stream().map(Role::getCode).collect(Collectors.toSet());
    }

    /**
     * 清空当前应用的示例记录，供重建初始数据使用。
     */
    public void clear() {
        store.clear();
    }

    @Override
    public Optional<Role> findById(String id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public void deleteById(String id) {
        store.remove(id);
    }
}
