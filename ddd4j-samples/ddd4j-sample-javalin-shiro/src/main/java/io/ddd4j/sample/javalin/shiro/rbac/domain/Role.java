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
package io.ddd4j.sample.javalin.shiro.rbac.domain;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * RBAC 角色聚合根。
 *
 * <p>角色是用户与权限之间的桥梁：一组权限的命名集合（如 {@code admin} / {@code user}）。
 * 用户通过被赋予角色而获得该角色持有的所有权限码。
 *
 * <p>本类在所有 7 个示例（Spring/Quarkus/Javalin × Sa-Token/Shiro/Security）中<b>完全一致</b>，
 * 证明切换底层鉴权框架时业务代码零改动。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class Role {

    /**
     * 角色编码（全局唯一，如 {@code admin} / {@code user}）
     */
    private final String code;
    /**
     * 角色名称（可选展示名）
     */
    private final String name;
    /**
     * 角色持有的权限码集合
     */
    private final Set<String> permissions;

    /**
     * 创建角色。
     *
     * @param code 编码
     */
    public Role(String code) {
        this(code, null, Collections.emptySet());
    }

    /**
     * 创建角色。
     *
     * @param code 编码
     * @param name 名称
     */
    public Role(String code, String name) {
        this(code, name, Collections.emptySet());
    }

    /**
     * 创建角色。
     *
     * @param code        编码
     * @param name        名称
     * @param permissions 权限编码集合
     */
    public Role(String code, String name, Set<String> permissions) {
        this.code = Objects.requireNonNull(code, "code must not be null");
        this.name = name;
        this.permissions = Collections.unmodifiableSet(new LinkedHashSet<>(permissions));
    }

    /**
     * 工厂方法：构造角色并附带权限码。
     *
     * @param code        角色编码
     * @param permissions 权限码列表
     * @return 角色实例
     */
    public static Role of(String code, String... permissions) {
        Set<String> set = new LinkedHashSet<>();
        Collections.addAll(set, permissions);
        return new Role(code, null, set);
    }

    /**
     * 读取编码。
     *
     * @return 编码
     */
    public String code() {
        return code;
    }

    /**
     * 读取名称。
     *
     * @return 名称
     */
    public String name() {
        return name;
    }

    /**
     * 读取权限编码集合。
     *
     * @return 权限编码集合
     */
    public Set<String> permissions() {
        return permissions;
    }

    /**
     * 判定本角色是否包含指定权限码。
     *
     * @param permissionCode 权限码
     * @return true-包含，false-不包含
     */
    public boolean hasPermission(String permissionCode) {
        return permissions.contains(permissionCode) || permissions.contains("*");
    }

    /**
     * 根据<code>code</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Role)) {
            return false;
        }
        Role role = (Role) o;
        return Objects.equals(code, role.code);
    }

    /**
     * 用<code>code</code>计算哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        return Objects.hash(code);
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>perms</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "Role{" + code + ", perms=" + permissions + "}";
    }

}
