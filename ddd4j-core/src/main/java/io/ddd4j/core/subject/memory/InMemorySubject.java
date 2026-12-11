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
package io.ddd4j.core.subject.memory;

import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.auth.AuthRequest;
import io.ddd4j.core.auth.event.AuthFailedEvent;
import io.ddd4j.core.auth.event.AuthSucceededEvent;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.TokenScopedSubject;
import io.ddd4j.kit.lang.StrKit;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 内存版 {@link Subject} 实现，提供进程内会话。
 *
 * <p><b>用途</b>：本地开发、单元测试、示例工程的 Subject 实现。
 * 生产环境应替换为基于 sa-token / shiro / spring-security 的实现。
 *
 * <p>主体实例共享会话索引。后台调用的当前令牌绑定到线程，请求视图持有独立的当前令牌。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 3.0.0
 */
@SuppressWarnings("unchecked")
public class InMemorySubject implements TokenScopedSubject {

    /** 沿用原默认本地缓存的单索引容量。 */
    private static final int MAXIMUM_ENTRIES = 1000;
    /** 表示账号永久禁用的标记值。 */
    private static final long PERMANENT_DISABLE = -1L;

    /** 保证同一次会话变更的各个索引在同一临界区更新。 */
    private static final Object SESSION_LOCK = new Object();
    /** 令牌到认证主体的索引。 */
    private static final Map<String, AuthPrincipal> PRINCIPALS_BY_TOKEN = new SessionIndex<>();
    /** 登录标识到认证主体的索引。 */
    private static final Map<String, AuthPrincipal> PRINCIPALS_BY_LOGIN_ID = new SessionIndex<>();
    /** 登录标识到当前会话令牌的索引。 */
    private static final Map<String, String> TOKENS_BY_LOGIN_ID = new SessionIndex<>();
    /** 登录标识到禁用截止时间的索引。 */
    private static final Map<String, Long> DISABLED_UNTIL = new SessionIndex<>();
    /** 后台调用当前线程绑定的令牌。 */
    private static final ThreadLocal<String> CURRENT_TOKEN = new ThreadLocal<>();

    /**
     * 消费登录、退出和会话变更等认证事件的回调。
     */
    private final Consumer<Object> eventPublisher;

    /** 非空时，当前凭证属于单个请求，不使用后台调用的线程绑定。 */
    private final AtomicReference<String> requestToken;

    /**
     * 创建使用进程内会话索引的主体。
     *
     * @param eventPublisher ddd4j 通用事件发布者 SPI（接受任意事件对象）
     */
    public InMemorySubject(Consumer<Object> eventPublisher) {
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        requestToken = null;
    }

    /**
     * 复用原认证后端的会话索引与事件发布器，为当前请求分配独立凭证。
     *
     * @param backend 签发及验证令牌的内存后端
     * @param token 当前请求的凭证，匿名请求为空
     */
    private InMemorySubject(InMemorySubject backend, String token) {
        eventPublisher = backend.eventPublisher;
        requestToken = new AtomicReference<>(token);
    }

    /**
     * 创建请求专用视图；权限查询、刷新和退出都使用该视图自己的当前凭证。
     *
     * @param token 当前请求令牌，匿名视图为空
     * @return 与原后端共享会话存储的独立主体
     */
    @Override
    public Subject forToken(String token) {
        // 自定义子类可能改写权限判定；它可以重写本方法构造保留其策略的会话视图。
        return getClass() == InMemorySubject.class ? new InMemorySubject(this, token) : this;
    }

    /**
     * 绑定会话凭证（典型用法：HTTP filter 解析 Bearer Token 后调用）。
     *
     * @param token 会话凭证
     */
    public void bind(String token) {
        if (Objects.nonNull(principalByToken(token))) {
            setCurrentToken(token);
        }
    }

    /**
     * 清理当前线程绑定的凭证（典型用法：HTTP filter 在 finally 块调用）。
     */
    public void clear() {
        clearCurrentToken();
    }

    /**
     * 读取当前会话的认证主体。
     *
     * <p>此实现调用 <code>currentToken()</code>。</p>
     *
     * @param <T> AuthPrincipal 子类型
     * @return 当前会话绑定的主体
     */
    @Override
    public <T extends AuthPrincipal> T getPrincipal() {
        String token = currentToken();
        if (Objects.isNull(token)) {
            return null;
        }
        return (T) principalByToken(token);
    }

    /**
     * 查询指定登录标识关联的认证主体。
     *
     * <p>此实现调用 <code>principalByLoginId(loginId)</code>。</p>
     *
     * @param <T> AuthPrincipal 子类型
     * @param loginId 登录账号 ID
     * @return 给定登录标识关联的主体
     */
    @Override
    public <T extends AuthPrincipal> T getPrincipalByLoginId(Object loginId) {
        return (T) principalByLoginId(loginId);
    }

    /**
     * 查询指定令牌关联的认证主体。
     *
     * <p>此实现调用 <code>principalByToken(tokenValue)</code>。</p>
     *
     * @param <T> AuthPrincipal 子类型
     * @param tokenValue 会话凭证（Token / SessionId）
     * @return 给定令牌关联的主体
     */
    @Override
    public <T extends AuthPrincipal> T getPrincipalByToken(String tokenValue) {
        return (T) principalByToken(tokenValue);
    }

    /**
     * 以传入的凭据启动认证会话。
     *
     * <p>此实现调用 <code>validate(request)</code>。</p>
     *
     * @param request 登录请求（loginId + 密码 + 扩展信息 + 有效期）
     * @return 实际返回<code>token</code>
     */
    @Override
    public String login(AuthRequest request) {
        try {
            AuthPrincipal principal;
            String token;
            synchronized (SESSION_LOCK) {
                validate(request);
                principal = normalizePrincipal(request);
                token = createToken(request);
                String loginId = loginKey(request.getLoginId());
                PRINCIPALS_BY_TOKEN.put(token, principal);
                PRINCIPALS_BY_LOGIN_ID.put(loginId, principal);
                TOKENS_BY_LOGIN_ID.put(loginId, token);
                setCurrentToken(token);
            }
            eventPublisher.accept(new AuthSucceededEvent(request, principal, token, Instant.now()));
            return token;
        } catch (RuntimeException exception) {
            eventPublisher.accept(new AuthFailedEvent(request, exception.getMessage(), Instant.now()));
            throw exception;
        }
    }

    /**
     * 结束由当前调用指定的认证会话。
     *
     * <p>此实现调用 <code>currentToken()</code>。</p>
     */
    @Override
    public void logout() {
        synchronized (SESSION_LOCK) {
            String token = currentToken();
            if (Objects.isNull(token)) {
                return;
            }
            AuthPrincipal principal = PRINCIPALS_BY_TOKEN.remove(token);
            if (Objects.nonNull(principal)) {
                String loginId = loginKey(principal.getLoginId());
                PRINCIPALS_BY_LOGIN_ID.remove(loginId);
                TOKENS_BY_LOGIN_ID.remove(loginId);
            }
            clearCurrentToken();
        }
    }

    /**
     * 结束由当前调用指定的认证会话。
     *
     * <p>此实现调用 <code>loginKey(loginId)</code>。</p>
     *
     * @param loginId 账号 ID
     */
    @Override
    public void logout(Object loginId) {
        String key = loginKey(loginId);
        synchronized (SESSION_LOCK) {
            String token = TOKENS_BY_LOGIN_ID.remove(key);
            if (Objects.nonNull(token)) {
                PRINCIPALS_BY_TOKEN.remove(token);
            }
            PRINCIPALS_BY_LOGIN_ID.remove(key);
            if (Objects.equals(token, currentToken())) {
                clearCurrentToken();
            }
        }
    }

    /**
     * 强制结束指定身份关联的登录会话。
     *
     * <p>此实现调用 <code>logout(loginId)</code>。</p>
     *
     * @param loginId 账号 ID
     */
    @Override
    public void kickout(Object loginId) {
        logout(loginId);
    }

    /**
     * 刷新当前实现所持有的数据或状态。
     *
     * <p>此实现调用 <code>getPrincipal()</code>。</p>
     *
     * @return 根据执行路径返回<code>null</code>、<code>newToken</code>
     */
    @Override
    public String refresh() {
        synchronized (SESSION_LOCK) {
            AuthPrincipal principal = getPrincipal();
            if (Objects.isNull(principal)) {
                return null;
            }
            String oldToken = currentToken();
            String newToken = "refresh:" + UUID.randomUUID();
            String loginId = loginKey(principal.getLoginId());
            PRINCIPALS_BY_TOKEN.remove(oldToken);
            PRINCIPALS_BY_TOKEN.put(newToken, principal);
            TOKENS_BY_LOGIN_ID.put(loginId, newToken);
            setCurrentToken(newToken);
            return newToken;
        }
    }

    /**
     * 校验当前调用传入的数据或凭据。
     *
     * <p>此实现调用 <code>getPrincipalByToken(token)</code>。</p>
     *
     * @param <T> AuthPrincipal 子类型
     * @param token 会话凭证
     * @return 实际返回<code>getPrincipalByToken(token)</code>
     */
    @Override
    public <T extends AuthPrincipal> T verify(String token) {
        return getPrincipalByToken(token);
    }

    /**
     * 检查身份是否拥有指定权限。
     *
     * <p>此实现调用 <code>hasPermission(getPrincipal(), permission)</code>。</p>
     *
     * @param permission 权限标识（如 {@code "order:create"}）
     * @return 请求的权限被授予时为真
     */
    @Override
    public boolean isPermitted(String permission) {
        return hasPermission(getPrincipal(), permission);
    }

    /**
     * 检查身份是否拥有指定权限。
     *
     * <p>此实现调用 <code>hasPermission(getPrincipalByLoginId(loginId), permission)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param permission 权限标识
     * @return 请求的权限被授予时为真
     */
    @Override
    public boolean isPermitted(Object loginId, String permission) {
        return hasPermission(getPrincipalByLoginId(loginId), permission);
    }

    /**
     * 检查身份是否拥有指定权限。
     *
     * <p>此实现调用 <code>permissionChecks(getPrincipal(), permissions)</code>。</p>
     *
     * @param permissions 权限标识列表
     * @return 请求的权限被授予时为真
     */
    @Override
    public boolean[] isPermitted(String... permissions) {
        return permissionChecks(getPrincipal(), permissions);
    }

    /**
     * 检查身份是否拥有指定权限。
     *
     * <p>此实现调用 <code>permissionChecks(getPrincipalByLoginId(loginId), permissions)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param permissions 权限标识列表
     * @return 请求的权限被授予时为真
     */
    @Override
    public boolean[] isPermitted(Object loginId, String... permissions) {
        return permissionChecks(getPrincipalByLoginId(loginId), permissions);
    }

    /**
     * 检查身份是否具有给定权限中的任意一项。
     *
     * <p>此实现调用 <code>isPermitted(permissions)</code>。</p>
     *
     * @param permissions 权限标识列表
     * @return 至少有一项请求权限被授予时为真
     */
    @Override
    public boolean isPermittedAny(String... permissions) {
        for (boolean permitted : isPermitted(permissions)) {
            if (permitted) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查身份是否具有给定权限中的任意一项。
     *
     * <p>此实现调用 <code>isPermitted(loginId, permissions)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param permissions 权限标识列表
     * @return 至少有一项请求权限被授予时为真
     */
    @Override
    public boolean isPermittedAny(Object loginId, String... permissions) {
        for (boolean permitted : isPermitted(loginId, permissions)) {
            if (permitted) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查身份是否具有全部给定权限。
     *
     * <p>此实现调用 <code>allTrue(isPermitted(permissions))</code>。</p>
     *
     * @param permissions 权限标识列表
     * @return 所有请求权限都被授予时为真
     */
    @Override
    public boolean isPermittedAll(String... permissions) {
        return allTrue(isPermitted(permissions));
    }

    /**
     * 检查身份是否具有全部给定权限。
     *
     * <p>此实现调用 <code>allTrue(isPermitted(loginId, permissions))</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param permissions 权限标识列表
     * @return 所有请求权限都被授予时为真
     */
    @Override
    public boolean isPermittedAll(Object loginId, String... permissions) {
        return allTrue(isPermitted(loginId, permissions));
    }

    /**
     * \u68c0\u67e5\u7ed9\u5b9a\u6807\u8bc6\u662f\u5426\u5339\u914d\u4e3b\u4f53\u7684\u89d2\u8272\u7f16\u7801\u6216\u7f16\u53f7\u3002
     * @param roleIdentifier \u5f85\u68c0\u67e5\u7684\u89d2\u8272\u6807\u8bc6
     * @return \u5b58\u5728\u5339\u914d\u89d2\u8272\u65f6\u8fd4\u56de true
     */
    @Override
    public boolean hasRole(String roleIdentifier) {
        return hasRole(getPrincipal(), roleIdentifier);
    }

    /**
     * \u68c0\u67e5\u7ed9\u5b9a\u6807\u8bc6\u662f\u5426\u5339\u914d\u4e3b\u4f53\u7684\u89d2\u8272\u7f16\u7801\u6216\u7f16\u53f7\u3002
     * @param loginId \u767b\u5f55\u6807\u8bc6
     * @param roleIdentifier \u5f85\u68c0\u67e5\u7684\u89d2\u8272\u6807\u8bc6
     * @return \u5b58\u5728\u5339\u914d\u89d2\u8272\u65f6\u8fd4\u56de true
     */
    @Override
    public boolean hasRole(Object loginId, String roleIdentifier) {
        return hasRole(getPrincipalByLoginId(loginId), roleIdentifier);
    }

    /**
     * 按输入顺序逐项判断身份的角色归属。
     *
     * <p>此实现调用 <code>roleChecks(getPrincipal(), roleIdentifiers)</code>。</p>
     *
     * @param roleIdentifiers 角色标识列表
     * @return 实际返回<code>roleChecks(getPrincipal(), roleIdentifiers)</code>
     */
    @Override
    public boolean[] hasRoles(String... roleIdentifiers) {
        return roleChecks(getPrincipal(), roleIdentifiers);
    }

    /**
     * 按输入顺序逐项判断身份的角色归属。
     *
     * <p>此实现调用 <code>roleChecks(getPrincipalByLoginId(loginId), roleIdentifiers)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param roleIdentifiers 角色标识列表
     * @return 实际返回<code>roleChecks(getPrincipalByLoginId(loginId), roleIdentifiers)</code>
     */
    @Override
    public boolean[] hasRoles(Object loginId, String... roleIdentifiers) {
        return roleChecks(getPrincipalByLoginId(loginId), roleIdentifiers);
    }

    /**
     * 检查身份是否具有给定角色中的任意一个。
     *
     * <p>此实现调用 <code>hasRoles(roleIdentifiers)</code>。</p>
     *
     * @param roleIdentifiers 角色标识列表
     * @return 至少具有一个指定角色时为真
     */
    @Override
    public boolean hasAnyRole(String... roleIdentifiers) {
        for (boolean hasRole : hasRoles(roleIdentifiers)) {
            if (hasRole) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查身份是否具有给定角色中的任意一个。
     *
     * <p>此实现调用 <code>hasRoles(loginId, roleIdentifiers)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param roleIdentifiers 角色标识列表
     * @return 至少具有一个指定角色时为真
     */
    @Override
    public boolean hasAnyRole(Object loginId, String... roleIdentifiers) {
        for (boolean hasRole : hasRoles(loginId, roleIdentifiers)) {
            if (hasRole) {
                return true;
            }
        }
        return false;
    }

    /**
     * 检查身份是否具有全部给定角色。
     *
     * <p>此实现调用 <code>allTrue(hasRoles(roleIdentifiers))</code>。</p>
     *
     * @param roleIdentifiers 角色标识列表
     * @return 具有全部指定角色时为真
     */
    @Override
    public boolean hasAllRole(String... roleIdentifiers) {
        return allTrue(hasRoles(roleIdentifiers));
    }

    /**
     * 检查身份是否具有全部给定角色。
     *
     * <p>此实现调用 <code>allTrue(hasRoles(loginId, roleIdentifiers))</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @param roleIdentifiers 角色标识列表
     * @return 具有全部指定角色时为真
     */
    @Override
    public boolean hasAllRole(Object loginId, String... roleIdentifiers) {
        return allTrue(hasRoles(loginId, roleIdentifiers));
    }

    /**
     * 检查当前会话是否已经认证。
     *
     * <p>此实现调用 <code>getPrincipal()</code>。</p>
     *
     * @return 当前会话通过身份认证时为真
     */
    @Override
    public boolean isAuthenticated() {
        return Objects.nonNull(getPrincipal());
    }

    /**
     * 检查当前会话是否已经认证。
     *
     * <p>此实现调用 <code>principalByLoginId(loginId)</code>。</p>
     *
     * @param loginId 用户账号 ID
     * @return 当前会话通过身份认证时为真
     */
    @Override
    public boolean isAuthenticated(Object loginId) {
        return Objects.nonNull(principalByLoginId(loginId));
    }

    /**
     * 判断当前身份是否由记住登录状态恢复。
     *
     * @return 此实现返回<code>false</code>
     */
    @Override
    public boolean isRemembered() {
        return false;
    }

    /**
     * 检查当前认证实现是否将给定设备识别为受信设备。
     *
     * <p>此实现调用 <code>getPrincipal()</code>。</p>
     *
     * @param deviceId 设备标识
     * @return 实际返回<code>Objects.nonNull(principal) &amp;&amp; Objects.equals(principal.getDeviceId(), deviceId)</code>
     */
    @Override
    public boolean isTrustDeviceId(String deviceId) {
        AuthPrincipal principal = getPrincipal();
        return Objects.nonNull(principal) && Objects.equals(principal.getDeviceId(), deviceId);
    }

    /**
     * 检查当前认证实现是否将给定设备识别为受信设备。
     *
     * <p>此实现调用 <code>getPrincipalByLoginId(userId)</code>。</p>
     *
     * @param userId 用户 ID
     * @param deviceId 设备标识
     * @return 实际返回<code>Objects.nonNull(principal) &amp;&amp; Objects.equals(principal.getDeviceId(), deviceId)</code>
     */
    @Override
    public boolean isTrustDeviceId(Object userId, String deviceId) {
        AuthPrincipal principal = getPrincipalByLoginId(userId);
        return Objects.nonNull(principal) && Objects.equals(principal.getDeviceId(), deviceId);
    }

    /**
     * 封禁账号，被封禁的账号在封禁期内无法登录。
     *
     * <p>此实现调用 <code>Instant.now().plusSeconds(timeout).getEpochSecond()</code>。</p>
     *
     * @param loginId 账号 ID
     * @param timeout 封禁时长（秒），{@code -1} 代表永久封禁
     */
    @Override
    public void disable(Object loginId, long timeout) {
        long disabledUntil = timeout < 0 ? PERMANENT_DISABLE : Instant.now().plusSeconds(timeout).getEpochSecond();
        synchronized (SESSION_LOCK) {
            DISABLED_UNTIL.put(loginKey(loginId), disabledUntil);
        }
    }

    /**
     * 判断当前限制是否禁止指定身份执行相应操作。
     *
     * <p>其中已到期的禁用记录会被清除。</p>
     *
     * @param loginId 账号 ID
     * @return 根据执行路径返回<code>false</code>、<code>true</code>、<code>disabled</code>
     */
    @Override
    public boolean isDisabled(Object loginId) {
        String key = loginKey(loginId);
        synchronized (SESSION_LOCK) {
            Long disabledUntil = DISABLED_UNTIL.get(key);
            if (Objects.isNull(disabledUntil)) {
                return false;
            }
            if (Objects.equals(disabledUntil, PERMANENT_DISABLE)) {
                return true;
            }
            boolean disabled = disabledUntil > Instant.now().getEpochSecond();
            if (!disabled) {
                DISABLED_UNTIL.remove(key);
            }
            return disabled;
        }
    }

    /**
     * 解除指定身份的禁用限制。
     *
     * <p>清除该账号的禁用记录。</p>
     *
     * @param loginId 账号 ID
     */
    @Override
    public void untieDisable(Object loginId) {
        synchronized (SESSION_LOCK) {
            DISABLED_UNTIL.remove(loginKey(loginId));
        }
    }

    /**
     * 限制单个会话索引的大小。访问顺序和淘汰均由 SESSION_LOCK 保护。
     */
    private static final class SessionIndex<V> extends LinkedHashMap<String, V> {

        private SessionIndex() {
            super(16, 0.75f, true);
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
            return size() > MAXIMUM_ENTRIES;
        }
    }

    /**
     * 按令牌查询进程内的认证主体。
     *
     * @param token 会话令牌
     * @return 令牌对应的认证主体，未找到时为空
     */
    private AuthPrincipal principalByToken(String token) {
        if (StrKit.isBlank(token)) {
            return null;
        }
        synchronized (SESSION_LOCK) {
            return PRINCIPALS_BY_TOKEN.get(token);
        }
    }

    /**
     * 按登录标识查询进程内的认证主体。
     *
     * @param loginId 登录标识
     * @return 认证主体，标识为空或查不到时返回空
     */
    private AuthPrincipal principalByLoginId(Object loginId) {
        if (Objects.isNull(loginId)) {
            return null;
        }
        synchronized (SESSION_LOCK) {
            return PRINCIPALS_BY_LOGIN_ID.get(loginKey(loginId));
        }
    }

    /**
     * 将非空登录标识转换为索引键。
     *
     * @param key 登录标识
     * @return 登录标识的字符串形式
     * @throws NullPointerException 登录标识为空
     */
    private String loginKey(Object key) {
        return String.valueOf(Objects.requireNonNull(key, "loginId must not be null"));
    }

    /**
     * 读取请求视图持有的令牌，后台调用读取当前线程绑定的令牌。
     *
     * @return 当前令牌，没有绑定时返回空
     */
    private String currentToken() {
        return Objects.nonNull(requestToken) ? requestToken.get() : CURRENT_TOKEN.get();
    }

    /**
     * 为请求视图或当前线程保存登录令牌。
     *
     * @param token 登录令牌
     */
    private void setCurrentToken(String token) {
        if (Objects.nonNull(requestToken)) {
            requestToken.set(token);
        } else {
            CURRENT_TOKEN.set(token);
        }
    }

    /**
     * 清除请求视图或当前线程的令牌绑定。
     */
    private void clearCurrentToken() {
        if (Objects.nonNull(requestToken)) {
            requestToken.set(null);
        } else {
            CURRENT_TOKEN.remove();
        }
    }

    /**
     * 检查登录标识、账号禁用状态和示例登录场景的必填信息。
     *
     * @param request 登录请求
     * @throws IllegalArgumentException 请求缺少登录标识、账号被禁用或登录场景校验失败
     */
    private void validate(AuthRequest request) {
        if (Objects.isNull(request) || Objects.isNull(request.getLoginId())) {
            throw new IllegalArgumentException("loginId must not be null");
        }
        if (isDisabled(request.getLoginId())) {
            throw new IllegalArgumentException("account is disabled");
        }
        String scene = String.valueOf(request.getExtra().get("loginScene"));
        if ("phone".equals(scene) && !"123456".equals(request.getExtra().get("verificationCode"))) {
            throw new IllegalArgumentException("invalid phone verification code");
        }
        if ("third-party".equals(scene) && StrKit.isBlank(String.valueOf(request.getExtra().get("openId")))) {
            throw new IllegalArgumentException("third-party openId must not be blank");
        }
    }

    /**
     * \u8865\u9f50\u4e3b\u4f53\u6807\u8bc6\u548c\u8bbe\u5907\u7c7b\u578b\uff0c\u5e76\u5c06\u767b\u5f55\u9644\u52a0\u4fe1\u606f\u5199\u5165\u4e3b\u4f53\u8d44\u6599\u3002
     * @param request \u767b\u5f55\u8bf7\u6c42
     * @return \u5df2\u8865\u9f50\u4fe1\u606f\u7684\u8ba4\u8bc1\u4e3b\u4f53
     */
    private AuthPrincipal normalizePrincipal(AuthRequest request) {
        AuthPrincipal principal = request.getPrincipal();
        if (Objects.isNull(principal)) {
            principal = new AuthPrincipal().setLoginId(request.getLoginId()).setUserId(request.getLoginId());
        }
        if (Objects.isNull(principal.getLoginId())) {
            principal.setLoginId(request.getLoginId());
        }
        if (Objects.isNull(principal.getUserId())) {
            principal.setUserId(request.getLoginId());
        }
        if (Objects.isNull(principal.getDeviceType())) {
            principal.setDeviceType(request.getDeviceType());
        }
        principal.getProfile().putAll(request.getExtra());
        principal.getProfile().put("realm", request.getRealm());
        return principal;
    }

    /**
     * \u4e3a\u672c\u6b21\u767b\u5f55\u751f\u6210\u5305\u542b\u8ba4\u8bc1\u57df\u548c\u968f\u673a UUID \u7684\u4ee4\u724c\u3002
     * @param request \u767b\u5f55\u8bf7\u6c42
     * @return \u65b0\u767b\u5f55\u4ee4\u724c
     */
    private String createToken(AuthRequest request) {
        String realm = StrKit.isBlank(request.getRealm()) ? "default" : request.getRealm();
        return realm + ":" + UUID.randomUUID();
    }

    /**
     * \u68c0\u67e5\u4e3b\u4f53\u5305\u542b\u7ed9\u5b9a\u7684\u975e\u7a7a\u767d\u6743\u9650\u6807\u8bc6\u3002
     * @param principal \u5f53\u524d\u8ba4\u8bc1\u4e3b\u4f53
     * @param permission \u5f85\u68c0\u67e5\u7684\u6743\u9650\u6807\u8bc6
     * @return \u5b58\u5728\u8be5\u6743\u9650\u65f6\u8fd4\u56de true
     */
    private boolean hasPermission(AuthPrincipal principal, String permission) {
        if (Objects.isNull(principal) || StrKit.isBlank(permission)) {
            return false;
        }
        Set<String> permissions = principal.getPerms();
        return Objects.nonNull(permissions) && permissions.contains(permission);
    }

    /**
     * \u9010\u4e2a\u68c0\u67e5\u6743\u9650\uff0c\u4fdd\u6301\u8f93\u5165\u987a\u5e8f\u3002
     * @param principal \u5f53\u524d\u8ba4\u8bc1\u4e3b\u4f53
     * @param permissions \u5f85\u68c0\u67e5\u7684\u6743\u9650\u6807\u8bc6\u5e8f\u5217
     * @return \u6743\u9650\u68c0\u67e5\u7ed3\u679c\uff0c\u672a\u63d0\u4f9b\u6743\u9650\u65f6\u8fd4\u56de\u7a7a\u6570\u7ec4
     */
    private boolean[] permissionChecks(AuthPrincipal principal, String... permissions) {
        if (Objects.isNull(permissions) || permissions.length == 0) {
            return new boolean[0];
        }
        boolean[] result = new boolean[permissions.length];
        for (int i = 0; i < permissions.length; i++) {
            result[i] = hasPermission(principal, permissions[i]);
        }
        return result;
    }

    /**
     * \u68c0\u67e5\u7ed9\u5b9a\u6807\u8bc6\u662f\u5426\u5339\u914d\u4e3b\u4f53\u7684\u89d2\u8272\u7f16\u7801\u6216\u7f16\u53f7\u3002
     * @param principal \u5f53\u524d\u8ba4\u8bc1\u4e3b\u4f53
     * @param roleIdentifier \u5f85\u68c0\u67e5\u7684\u89d2\u8272\u6807\u8bc6
     * @return \u5b58\u5728\u5339\u914d\u89d2\u8272\u65f6\u8fd4\u56de true
     */
    private boolean hasRole(AuthPrincipal principal, String roleIdentifier) {
        if (Objects.isNull(principal) || StrKit.isBlank(roleIdentifier)) {
            return false;
        }
        return roleIdentifiers(principal).contains(roleIdentifier);
    }

    /**
     * \u9010\u4e2a\u68c0\u67e5\u89d2\u8272\uff0c\u4fdd\u6301\u8f93\u5165\u987a\u5e8f\u3002
     * @param principal \u5f53\u524d\u8ba4\u8bc1\u4e3b\u4f53
     * @param roleIdentifiers \u5f85\u68c0\u67e5\u7684\u89d2\u8272\u6807\u8bc6\u5e8f\u5217
     * @return \u89d2\u8272\u68c0\u67e5\u7ed3\u679c\uff0c\u672a\u63d0\u4f9b\u89d2\u8272\u65f6\u8fd4\u56de\u7a7a\u6570\u7ec4
     */
    private boolean[] roleChecks(AuthPrincipal principal, String... roleIdentifiers) {
        if (Objects.isNull(roleIdentifiers) || roleIdentifiers.length == 0) {
            return new boolean[0];
        }
        boolean[] result = new boolean[roleIdentifiers.length];
        for (int i = 0; i < roleIdentifiers.length; i++) {
            result[i] = hasRole(principal, roleIdentifiers[i]);
        }
        return result;
    }

    /**
     * \u6c47\u603b\u4e3b\u4f53\u7684\u4e3b\u89d2\u8272\u548c\u5176\u4ed6\u89d2\u8272\u7684\u7f16\u7801\u4e0e\u7f16\u53f7\u3002
     * @param principal \u5f53\u524d\u8ba4\u8bc1\u4e3b\u4f53
     * @return \u7528\u4e8e\u89d2\u8272\u5339\u914d\u7684\u5b57\u7b26\u4e32\u6807\u8bc6\u5217\u8868
     */
    private List<String> roleIdentifiers(AuthPrincipal principal) {
        if (Objects.isNull(principal)) {
            return Collections.emptyList();
        }
        List<String> roles = new ArrayList<>();
        if (StrKit.isNotBlank(principal.getRoleCode())) {
            roles.add(principal.getRoleCode());
        }
        if (Objects.nonNull(principal.getRoleId())) {
            roles.add(String.valueOf(principal.getRoleId()));
        }
        if (Objects.nonNull(principal.getRoles())) {
            for (AuthPrincipal.RolePair role : principal.getRoles()) {
                if (Objects.isNull(role)) {
                    continue;
                }
                if (StrKit.isNotBlank(role.getRoleCode())) {
                    roles.add(role.getRoleCode());
                }
                if (Objects.nonNull(role.getRoleId())) {
                    roles.add(String.valueOf(role.getRoleId()));
                }
            }
        }
        return roles;
    }

    /**
     * \u8981\u6c42\u81f3\u5c11\u5b58\u5728\u4e00\u4e2a\u68c0\u67e5\u7ed3\u679c\u4e14\u6240\u6709\u68c0\u67e5\u901a\u8fc7\u3002
     * @param values \u6309\u8f93\u5165\u987a\u5e8f\u6392\u5217\u7684\u68c0\u67e5\u7ed3\u679c
     * @return \u7ed3\u679c\u975e\u7a7a\u4e14\u5168\u4e3a true \u65f6\u8fd4\u56de true
     */
    private boolean allTrue(boolean[] values) {
        if (values.length == 0) {
            return false;
        }
        for (boolean value : values) {
            if (!value) {
                return false;
            }
        }
        return true;
    }
}
