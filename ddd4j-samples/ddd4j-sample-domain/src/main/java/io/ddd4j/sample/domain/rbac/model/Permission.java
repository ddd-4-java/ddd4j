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

import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.kit.lang.StrKit;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.Objects;

/**
 * 权限聚合根（RBAC 模型）。
 *
 * <p>权限是最小的授权单位，按 {@code module} 分组。
 * 例如：{@code user:add} / {@code user:delete} / {@code goods:view} / {@code order:pay}。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@NoArgsConstructor
public class Permission extends AggregateRoot<String> {

    /**
     * 创建时间
     */
    private final Instant createdAt = Instant.now();
    /**
     * 权限 ID（与 permissionCode 一致，简化示例）
     */
    private String permissionId;
    /**
     * 权限编码（如 {@code user:add}）
     */
    private String permissionCode;
    /**
     * 权限名称
     */
    private String permissionName;
    /**
     * 所属模块（用于权限分组）
     */
    private String module;
    /**
     * 状态
     */
    private Status status = Status.ENABLED;
    /**
     * 面向管理员的权限说明。
     */
    @Setter
    private String description;

    /**
     * 创建权限。
     *
     * @param permissionId   权限标识
     * @param permissionCode 权限编码
     * @param permissionName 权限名称
     * @param module         所属模块
     * @param status         状态
     */
    public Permission(String permissionId, String permissionCode, String permissionName, String module, Status status) {
        if (StrKit.isBlank(permissionId)) {
            throw new IllegalArgumentException("permissionId must not be blank");
        }
        if (StrKit.isBlank(permissionCode)) {
            throw new IllegalArgumentException("permissionCode must not be blank");
        }
        this.permissionId = permissionId;
        this.permissionCode = permissionCode;
        this.permissionName = permissionName;
        this.module = module;
        this.status = Objects.nonNull(status) ? status : Status.ENABLED;
    }

    /**
     * 以权限编码作为标识创建权限。
     *
     * @param code        业务编码
     * @param name        展示名称
     * @param description 说明文字
     */
    public Permission(String code, String name, String description) {
        this(code, code, name, null, Status.ENABLED);
        this.description = description;
    }

    /**
     * 以权限编码作为标识创建权限。
     *
     * @param code        业务编码
     * @param description 说明文字
     */
    public Permission(String code, String description) {
        this(code, null, description);
    }

    /**
     * 以权限编码作为标识创建权限。
     *
     * @param code 业务编码
     */
    public Permission(String code) {
        this(code, null);
    }

    /**
     * 重命名。
     *
     * @param permissionName 权限名称
     * @param module         所属模块
     */
    public void rename(String permissionName, String module) {
        if (StrKit.isNotBlank(permissionName)) {
            this.permissionName = permissionName;
        }
        if (StrKit.isNotBlank(module)) {
            this.module = module;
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
     * 读取权限 ID（与 permissionCode 一致，简化示例）。
     *
     * @return 权限 ID（与 permissionCode 一致，简化示例）
     */
    @Override
    public String id() {
        return permissionId;
    }

    /**
     * 读取用于授权的业务编码。
     *
     * @return 业务编码
     */
    public String getCode() {
        return permissionCode;
    }

    /**
     * 为按编码管理的数据设置编码及同值标识。
     *
     * @param code 业务编码
     */
    public void setCode(String code) {
        this.permissionCode = code;
        this.permissionId = code;
    }

    /**
     * 读取展示名称。
     *
     * @return 展示名称
     */
    public String getDisplayName() {
        return permissionName;
    }

    /**
     * 更新展示名称。
     *
     * @param name 展示名称
     */
    public void setDisplayName(String name) {
        this.permissionName = name;
    }

    /**
     * 权限状态。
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
