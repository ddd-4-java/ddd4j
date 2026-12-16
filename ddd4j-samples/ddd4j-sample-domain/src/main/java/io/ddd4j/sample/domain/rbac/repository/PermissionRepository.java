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
package io.ddd4j.sample.domain.rbac.repository;

import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.sample.domain.rbac.model.Permission;

import java.util.List;
import java.util.Optional;

/**
 * 权限仓储接口（RBAC）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PermissionRepository extends Repository<Permission, String> {

    /**
     * 查询全部权限。
     *
     * @return 仓储中已有的权限集合
     */
    List<Permission> findAll();

    /**
     * 按权限编码查找。
     *
     * @param permissionCode 权限编码
     * @return 匹配的权限，不存在时为空
     */
    Optional<Permission> findByCode(String permissionCode);

    /**
     * 按模块查询权限列表。
     *
     * @param module 所属模块
     * @return 权限列表
     */
    List<Permission> findByModule(String module);

    /**
     * 按业务编码删除对应记录。
     *
     * @param code 业务编码
     * @return 找到并删除时为真
     */
    boolean deleteByCode(String code);
}
