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
package io.ddd4j.sample.domain.rbac.model;

import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * 用户聚合根（RBAC 模型）。
 *
 * <p>用户维护基本资料和角色关联。授权服务合并用户直接持有的权限与角色授予的权限。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@NoArgsConstructor
public class User extends AggregateRoot<String> {

    /**
     * 创建时间
     */
    private final Instant createdAt = Instant.now();
    /**
     * 用户的角色 ID 集合
     */
    private final Set<String> roleIds = new HashSet<>();
    /**
     * 用户直接持有的权限，撤销角色时仍然保留。
     */
    @Getter(AccessLevel.NONE)
    private final Set<String> directPermissions = new LinkedHashSet<>();
    /**
     * 用户 ID
     */
    private String userId;
    /**
     * 用户名（登录账号）
     */
    @Setter
    private String username;
    /**
     * 密码（演示用明文，生产应使用哈希）
     */
    @Getter(AccessLevel.NONE)
    @Setter
    private String password;
    /**
     * 真实姓名
     */
    private String realName;
    /**
     * 状态
     */
    private Status status = Status.ENABLED;
    /**
     * 通过编码授予的角色，与角色 ID 关联分别解析。
     */
    @Setter
    private Set<String> roleCodes = new LinkedHashSet<>();

    /**
     * 创建用户。
     *
     * @param userId   用户标识
     * @param username 用户名
     * @param password 密码
     * @param realName 真实姓名
     * @param status   状态
     */
    public User(String userId, String username, String password, String realName, Status status) {
        if (StrKit.isBlank(userId)) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (StrKit.isBlank(username)) {
            throw new IllegalArgumentException("username must not be blank");
        }
        if (StrKit.isBlank(password)) {
            throw new IllegalArgumentException("password must not be blank");
        }
        this.userId = userId;
        this.username = username;
        this.password = password;
        this.realName = realName;
        this.status = Objects.nonNull(status) ? status : Status.ENABLED;
    }

    /**
     * 以登录名或独立标识创建用户，按编码关联角色。
     *
     * @param id          用户标识
     * @param username    登录名
     * @param displayName 展示名称
     * @param password    样例账户口令
     * @param roleCodes   角色编码集合
     * @param disabled    是否停用
     */
    public User(String id, String username, String displayName, String password, Set<String> roleCodes, boolean disabled) {
        this(id, username, password, displayName, disabled ? Status.DISABLED : Status.ENABLED);
        this.roleCodes.addAll(roleCodes);
    }

    /**
     * 以登录名或独立标识创建用户，按编码关联角色。
     *
     * @param loginId     与用户标识相同的登录名
     * @param password    样例账户口令
     * @param displayName 展示名称
     * @param roles       角色编码集合
     * @param permissions 用户直接持有的权限编码
     */
    public User(String loginId, String password, String displayName, Set<String> roles, Set<String> permissions) {
        this(loginId, loginId, displayName, password, roles, false);
        directPermissions.addAll(permissions);
    }

    /**
     * 以登录名或独立标识创建用户，按编码关联角色。
     *
     * @param loginId  与用户标识相同的登录名
     * @param password 样例账户口令
     */
    public User(String loginId, String password) {
        this(loginId, password, null, ImmutableSet.of(), ImmutableSet.of());
    }

    /**
     * 按登录名和角色编码创建样例用户。
     *
     * @param loginId  与用户标识相同的登录名
     * @param password 样例账户口令
     * @param roles    角色编码集合
     * @return 尚未保存的账户
     */
    public static User of(String loginId, String password, String... roles) {
        return new User(loginId, password, null, new LinkedHashSet<>(Arrays.asList(roles)), ImmutableSet.of());
    }

    /**
     * 修改密码。
     *
     * @param newPassword 新密码
     */
    public void changePassword(String newPassword) {
        if (StrKit.isNotBlank(newPassword)) {
            this.password = newPassword;
        }
    }

    /**
     * 修改真实姓名。
     *
     * @param realName 真实姓名
     */
    public void rename(String realName) {
        this.realName = realName;
    }

    /**
     * 启用。
     */
    public void enable() {
        this.status = Status.ENABLED;
    }

    /**
     * 禁用。
     */
    public void disable() {
        this.status = Status.DISABLED;
    }

    /**
     * 分配角色（替换）。
     *
     * @param newRoleIds 新的角色标识集合
     */
    public void assignRoles(Set<String> newRoleIds) {
        if (Objects.nonNull(newRoleIds)) {
            this.roleIds.clear();
            this.roleIds.addAll(newRoleIds);
        }
    }

    /**
     * 添加单个角色。
     *
     * @param roleId 角色标识
     */
    public void addRole(String roleId) {
        if (StrKit.isNotBlank(roleId)) {
            this.roleIds.add(roleId);
        }
    }

    /**
     * 移除角色。
     *
     * @param roleId 角色标识
     */
    public void removeRole(String roleId) {
        this.roleIds.remove(roleId);
    }

    /**
     * 读取用户 ID。
     *
     * @return 用户 ID
     */
    @Override
    public String id() {
        return userId;
    }

    /**
     * 仅供认证后端验证，避免将口令暴露为可读的 JavaBean 属性。
     *
     * @return 样例账户凭据
     */
    public String credential() {
        return password;
    }

    /**
     * 查询不依赖角色的权限，保留授权顺序。
     *
     * @return 只读的直接权限集合
     */
    public Set<String> directPermissions() {
        return Collections.unmodifiableSet(directPermissions);
    }

    /**
     * 替换用户直接持有的权限，不影响通过角色取得的权限。
     *
     * @param permissions 新的直接权限集合
     */
    public void assignDirectPermissions(Set<String> permissions) {
        Set<String> copy = new LinkedHashSet<>(permissions);
        directPermissions.clear();
        directPermissions.addAll(copy);
    }

    /**
     * 读取账户标识。
     *
     * @return 用户标识
     */
    public String getId() {
        return userId;
    }

    /**
     * 从用户请求读取标识。
     *
     * @param id 用户标识
     */
    public void setId(String id) {
        this.userId = id;
    }

    /**
     * 读取展示名称。
     *
     * @return 展示名称
     */
    public String getDisplayName() {
        return realName;
    }

    /**
     * 更新展示名称。
     *
     * @param name 展示名称
     */
    public void setDisplayName(String name) {
        this.realName = name;
    }

    /**
     * 检查当前用户的登录状态限制。
     *
     * @return 账户已停用时为真
     */
    public boolean isDisabled() {
        return status == Status.DISABLED;
    }

    /**
     * 将请求中的停用标记转换为账户状态。
     *
     * @param disabled 是否停用
     */
    public void setDisabled(boolean disabled) {
        this.status = disabled ? Status.DISABLED : Status.ENABLED;
    }

    /**
     * 用户状态。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public enum Status {
        /**
         * 启用状态。
         */
        ENABLED,
        /**
         * 禁用状态。
         */
        DISABLED
    }
}
