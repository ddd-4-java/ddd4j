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
package io.ddd4j.sample.app.rbac;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.auth.AuthRequest;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.client.command.UpdatePermissionCmd;
import io.ddd4j.sample.client.command.UpdateRoleCmd;
import io.ddd4j.sample.client.command.UpdateUserCmd;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.domain.rbac.repository.PermissionRepository;
import io.ddd4j.sample.domain.rbac.repository.RoleRepository;
import io.ddd4j.sample.domain.rbac.repository.UserRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 按用户标识、角色和权限管理授权。凭据校验通过后由宿主安装的主体提供器建立会话。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class RbacService implements SubjectDataProvider {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;

    /**
     * 将用户、角色与权限查询绑定到同一宿主的仓储。
     *
     * @param userRepository       当前应用的用户仓储
     * @param roleRepository       当前应用的角色仓储
     * @param permissionRepository 当前应用的权限仓储
     */
    public RbacService(UserRepository userRepository,
                       RoleRepository roleRepository,
                       PermissionRepository permissionRepository) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
    }

    /**
     * 校验账户后通过当前主体提供器登录。
     *
     * @param username 登录名
     * @param password 样例账户口令
     * @return 会话令牌，用户缺失、已停用或口令不符时返回空值
     */
    public String login(String username, String password) {
        Objects.requireNonNull(username, "username must not be null");
        Optional<User> userOpt = userRepository.findByUsername(username);
        if (!userOpt.isPresent()) {
            return null;
        }
        User user = userOpt.get();
        if (user.getStatus() != User.Status.ENABLED) {
            return null;
        }
        if (!Objects.equals(user.credential(), password)) {
            return null;
        }
        Set<String> roleCodes = listRoleCodesOfUser(user.id());
        AuthPrincipal principal = new AuthPrincipal()
                .setLoginId(user.getUserId())
                .setUserId(user.getUserId())
                .setUserCode(user.getUsername())
                .setRoleCode(roleCodes.stream().findFirst().orElse(null))
                .setRoles(buildRolePairs(roleCodes));
        AuthRequest request = AuthRequest.of(user.getUserId()).setTimeout(7200);
        request.setPrincipal(principal);
        return SubjectKit.login(request);
    }

    /**
     * 退出当前用户会话。
     */
    public void logout() {
        SubjectKit.logout();
    }

    /**
     * 读取当前请求的登录身份。
     *
     * @return 当前用户身份，未登录时为空
     */
    public AuthPrincipal me() {
        return SubjectKit.getPrincipal();
    }

    /**
     * 检查当前请求是否持有有效会话。
     *
     * @return 已登录时为真
     */
    public boolean isLogin() {
        return SubjectKit.isLogin();
    }

    /**
     * 使指定用户的会话失效。
     *
     * @param userId 用户标识
     */
    public void kickout(String userId) {
        SubjectKit.kickout(userId);
    }

    /**
     * 列出当前应用的用户。
     *
     * @return 用户列表
     */
    public List<User> listUsers() {
        return userRepository.findAll();
    }

    /**
     * 按标识读取用户。
     *
     * @param userId 用户标识
     * @return 匹配的用户，不存在时为空
     */
    public User getUser(String userId) {
        return userRepository.findById(userId).orElse(null);
    }

    /**
     * 创建并保存用户。
     *
     * @param userId   用户标识
     * @param username 登录名
     * @param password 样例账户口令
     * @param realName 用户姓名
     * @return 新建的用户
     */
    public User createUser(String userId, String username, String password, String realName) {
        User user = new User(userId, username, password, realName, User.Status.ENABLED);
        return userRepository.save(user);
    }

    /**
     * 按 ID 修改用户姓名、密码或状态，未提供的字段保持原值。
     *
     * @param userId   用户标识
     * @param realName 用户姓名
     * @param password 样例账户口令
     * @param status   启用状态
     * @return 保存后的用户
     */
    public User updateUser(String userId, String realName, String password, User.Status status) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("user not found: " + userId));
        if (Objects.nonNull(realName)) {
            user.rename(realName);
        }
        if (StrKit.isNotEmpty(password)) {
            user.changePassword(password);
        }
        if (Objects.nonNull(status)) {
            if (status == User.Status.ENABLED) {
                user.enable();
            } else {
                user.disable();
            }
        }
        return userRepository.save(user);
    }

    /**
     * 按独立标识删除用户。
     *
     * @param userId 用户标识
     */
    public void deleteUserById(String userId) {
        userRepository.deleteById(userId);
    }

    /**
     * 按角色 ID 替换用户的角色关联，保留按编码分配的角色。
     *
     * @param userId  用户标识
     * @param roleIds 新分配的角色标识集合
     * @return 保存后的用户
     */
    public User assignRolesToUser(String userId, Set<String> roleIds) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("user not found: " + userId));
        for (String roleId : roleIds) {
            roleRepository.findById(roleId)
                    .orElseThrow(() -> new IllegalArgumentException("role not found: " + roleId));
        }
        user.assignRoles(new HashSet<>(roleIds));
        return userRepository.save(user);
    }

    /**
     * 按标识和编码解析当前有效的角色，忽略已删除或停用的角色。
     *
     * @param userId 用户标识
     * @return 去重后的角色编码
     */
    public Set<String> listRoleCodesOfUser(String userId) {
        return userRepository.findById(userId).map(user -> {
            Set<String> codes = new LinkedHashSet<>();
            for (Role role : activeRoles(user)) {
                codes.add(role.getRoleCode());
            }
            return Collections.unmodifiableSet(codes);
        }).orElseGet(ImmutableSet::of);
    }

    /**
     * 分别解析角色标识和业务编码。停用账号不参与授权，同一个角色只计一次。
     *
     * @param user 当前授权账号
     * @return 角色目录中仍存在且已启用的角色
     */
    private Set<Role> activeRoles(User user) {
        if (user.getStatus() != User.Status.ENABLED) {
            return ImmutableSet.of();
        }
        Set<Role> roles = new LinkedHashSet<>();
        for (String id : user.getRoleIds()) {
            roleRepository.findById(id).filter(role -> role.getStatus() == Role.Status.ENABLED).ifPresent(roles::add);
        }
        for (String code : user.getRoleCodes()) {
            roleRepository.findByCode(code).filter(role -> role.getStatus() == Role.Status.ENABLED).ifPresent(roles::add);
        }
        return roles;
    }

    /**
     * 读取用户的有效权限，用户不存在或已停用时返回空集合。
     *
     * @param userId 用户标识
     * @return 用户直接权限及角色权限的并集
     */
    public Set<String> listPermissionCodesOfUser(String userId) {
        return userRepository.findById(userId).map(this::computeEffectivePermissions).orElseGet(ImmutableSet::of);
    }

    /**
     * 先保留直接权限，再按 ID 和编码分别查找角色，防止同名 ID 串权。
     *
     * @param user 用户
     * @return 有序且只读的有效权限集合
     */
    public Set<String> computeEffectivePermissions(User user) {
        if (user.getStatus() != User.Status.ENABLED) {
            return ImmutableSet.of();
        }
        // 用户直授独立于角色目录，停用或撤销角色只影响继承权限。
        Set<String> permissions = new LinkedHashSet<>(user.directPermissions());
        for (Role role : activeRoles(user)) {
            permissions.addAll(activePermissions(role));
        }
        return Collections.unmodifiableSet(permissions);
    }

    /**
     * 列出当前应用的角色。
     *
     * @return 角色列表
     */
    public List<Role> listRoles() {
        return roleRepository.findAll();
    }

    /**
     * 按标识读取角色。
     *
     * @param roleId 角色标识
     * @return 匹配的角色，不存在时为空
     */
    public Role getRole(String roleId) {
        return roleRepository.findById(roleId).orElse(null);
    }

    /**
     * 创建并保存角色。
     *
     * @param roleId      角色标识
     * @param roleCode    角色编码
     * @param roleName    角色名称
     * @param description 说明文字
     * @return 新建的角色
     */
    public Role createRole(String roleId, String roleCode, String roleName, String description) {
        Role role = new Role(roleId, roleCode, roleName, description, Role.Status.ENABLED);
        return roleRepository.save(role);
    }

    /**
     * 更新角色。
     *
     * @param roleId      角色标识
     * @param roleName    角色名称
     * @param description 说明文字
     * @param status      启用状态
     * @return 保存后的角色
     */
    public Role updateRole(String roleId, String roleName, String description, Role.Status status) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException("role not found: " + roleId));
        role.rename(roleName, description);
        if (Objects.nonNull(status)) {
            if (status == Role.Status.ENABLED) {
                role.enable();
            } else {
                role.disable();
            }
        }
        return roleRepository.save(role);
    }

    /**
     * 按独立标识删除角色。
     *
     * @param roleId 角色标识
     */
    public void deleteRoleById(String roleId) {
        roleRepository.findById(roleId).ifPresent(this::removeRole);
    }

    /**
     * 按权限 ID 替换角色的权限关联。
     *
     * @param roleId        角色标识
     * @param permissionIds 新分配的权限标识集合
     * @return 保存后的角色
     */
    public Role assignPermissionsToRole(String roleId, Set<String> permissionIds) {
        Role role = roleRepository.findById(roleId)
                .orElseThrow(() -> new IllegalArgumentException("role not found: " + roleId));
        for (String id : permissionIds) {
            permissionRepository.findById(id)
                    .orElseThrow(() -> new IllegalArgumentException("permission not found: " + id));
        }
        role.assignPermissions(new HashSet<>(permissionIds));
        return roleRepository.save(role);
    }

    /**
     * 解析角色的权限 ID 和直接记录的权限编码。
     *
     * @param roleId 角色标识
     * @return 去重后的权限编码
     */
    public Set<String> listPermissionCodesOfRole(String roleId) {
        return roleRepository.findById(roleId).map(this::activePermissions).orElseGet(ImmutableSet::of);
    }

    /**
     * 解析角色的权限标识和编码，过滤已撤销或停用的目录项。
     *
     * @param role 待计算继承权限的角色
     * @return 该角色的有效权限编码，角色停用时为空
     */
    private Set<String> activePermissions(Role role) {
        if (role.getStatus() != Role.Status.ENABLED) {
            return ImmutableSet.of();
        }
        Set<String> codes = new LinkedHashSet<>();
        for (String id : role.getPermissionIds()) {
            permissionRepository.findById(id).filter(p -> p.getStatus() == Permission.Status.ENABLED)
                    .map(Permission::getPermissionCode).ifPresent(codes::add);
        }
        for (String code : role.getPermissionCodes()) {
            permissionRepository.findByCode(code).filter(p -> p.getStatus() == Permission.Status.ENABLED)
                    .map(Permission::getPermissionCode).ifPresent(codes::add);
        }
        return Collections.unmodifiableSet(codes);
    }

    /**
     * 列出当前应用的权限。
     *
     * @return 权限列表
     */
    public List<Permission> listPermissions() {
        return permissionRepository.findAll();
    }

    /**
     * 按标识读取权限。
     *
     * @param permissionId 权限标识
     * @return 匹配的权限，不存在时为空
     */
    public Permission getPermission(String permissionId) {
        return permissionRepository.findById(permissionId).orElse(null);
    }

    /**
     * 创建并保存权限。
     *
     * @param permissionId   权限标识
     * @param permissionCode 权限编码
     * @param permissionName 权限名称
     * @param module         权限所属模块
     * @return 新建的权限
     */
    public Permission createPermission(String permissionId, String permissionCode, String permissionName, String module) {
        Permission permission = new Permission(permissionId, permissionCode, permissionName, module, Permission.Status.ENABLED);
        return permissionRepository.save(permission);
    }

    /**
     * 更新权限。
     *
     * @param permissionId   权限标识
     * @param permissionName 权限名称
     * @param module         权限所属模块
     * @param status         启用状态
     * @return 保存后的权限
     */
    public Permission updatePermission(String permissionId, String permissionName, String module, Permission.Status status) {
        Permission permission = permissionRepository.findById(permissionId)
                .orElseThrow(() -> new IllegalArgumentException("permission not found: " + permissionId));
        permission.rename(permissionName, module);
        if (Objects.nonNull(status)) {
            if (status == Permission.Status.ENABLED) {
                permission.enable();
            } else {
                permission.disable();
            }
        }
        return permissionRepository.save(permission);
    }

    /**
     * 按独立标识删除权限。
     *
     * @param permissionId 权限标识
     */
    public void deletePermissionById(String permissionId) {
        permissionRepository.findById(permissionId).ifPresent(this::removePermission);
    }

    /**
     * 检查当前主体的角色。
     *
     * @param roleCode 角色编码
     * @return 持有指定角色时为真
     */
    public boolean hasRole(String roleCode) {
        return SubjectKit.hasRole(roleCode);
    }

    /**
     * 检查当前主体的权限。
     *
     * @param permission 权限
     * @return 持有指定权限时为真
     */
    public boolean hasPermission(String permission) {
        return SubjectKit.hasPermission(permission);
    }

    /**
     * 合并当前账号直接持有的权限和有效角色继承的权限。
     *
     * @param principal 当前登录主体，缺少用户标识时回退到登录标识
     * @return 只读权限编码列表，主体缺失、账号不存在或已停用时为空
     */
    @Override
    public List<String> getPermissionList(AuthPrincipal principal) {
        if (Objects.isNull(principal)) {
            return ImmutableList.of();
        }
        Object userId = Objects.nonNull(principal.getUserId()) ? principal.getUserId() : principal.getLoginId();
        if (Objects.isNull(userId)) {
            return ImmutableList.of();
        }
        return ImmutableList.copyOf(listPermissionCodesOfUser(String.valueOf(userId)));
    }

    /**
     * 按当前用户标识重新读取有效角色，不沿用登录时的角色快照。
     *
     * @param principal 当前登录主体，缺少用户标识时回退到登录标识
     * @return 只读角色编码列表，主体缺失、账号不存在或已停用时为空
     */
    @Override
    public List<String> getRoleList(AuthPrincipal principal) {
        if (Objects.isNull(principal)) {
            return ImmutableList.of();
        }
        Object userId = Objects.nonNull(principal.getUserId()) ? principal.getUserId() : principal.getLoginId();
        if (Objects.isNull(userId)) {
            return ImmutableList.of();
        }
        return ImmutableList.copyOf(listRoleCodesOfUser(String.valueOf(userId)));
    }

    private List<AuthPrincipal.RolePair> buildRolePairs(Set<String> roleCodes) {
        List<AuthPrincipal.RolePair> pairs = new ArrayList<>();
        for (String code : roleCodes) {
            roleRepository.findByCode(code).ifPresent(role -> {
                AuthPrincipal.RolePair pair = new AuthPrincipal.RolePair();
                pair.setRoleId(role.getRoleId());
                pair.setRoleCode(role.getRoleCode());
                pair.setRoleName(role.getRoleName());
                pairs.add(pair);
            });
        }
        return pairs;
    }

    /**
     * 完成登录并为 HTTP 入口保留本次登录身份。
     *
     * @param username       登录名
     * @param password       样例账户口令
     * @param withCredential 原生认证后端是否需要凭据
     * @return 会话令牌和身份信息
     * @throws IllegalArgumentException 用户不存在或口令不符
     * @throws IllegalStateException    用户已停用
     */
    public Map<String, Object> loginWithPrincipal(String username, String password, boolean withCredential) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new IllegalArgumentException("user not found: " + username));
        if (user.isDisabled()) {
            throw new IllegalStateException("user is disabled: " + username);
        }
        if (!Objects.equals(user.credential(), password)) {
            throw new IllegalArgumentException("invalid password");
        }

        Set<String> roleCodes = listRoleCodesOfUser(user.id());
        AuthPrincipal principal = new AuthPrincipal()
                .setLoginId(user.getId())
                .setUserId(user.getId())
                .setUserCode(user.getUsername())
                .setRoleCode(roleCodes.stream().findFirst().orElse(null))
                .setRoles(buildRolePairs(roleCodes))
                .setPerms(computeEffectivePermissions(user));

        AuthRequest request = AuthRequest.of(user.getId()).setTimeout(7200);
        if (withCredential) {
            request.extra("credential", password);
        }
        request.setPrincipal(principal);
        String token = SubjectKit.login(request);

        Map<String, Object> result = new HashMap<>();
        result.put("token", token);
        result.put("principal", principal);
        return result;
    }

    /**
     * 读取登录状态及已认证用户的授权信息。
     *
     * @return 包含认证标记的当前用户信息
     */
    public Map<String, Object> currentIdentity() {
        AuthPrincipal principal = SubjectKit.getPrincipal();
        Map<String, Object> result = new HashMap<>();
        if (Objects.isNull(principal)) {
            result.put("authenticated", false);
            return result;
        }
        result.put("authenticated", true);
        result.put("loginId", principal.getLoginId());
        result.put("userId", principal.getUserId());
        result.put("userCode", principal.getUserCode());
        List<String> roles = getRoleList(principal);
        result.put("roleCode", roles.stream().findFirst().orElse(null));
        result.put("roles", buildRolePairs(new LinkedHashSet<>(roles)));
        result.put("perms", getPermissionList(principal));
        return result;
    }

    /**
     * 查找必须存在的用户。
     *
     * @param id 用户标识
     * @return 匹配的用户
     * @throws IllegalArgumentException 指定记录不存在
     */
    public User findUser(String id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("user not found: " + id));
    }

    /**
     * 创建并保存用户。
     *
     * @param user 用户
     * @return 新建的用户
     */
    public User createUser(User user) {
        if (StrKit.isBlank(user.getId())) {
            throw new IllegalArgumentException("user.id must not be blank");
        }
        if (userRepository.findById(user.getId()).isPresent()) {
            throw new IllegalStateException("user already exists: " + user.getId());
        }
        validateRoleCodes(user.getRoleCodes());
        return userRepository.save(user);
    }

    /**
     * 更新已提供的用户资料。省略启停状态或角色编码时，原授权保持不变。
     *
     * @param id    用户标识
     * @param patch 需要修改的资料，空角色集合只清除编码关联
     * @return 保存后的用户
     * @throws IllegalArgumentException 用户不存在
     * @throws NoSuchElementException   指定的角色编码不存在
     */
    public User updateUser(String id, UpdateUserCmd patch) {
        User existing = findUser(id);
        validateRoleCodes(patch.getRoleCodes());
        if (Objects.nonNull(patch.getUsername())) {
            existing.setUsername(patch.getUsername());
        }
        if (Objects.nonNull(patch.getDisplayName())) {
            existing.setDisplayName(patch.getDisplayName());
        }
        if (Objects.nonNull(patch.getPassword())) {
            existing.changePassword(patch.getPassword());
        }
        if (Objects.nonNull(patch.getRoleCodes())) {
            existing.setRoleCodes(new LinkedHashSet<>(patch.getRoleCodes()));
        }
        if (Objects.nonNull(patch.getDisabled())) {
            existing.setDisabled(patch.getDisabled());
        }
        return userRepository.save(existing);
    }

    /**
     * 删除用户。
     *
     * @param id 用户标识
     * @return 找到并删除时为真
     */
    public boolean deleteUser(String id) {
        return userRepository.removeById(id);
    }

    /**
     * 检查角色编码存在后为用户授予角色。
     *
     * @param userId   用户标识
     * @param roleCode 角色编码
     * @return 保存后的用户
     */
    public User assignRole(String userId, String roleCode) {
        roleRepository.findByCode(roleCode)
                .orElseThrow(() -> new IllegalArgumentException("role not found: " + roleCode));
        User user = findUser(userId);
        user.getRoleCodes().add(roleCode);
        return userRepository.save(user);
    }

    /**
     * 仅撤销通过编码分配的角色。
     *
     * @param userId   用户标识
     * @param roleCode 角色编码
     * @return 保存后的用户
     */
    public User revokeRole(String userId, String roleCode) {
        User user = findUser(userId);
        user.getRoleCodes().remove(roleCode);
        return userRepository.save(user);
    }

    /**
     * 查找必须存在的角色。
     *
     * @param code 业务编码
     * @return 匹配的角色
     * @throws IllegalArgumentException 指定记录不存在
     */
    public Role findRole(String code) {
        return roleRepository.findByCode(code)
                .orElseThrow(() -> new IllegalArgumentException("role not found: " + code));
    }

    /**
     * 创建并保存角色。
     *
     * @param role 角色
     * @return 新建的角色
     */
    public Role createRole(Role role) {
        if (StrKit.isBlank(role.getCode())) {
            throw new IllegalArgumentException("role.code must not be blank");
        }
        if (roleRepository.findByCode(role.getCode()).isPresent()) {
            throw new IllegalStateException("role already exists: " + role.getCode());
        }
        validatePermissionCodes(role.getPermissionCodes());
        return roleRepository.save(role);
    }

    /**
     * 修改角色名称、说明或按编码授予的权限。
     *
     * @param code  角色业务编码
     * @param patch 需要修改的资料，省略的权限集合保留原值
     * @return 保存后的角色
     * @throws IllegalArgumentException 角色或请求中的权限编码不存在
     */
    public Role updateRole(String code, UpdateRoleCmd patch) {
        Role existing = findRole(code);
        validatePermissionCodes(patch.getPermissionCodes());
        if (Objects.nonNull(patch.getDisplayName())) {
            existing.setDisplayName(patch.getDisplayName());
        }
        if (Objects.nonNull(patch.getDescription())) {
            existing.setDescription(patch.getDescription());
        }
        if (Objects.nonNull(patch.getPermissionCodes())) {
            existing.setPermissionCodes(new LinkedHashSet<>(patch.getPermissionCodes()));
        }
        return roleRepository.save(existing);
    }

    /**
     * 删除角色。
     *
     * @param code 业务编码
     * @return 找到并删除时为真
     */
    public boolean deleteRole(String code) {
        return roleRepository.findByCode(code).map(this::removeRole).orElse(false);
    }

    /**
     * 删除角色并解除用户的两种角色关联，防止重建同名角色时恢复旧授权。
     *
     * @param role 已查到的目标角色
     * @return 删除及关联清理完成后返回真
     */
    private boolean removeRole(Role role) {
        roleRepository.deleteById(role.id());
        for (User user : userRepository.findAll()) {
            boolean matchedId = user.getRoleIds().remove(role.id());
            boolean matchedCode = user.getRoleCodes().remove(role.getRoleCode());
            if (matchedId || matchedCode) {
                userRepository.save(user);
            }
        }
        return true;
    }

    /**
     * 校验权限存在后按编码授予角色。
     *
     * @param roleCode       角色编码
     * @param permissionCode 权限编码
     * @return 保存后的角色
     */
    public Role grantPermission(String roleCode, String permissionCode) {
        permissionRepository.findByCode(permissionCode)
                .orElseThrow(() -> new IllegalArgumentException("permission not found: " + permissionCode));
        Role role = findRole(roleCode);
        role.getPermissionCodes().add(permissionCode);
        return roleRepository.save(role);
    }

    /**
     * 从角色移除通过编码授予的权限。
     *
     * @param roleCode       角色编码
     * @param permissionCode 权限编码
     * @return 保存后的角色
     */
    public Role revokePermission(String roleCode, String permissionCode) {
        Role role = findRole(roleCode);
        role.getPermissionCodes().remove(permissionCode);
        return roleRepository.save(role);
    }

    /**
     * 查找必须存在的权限。
     *
     * @param code 业务编码
     * @return 匹配的权限
     * @throws IllegalArgumentException 指定记录不存在
     */
    public Permission findPermission(String code) {
        return permissionRepository.findByCode(code)
                .orElseThrow(() -> new IllegalArgumentException("permission not found: " + code));
    }

    /**
     * 创建并保存权限。
     *
     * @param permission 权限
     * @return 新建的权限
     */
    public Permission createPermission(Permission permission) {
        if (StrKit.isBlank(permission.getCode())) {
            throw new IllegalArgumentException("permission.code must not be blank");
        }
        if (permissionRepository.findByCode(permission.getCode()).isPresent()) {
            throw new IllegalStateException("permission already exists: " + permission.getCode());
        }
        return permissionRepository.save(permission);
    }

    /**
     * 按权限编码修订展示信息，保留授权关系和启停状态。
     *
     * @param code  权限业务编码
     * @param patch 需要修改的展示名称或说明
     * @return 保存后的权限
     * @throws IllegalArgumentException 指定权限不存在
     */
    public Permission updatePermission(String code, UpdatePermissionCmd patch) {
        Permission existing = findPermission(code);
        if (Objects.nonNull(patch.getDisplayName())) {
            existing.setDisplayName(patch.getDisplayName());
        }
        if (Objects.nonNull(patch.getDescription())) {
            existing.setDescription(patch.getDescription());
        }
        return permissionRepository.save(existing);
    }

    /**
     * 删除权限。
     *
     * @param code 业务编码
     * @return 找到并删除时为真
     */
    public boolean deletePermission(String code) {
        return permissionRepository.findByCode(code).map(this::removePermission).orElse(false);
    }

    /**
     * 删除权限并解除角色关联，保留用户独立持有的直授权限。
     *
     * @param permission 需要从目录移除的权限
     * @return 删除及关联清理完成后返回真
     */
    private boolean removePermission(Permission permission) {
        permissionRepository.deleteById(permission.id());
        for (Role role : roleRepository.findAll()) {
            boolean matchedId = role.getPermissionIds().remove(permission.id());
            boolean matchedCode = role.getPermissionCodes().remove(permission.getPermissionCode());
            if (matchedId || matchedCode) {
                roleRepository.save(role);
            }
        }
        return true;
    }

    /**
     * 校验角色编码后创建带直接授权的账户。
     *
     * @param loginId     与用户标识相同的登录名
     * @param password    样例账户口令
     * @param displayName 展示名称
     * @param roleCodes   角色编码集合
     * @param permissions 用户直接持有的权限编码
     * @return 新建的用户
     */
    public User createUser(String loginId, String password, String displayName, Set<String> roleCodes, Set<String> permissions) {
        if (userRepository.findById(loginId).isPresent()) {
            throw new IllegalStateException("user already exists: " + loginId);
        }
        validateRoleCodes(roleCodes);
        User user = new User(loginId, password, displayName, roleCodes, permissions);
        return userRepository.save(user);
    }

    /**
     * 保存样例用户。
     *
     * @param user 用户
     * @return 保存后的用户
     */
    public User saveUser(User user) {
        return userRepository.save(user);
    }

    /**
     * 按登录名修改用户资料和编码授权，未提供的集合保持原值。
     *
     * @param loginId     与用户标识相同的登录名
     * @param displayName 展示名称
     * @param password    样例账户口令
     * @param roleCodes   角色编码集合
     * @param permissions 用户直接持有的权限编码
     * @return 保存后的用户
     */
    public User updateUser(String loginId, String displayName, String password, Set<String> roleCodes, Set<String> permissions) {
        User existing = userRepository.findById(loginId)
                .orElseThrow(() -> new NoSuchElementException("user not found: " + loginId));
        validateRoleCodes(roleCodes);
        if (Objects.nonNull(displayName)) {
            existing.rename(displayName);
        }
        if (Objects.nonNull(password)) {
            existing.changePassword(password);
        }
        if (Objects.nonNull(roleCodes)) {
            existing.setRoleCodes(new LinkedHashSet<>(roleCodes));
        }
        if (Objects.nonNull(permissions)) {
            existing.assignDirectPermissions(permissions);
        }
        return userRepository.save(existing);
    }

    /**
     * 按与用户标识相同的登录名查找账户。
     *
     * @param loginId 与用户标识相同的登录名
     * @return 匹配的用户
     * @throws NoSuchElementException 用户不存在
     */
    public User findByLoginId(String loginId) {
        return userRepository.findById(loginId)
                .orElseThrow(() -> new NoSuchElementException("user not found: " + loginId));
    }

    /**
     * 创建并保存角色。
     *
     * @param code            业务编码
     * @param name            展示名称
     * @param permissionCodes 角色持有的权限编码集合
     * @return 新建的角色
     */
    public Role createRole(String code, String name, Set<String> permissionCodes) {
        if (roleRepository.findByCode(code).isPresent()) {
            throw new IllegalStateException("role already exists: " + code);
        }
        validatePermissionCodes(permissionCodes);
        return roleRepository.save(new Role(code, name, permissionCodes));
    }

    /**
     * 保存样例角色。
     *
     * @param role 角色
     * @return 保存后的角色
     */
    public Role saveRole(Role role) {
        return roleRepository.save(role);
    }

    /**
     * 更新角色。
     *
     * @param code            业务编码
     * @param name            展示名称
     * @param permissionCodes 角色持有的权限编码集合
     * @return 保存后的角色
     */
    public Role updateRole(String code, String name, Set<String> permissionCodes) {
        Role existing = roleRepository.findByCode(code)
                .orElseThrow(() -> new NoSuchElementException("role not found: " + code));
        validatePermissionCodes(permissionCodes);
        existing.rename(name, null);
        if (Objects.nonNull(permissionCodes)) {
            existing.setPermissionCodes(new LinkedHashSet<>(permissionCodes));
        }
        return roleRepository.save(existing);
    }

    /**
     * 创建并保存权限。
     *
     * @param code        业务编码
     * @param description 说明文字
     * @return 新建的权限
     */
    public Permission createPermission(String code, String description) {
        if (permissionRepository.findByCode(code).isPresent()) {
            throw new IllegalStateException("permission already exists: " + code);
        }
        return permissionRepository.save(new Permission(code, description));
    }

    /**
     * 修改角色前核对所有权限编码，避免只保存了部分变更。
     *
     * @param permissionCodes 新权限编码集合，省略时不修改
     * @throws IllegalArgumentException 任一权限编码在目录中不存在
     */
    private void validatePermissionCodes(Set<String> permissionCodes) {
        if (Objects.nonNull(permissionCodes)) {
            for (String code : permissionCodes) {
                findPermission(code);
            }
        }
    }

    private void validateRoleCodes(Set<String> roleCodes) {
        if (Objects.isNull(roleCodes)) {
            return;
        }
        for (String code : roleCodes) {
            if (!roleRepository.findByCode(code).isPresent()) {
                throw new NoSuchElementException("role not found: " + code);
            }
        }
    }

    /**
     * 验证按登录名管理的账户，拒绝已停用的用户。
     *
     * @param loginId  与用户标识相同的登录名
     * @param password 样例账户口令
     * @return 完成校验的账户
     * @throws NoSuchElementException   用户不存在
     * @throws IllegalArgumentException 用户停用或口令不符
     */
    public User authenticate(String loginId, String password) {
        User user = userRepository.findById(loginId)
                .orElseThrow(() -> new NoSuchElementException("user not found: " + loginId));
        if (user.isDisabled() || !Objects.equals(user.credential(), password)) {
            throw new IllegalArgumentException("invalid credentials");
        }
        return user;
    }
}
