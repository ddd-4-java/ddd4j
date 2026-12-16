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
package io.ddd4j.sample.bootstrap.auth;

import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.bootstrap.rbac.RbacConfig;
import io.ddd4j.sample.domain.rbac.model.User;
import org.apache.shiro.authc.AuthenticationInfo;
import org.apache.shiro.authc.AuthenticationToken;
import org.apache.shiro.authc.SimpleAuthenticationInfo;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.subject.PrincipalCollection;

import java.util.Objects;

/**
 * 由共享授权服务提供账户和交易权限，Shiro 校验凭据并管理会话。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class TradeRealm extends AuthorizingRealm {

    private final RbacService accounts;
    private final boolean includeRoles;

    /**
     * 简化交易入口只向 Shiro 提供交易权限。
     */
    public TradeRealm() {
        this(RbacConfig.tradeAccounts(), false);
    }

    /**
     * 由宿主选择账户数据及是否向 Shiro 提供角色。
     *
     * @param accounts     当前应用持有的授权服务
     * @param includeRoles 是否向 Shiro 发布角色编码，权限计算始终包含角色授权
     */
    public TradeRealm(RbacService accounts, boolean includeRoles) {
        this.accounts = Objects.requireNonNull(accounts);
        this.includeRoles = includeRoles;
    }

    /**
     * 根据登录名查找供 Shiro 校验的身份信息。
     *
     * @param token 登录请求中的原生凭据
     * @return 账户标识和用于匹配的凭据
     * @throws UnknownAccountException 账户不存在或已停用
     */
    @Override
    protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) {
        String user = String.valueOf(token.getPrincipal());
        User account = accounts.getUser(user);
        if (Objects.isNull(account) || account.isDisabled()) {
            throw new UnknownAccountException("unknown sample account");
        }
        return new SimpleAuthenticationInfo(user, account.credential(), getName());
    }

    /**
     * 加载 Shiro 用于权限和角色判定的信息。
     *
     * @param principals 当前登录账号的身份集合
     * @return 当前用户的有效权限以及宿主选择提供的角色
     */
    @Override
    protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
        SimpleAuthorizationInfo result = new SimpleAuthorizationInfo();
        String userId = String.valueOf(principals.getPrimaryPrincipal());
        if (includeRoles) {
            result.setRoles(accounts.listRoleCodesOfUser(userId));
        }
        result.setStringPermissions(accounts.listPermissionCodesOfUser(userId));
        return result;
    }
}
