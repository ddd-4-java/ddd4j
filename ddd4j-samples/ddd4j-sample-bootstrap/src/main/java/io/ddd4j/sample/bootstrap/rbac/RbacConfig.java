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
package io.ddd4j.sample.bootstrap.rbac;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.app.rbac.TradeAction;
import io.ddd4j.sample.app.rbac.TradeMember;
import io.ddd4j.sample.app.rbac.TradeMembership;
import io.ddd4j.sample.domain.rbac.model.Permission;
import io.ddd4j.sample.domain.rbac.model.Role;
import io.ddd4j.sample.domain.rbac.model.User;
import io.ddd4j.sample.domain.rbac.repository.PermissionRepository;
import io.ddd4j.sample.domain.rbac.repository.RoleRepository;
import io.ddd4j.sample.domain.rbac.repository.UserRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryPermissionRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryRoleRepository;
import io.ddd4j.sample.infrastructure.rbac.InMemoryUserRepository;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 样例授权数据工厂。每个宿主只使用当前应用自己的仓储和授权数据。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class RbacConfig {

    private RbacConfig() {
    }

    /**
     * 初始化按 ID 关联的用户、角色与权限。
     *
     * @param userRepository       当前应用的用户仓储
     * @param roleRepository       当前应用的角色仓储
     * @param permissionRepository 当前应用的权限仓储
     */
    public static void initRbacData(UserRepository userRepository,
                                    RoleRepository roleRepository,
                                    PermissionRepository permissionRepository) {
        // 1) 创建权限
        Permission pUserAdd = new Permission("P001", "user:add", "新增用户", "user", Permission.Status.ENABLED);
        Permission pUserDelete = new Permission("P002", "user:delete", "删除用户", "user", Permission.Status.ENABLED);
        Permission pUserList = new Permission("P003", "user:list", "查询用户", "user", Permission.Status.ENABLED);
        Permission pRoleAdd = new Permission("P004", "role:add", "新增角色", "role", Permission.Status.ENABLED);
        Permission pGoodsView = new Permission("P005", "goods:view", "查看商品", "goods", Permission.Status.ENABLED);
        Permission pOrderPay = new Permission("P006", "order:pay", "订单支付", "order", Permission.Status.ENABLED);

        permissionRepository.save(pUserAdd);
        permissionRepository.save(pUserDelete);
        permissionRepository.save(pUserList);
        permissionRepository.save(pRoleAdd);
        permissionRepository.save(pGoodsView);
        permissionRepository.save(pOrderPay);

        // 2) 创建角色并分配权限
        Role adminRole = new Role("R001", "admin", "超级管理员", "拥有全部权限", Role.Status.ENABLED);
        adminRole.assignPermissions(new HashSet<>(Arrays.asList("P001", "P002", "P003", "P004", "P005", "P006")));

        Role userRole = new Role("R002", "user", "普通用户", "基础用户角色", Role.Status.ENABLED);
        userRole.assignPermissions(new HashSet<>(Arrays.asList("P003", "P005")));

        Role managerRole = new Role("R003", "manager", "业务管理员", "管理商品和订单", Role.Status.ENABLED);
        managerRole.assignPermissions(new HashSet<>(Arrays.asList("P003", "P005", "P006")));

        roleRepository.save(adminRole);
        roleRepository.save(userRole);
        roleRepository.save(managerRole);

        // 3) 创建用户并分配角色
        User admin = new User("10001", "admin", "admin", "管理员", User.Status.ENABLED);
        admin.assignRoles(new HashSet<>(Collections.singletonList("R001")));

        User user = new User("10002", "user", "user", "张三", User.Status.ENABLED);
        user.assignRoles(new HashSet<>(Collections.singletonList("R002")));

        User disabled = new User("10003", "disabled", "disabled", "李四（已禁用）", User.Status.DISABLED);
        disabled.assignRoles(new HashSet<>(Collections.singletonList("R002")));

        userRepository.save(admin);
        userRepository.save(user);
        userRepository.save(disabled);
    }

    /**
     * 初始化按登录名分配角色及直接权限的账户。
     *
     * @param rbacService 当前应用的授权服务
     */
    public static void initSeedData(RbacService rbacService) {
        // 编码授权也经过权限目录，删除或禁用后对现有会话立即生效。
        Set<String> adminPermissions = new LinkedHashSet<>(ImmutableList.of("user:list", "user:add", "user:update",
                "user:delete", "order:create", "order:pay", "order:ship", "order:cancel", "permission:list", "role:list"));
        adminPermissions.forEach(code -> rbacService.createPermission(code, code));
        rbacService.createPermission("order:read", "订单只读");
        // ==================== 种子角色 ====================
        // admin：拥有全部权限
        rbacService.saveRole(new Role("admin", "管理员", adminPermissions));
        // user：拥有基本业务权限
        rbacService.saveRole(new Role("user", "普通用户",
                new LinkedHashSet<>(ImmutableList.of("user:list", "order:create", "order:pay"))));

        rbacService.saveRole(new Role("reader", "只读用户",
                new LinkedHashSet<>(ImmutableList.of("order:read"))));

        // ==================== 种子用户 ====================
        // admin：admin 角色
        rbacService.saveUser(new User("admin", "admin123", "管理员",
                ImmutableSet.of("admin"), ImmutableSet.of()));
        // zhangsan：user 角色（业务授权：直接拥有 order:pay）
        rbacService.saveUser(new User("zhangsan", "pass123", "张三",
                ImmutableSet.of("user"), ImmutableSet.of("order:pay")));
        // lisi：user 角色（无额外权限）
        rbacService.saveUser(new User("lisi", "pass123", "李四",
                ImmutableSet.of("user"), ImmutableSet.of()));
        rbacService.saveUser(new User("reader", "sample-password", "订单只读用户",
                ImmutableSet.of("reader"), ImmutableSet.of()));
    }

    /**
     * 清空当前应用的授权仓储，恢复按编码授权的初始数据。
     *
     * @param userRepository       当前应用的用户仓储
     * @param roleRepository       当前应用的角色仓储
     * @param permissionRepository 当前应用的权限仓储
     */
    public static void reset(InMemoryUserRepository userRepository, InMemoryRoleRepository roleRepository,
                             InMemoryPermissionRepository permissionRepository) {
        userRepository.clear();
        roleRepository.clear();
        permissionRepository.clear();

        // 1. 权限
        permissionRepository.save(new Permission("user:list", "用户列表", "查询用户列表"));
        permissionRepository.save(new Permission("user:add", "新增用户", "新增用户"));
        permissionRepository.save(new Permission("user:delete", "删除用户", "删除用户"));
        permissionRepository.save(new Permission("order:pay", "支付订单", "支付订单"));
        permissionRepository.save(new Permission("order:cancel", "取消订单", "取消订单"));
        permissionRepository.save(new Permission("admin:dashboard", "管理面板", "访问管理面板"));

        // 2. 角色（绑定权限）
        Role admin = new Role("admin", "管理员", "拥有全部权限", new HashSet<>(java.util.Arrays.asList(
                "user:list", "user:add", "user:delete",
                "order:pay", "order:cancel", "admin:dashboard")));
        roleRepository.save(admin);

        Role user = new Role("user", "普通用户", "基础用户", new HashSet<>(java.util.Arrays.asList("user:list")));
        roleRepository.save(user);

        // 3. 用户（绑定角色）
        userRepository.save(new User("u-admin", "admin", "管理员", "123456",
                new HashSet<>(java.util.Arrays.asList("admin", "user")), false));
        userRepository.save(new User("u-user", "user", "普通用户", "123456",
                new HashSet<>(java.util.Arrays.asList("user")), false));
        userRepository.save(new User("u-disabled", "disabled", "已禁用用户", "123456",
                new HashSet<>(java.util.Arrays.asList("user")), true));
    }

    /**
     * 为简化交易入口创建独立的读写用户和只读用户。
     *
     * @return 持有本次启动数据的授权服务
     */
    public static RbacService tradeAccounts() {
        RbacService service = newService();
        service.createPermission("order:read", "订单只读");
        service.saveRole(new Role("sample", "交易访客", ImmutableSet.of("order:read")));
        service.createUser("alice", "sample-password", "交易用户", ImmutableSet.of("sample"), ImmutableSet.of("order:write"));
        service.createUser("reader", "sample-password", "只读用户", ImmutableSet.of("sample"), ImmutableSet.of());
        return service;
    }

    /**
     * 装配传统 Spring MVC 的演示账号。两种后端提供相同的读写范围，保留各自的角色信息。
     *
     * @param writerRole 为真时通过写入者角色授权，为假时直接向用户授权
     * @return 仅供当前 Web 应用使用的授权服务
     */
    public static RbacService springAccounts(boolean writerRole) {
        RbacService service = newService();
        Set<String> read = ImmutableSet.of("order:read", TradeAction.GOODS_QUERY.getCode(), TradeAction.ORDER_QUERY.getCode());
        // 明确列出可写操作，取消订单和未来新增的权限不会自动授予写入者。
        Set<String> permissions = new LinkedHashSet<>(read);
        permissions.addAll(ImmutableList.of("order:write", TradeAction.ORDER_CREATE.getCode(), TradeAction.ORDER_PAY.getCode(),
                TradeAction.ORDER_FULFILL.getCode(), TradeAction.GOODS_CREATE.getCode(), TradeAction.GOODS_UPDATE.getCode(),
                TradeAction.GOODS_DELETE.getCode(), TradeAction.GOODS_SALE.getCode(), TradeAction.SKU_PRICE.getCode()));
        permissions.forEach(code -> service.createPermission(code, code));
        service.createRole("reader", "只读用户", read);
        service.createUser("alice", "demo-password", "只读用户", ImmutableSet.of("reader"), ImmutableSet.of());
        if (writerRole) {
            service.createRole("writer", "写入者", permissions);
        }
        service.createUser("writer", "demo-password", "写入者",
                writerRole ? ImmutableSet.of("writer") : ImmutableSet.of(), writerRole ? ImmutableSet.of() : permissions);
        return service;
    }

    /**
     * 给 XML WAR 绑定服务端租户和稳定数字操作人。实际业务从成员表读取相同关系。
     *
     * @param accounts 本应用的授权服务
     * @param tenant   环境配置的演示租户
     * @return 交易应用的租户成员权限
     */
    public static TradeMembership springMembers(RbacService accounts, String tenant) {
        if (StrKit.isBlank(tenant) || tenant.length() > 32 || tenant.contains(",") || !tenant.equals(tenant.trim())) {
            throw new IllegalArgumentException("演示租户标识无效");
        }
        return new TradeMembership(accounts, ImmutableMap.of(
                "alice", new TradeMember("alice", 1001L, tenant),
                "writer", new TradeMember("writer", 1002L, tenant)));
    }

    /**
     * 创建互相隔离的用户、角色和权限仓储。
     *
     * @return 尚未初始化演示账号的授权服务
     */
    private static RbacService newService() {
        return new RbacService(new InMemoryUserRepository(), new InMemoryRoleRepository(),
                new InMemoryPermissionRepository());
    }
}
