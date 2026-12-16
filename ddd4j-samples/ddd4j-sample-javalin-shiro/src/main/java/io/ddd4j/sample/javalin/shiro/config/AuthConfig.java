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
package io.ddd4j.sample.javalin.shiro.config;

import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.domain.rbac.model.User;
import lombok.extern.slf4j.Slf4j;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.authc.*;
import org.apache.shiro.authc.credential.CredentialsMatcher;
import org.apache.shiro.authc.credential.SimpleCredentialsMatcher;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.mgt.SecurityManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.realm.Realm;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.Subject;

import java.util.Objects;


/**
 * 鉴权配置：引导 Shiro SecurityManager + 基于 RBAC 的自定义 Realm。
 *
 * <p>样例在启动时将 {@link RbacRealm} 交给宿主的鉴权生命周期管理。
 * Realm 通过共享的 {@link RbacService} 查询账号、角色和权限，Shiro 负责凭据匹配。
 * 有效权限由用户直接持有的权限和角色授予的权限合并而来。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public final class AuthConfig {

    /**
     * 限制调用方直接创建 <code>AuthConfig</code> 实例。
     */
    private AuthConfig() {
    }

    /**
     * 初始化 Shiro SecurityManager 并注册到全局。
     *
     * <p>使用 {@link RbacRealm} 完成账号/角色/权限的鉴权与授权委托，
     * 调用方负责管理全局 SecurityManager 的生命周期。
     *
     * @param rbacService RBAC 业务服务（用于派生有效权限）
     */
    public static void initShiro(RbacService rbacService) {
        // 1. 构造基于 RBAC 的 Realm
        Realm realm = new RbacRealm(rbacService);

        // 2. 构造 SecurityManager（使用 Shiro 默认实现）
        SecurityManager securityManager = new org.apache.shiro.mgt.DefaultSecurityManager(realm);

        // 3. 注册到全局
        SecurityUtils.setSecurityManager(securityManager);

        log.info("Shiro SecurityManager initialized with RBAC realm: {}", realm.getName());
    }

    /**
     * 创建简单凭据匹配器（明文密码比对，仅供演示）。
     *
     * @return 凭据匹配器
     */
    public static CredentialsMatcher createSimpleCredentialsMatcher() {
        return new SimpleCredentialsMatcher();
    }

    /**
     * 获取当前线程的 Shiro Subject（辅助方法）。
     *
     * @return 当前主体
     */
    public static Subject currentSubject() {
        return SecurityUtils.getSubject();
    }

    // ====================================================================
    // 内部：基于 RBAC 的自定义 Shiro Realm
    // ====================================================================

    /**
     * 基于 RBAC 仓储的 Shiro Realm。
     *
     * <p>认证：通过 {@link RbacService#getUser(String)} 查询账号，由 Shiro 匹配凭据。
     * 授权：由共享服务派生角色与权限集合（{@link RbacService#listPermissionCodesOfUser}）。
     *
     * <p>本类仅在 Shiro Realm 层做账号/权限映射，业务代码完全不感知 Shiro。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static class RbacRealm extends AuthorizingRealm {

        /**
         * 执行基于角色的授权与分配操作的应用服务。
         */
        private final RbacService rbacService;

        /**
         * 创建 RBAC Realm。
         *
         * @param rbacService RBAC 服务
         */
        public RbacRealm(RbacService rbacService) {
            this.rbacService = rbacService;
            setName("rbacRealm");
            setCredentialsMatcher(new SimpleCredentialsMatcher());
        }

        /**
         * 根据提交的凭据创建 Shiro 可校验的认证信息。
         *
         * @param token 由 Shiro 传入用于认证的原生登录令牌
         * @return 与示例账号对应的认证信息
         * @throws AuthenticationException 装配示例或处理当前 HTTP 请求失败
         */
        @Override
        protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) throws AuthenticationException {
            UsernamePasswordToken upt = (UsernamePasswordToken) token;
            String loginId = upt.getUsername();
            User user = rbacService.getUser(loginId);
            if (Objects.isNull(user)) {
                throw new UnknownAccountException("user not found: " + loginId);
            }
            if (user.isDisabled()) {
                throw new DisabledAccountException("disabled user");
            }
            // 只向 Shiro 提供校验信息，凭据比对由 Realm 配置的匹配器执行。
            return new SimpleAuthenticationInfo(user, user.credential().toCharArray(), getName());
        }

        /**
         * 查找当前主体对应的角色和权限并返回给 Shiro。
         *
         * @param principals 当前 Shiro 会话中已认证的身份信息
         * @return 用于角色和权限检查的授权信息
         */
        @Override
        protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
            Object primary = principals.getPrimaryPrincipal();
            if (!(primary instanceof User)) {
                return new SimpleAuthorizationInfo();
            }
            User user = (User) primary;

            SimpleAuthorizationInfo info = new SimpleAuthorizationInfo();
            info.addRoles(rbacService.listRoleCodesOfUser(user.id()));
            info.addStringPermissions(rbacService.listPermissionCodesOfUser(user.id()));
            return info;
        }
    }

}
