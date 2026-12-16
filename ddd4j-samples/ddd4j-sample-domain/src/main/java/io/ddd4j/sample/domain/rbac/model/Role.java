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
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * 角色聚合根（RBAC 模型）。
 *
 * <p>角色是权限的容器，用户通过被赋予角色而获得一组权限。
 * 例如：{@code admin} 角色包含 {@code user:add} / {@code user:delete} / {@code user:list} 等权限。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@NoArgsConstructor
public class Role extends AggregateRoot<String> {

    /**
     * 创建时间
     */
    private final Instant createdAt = Instant.now();
    /**
     * 角色包含的权限 ID 集合
     */
    private final Set<String> permissionIds = new HashSet<>();
    /**
     * 角色 ID
     */
    private String roleId;
    /**
     * 角色编码（如 {@code admin}）
     */
    private String roleCode;
    /**
     * 角色名称
     */
    private String roleName;
    /**
     * 角色描述
     */
    @Setter
    private String description;
    /**
     * 状态
     */
    private Status status = Status.ENABLED;
    /**
     * 以编码直接授予的权限，与按 ID 授权的集合分开维护。
     */
    @Setter
    private Set<String> permissionCodes = new LinkedHashSet<>();

    /**
     * 创建角色。
     *
     * @param roleId      角色标识
     * @param roleCode    角色编码
     * @param roleName    角色名称
     * @param description 描述
     * @param status      状态
     */
    public Role(String roleId, String roleCode, String roleName, String description, Status status) {
        if (StrKit.isBlank(roleId)) {
            throw new IllegalArgumentException("roleId must not be blank");
        }
        if (StrKit.isBlank(roleCode)) {
            throw new IllegalArgumentException("roleCode must not be blank");
        }
        this.roleId = roleId;
        this.roleCode = roleCode;
        this.roleName = roleName;
        this.description = description;
        this.status = Objects.nonNull(status) ? status : Status.ENABLED;
    }

    /**
     * 以角色编码作为标识创建角色。
     *
     * @param code        业务编码
     * @param name        展示名称
     * @param description 说明文字
     * @param permissions 角色直接持有的权限编码
     */
    public Role(String code, String name, String description, Set<String> permissions) {
        this(code, code, name, description, Status.ENABLED);
        permissionCodes.addAll(permissions);
    }

    /**
     * 以角色编码作为标识创建角色。
     *
     * @param code        业务编码
     * @param name        展示名称
     * @param permissions 角色直接持有的权限编码
     */
    public Role(String code, String name, Set<String> permissions) {
        this(code, name, null, permissions);
    }

    /**
     * 以角色编码作为标识创建角色。
     *
     * @param code 业务编码
     * @param name 展示名称
     */
    public Role(String code, String name) {
        this(code, name, ImmutableSet.of());
    }

    /**
     * 以角色编码作为标识创建角色。
     *
     * @param code 业务编码
     */
    public Role(String code) {
        this(code, null);
    }

    /**
     * 重命名/描述修改。
     *
     * @param roleName    角色名称
     * @param description 描述
     */
    public void rename(String roleName, String description) {
        if (StrKit.isNotBlank(roleName)) {
            this.roleName = roleName;
        }
        if (Objects.nonNull(description)) {
            this.description = description;
        }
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
     * 分配权限给角色。
     *
     * @param newPermissionIds 新的权限标识集合
     */
    public void assignPermissions(Set<String> newPermissionIds) {
        if (Objects.nonNull(newPermissionIds)) {
            this.permissionIds.clear();
            this.permissionIds.addAll(newPermissionIds);
        }
    }

    /**
     * 添加单个权限。
     *
     * @param permissionId 权限标识
     */
    public void addPermission(String permissionId) {
        if (StrKit.isNotBlank(permissionId)) {
            this.permissionIds.add(permissionId);
        }
    }

    /**
     * 移除权限。
     *
     * @param permissionId 权限标识
     */
    public void removePermission(String permissionId) {
        this.permissionIds.remove(permissionId);
    }

    /**
     * 读取角色 ID。
     *
     * @return 角色 ID
     */
    @Override
    public String id() {
        return roleId;
    }

    /**
     * 读取用于授权的业务编码。
     *
     * @return 业务编码
     */
    public String getCode() {
        return roleCode;
    }

    /**
     * 为按编码管理的数据设置编码及同值标识。
     *
     * @param code 业务编码
     */
    public void setCode(String code) {
        this.roleCode = code;
        this.roleId = code;
    }

    /**
     * 读取展示名称。
     *
     * @return 展示名称
     */
    public String getDisplayName() {
        return roleName;
    }

    /**
     * 更新展示名称。
     *
     * @param name 展示名称
     */
    public void setDisplayName(String name) {
        this.roleName = name;
    }

    /**
     * 角色状态。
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
