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

import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.domain.rbac.repository.UserRepository;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 按用户标识保存样例用户，登录名只参与查询。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class InMemoryUserRepository implements UserRepository {

    private final ConcurrentHashMap<String, User> store = new ConcurrentHashMap<>();

    @Override
    public User save(User user) {
        Objects.requireNonNull(user, "user");
        store.put(user.getId(), user);
        return user;
    }

    @Override
    public Optional<User> findById(String id) {
        return Optional.ofNullable(store.get(id));
    }

    @Override
    public Optional<User> findByUsername(String username) {
        if (Objects.isNull(username)) {
            return Optional.empty();
        }
        return store.values().stream()
                .filter(u -> username.equals(u.getUsername()))
                .findFirst();
    }

    @Override
    public List<User> findAll() {
        return new ArrayList<>(store.values());
    }

    @Override
    public boolean removeById(String id) {
        return Objects.nonNull(store.remove(id));
    }

    /**
     * 列出直接关联指定角色编码的用户。
     *
     * @param roleCode 角色编码
     * @return 满足条件的用户列表
     */
    public List<User> findByRoleCode(String roleCode) {
        List<User> result = new ArrayList<>();
        for (User user : store.values()) {
            Set<String> codes = user.getRoleCodes();
            if (Objects.nonNull(codes) && codes.contains(roleCode)) {
                result.add(user);
            }
        }
        return result;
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
     * 读取仓储中的用户视图。
     *
     * @return 已保存的用户
     */
    public Collection<User> values() {
        return store.values();
    }

    /**
     * 清空当前应用的示例记录，供重建初始数据使用。
     */
    public void clear() {
        store.clear();
    }

    @Override
    public List<User> findByStatus(User.Status status) {
        return store.values().stream().filter(user -> user.getStatus() == status)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    @Override
    public void deleteById(String id) {
        store.remove(id);
    }
}
