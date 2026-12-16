package io.ddd4j.sample.spring.satoken.adapter.web.controller;

import cn.dev33.satoken.stp.StpUtil;
import io.ddd4j.auth.satoken.subject.SaTokenSubject;
import io.ddd4j.core.api.R;
import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.exception.AuthenticationException;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.sample.app.rbac.RbacService;
import io.ddd4j.sample.app.rbac.TradeMember;
import io.ddd4j.sample.app.rbac.TradeMembership;
import io.ddd4j.sample.client.vo.LoginVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.NoSuchElementException;

/**
 * 共享服务校验演示账号，原生 Sa-Token 管理会话、令牌校验和注销。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestController
public class AuthenticationController {
    /**
     * 解析当前请求的已登录主体。
     */
    private final SubjectProvider subjects;
    private final TradeMembership membership;
    private final RbacService accounts;

    /**
     * 绑定当前示例使用的认证组件。
     *
     * @param membership 当前应用的交易成员数据
     * @param subjects   当前宿主装配的实际 Sa-Token 主体适配器
     * @param accounts   与权限适配器共用的账户服务
     */
    public AuthenticationController(TradeMembership membership, SubjectProvider subjects, RbacService accounts) {
        this.accounts = accounts;
        this.subjects = subjects;
        this.membership = membership;
    }

    /**
     * 校验演示凭证并建立原生会话。
     *
     * @param username 演示账号
     * @param password 演示密码
     * @return 原生 Sa-Token 令牌
     */
    @PostMapping("/auth/login")
    public R<LoginVO> login(@RequestParam String username, @RequestParam String password) {
        try {
            accounts.authenticate(username, password);
        } catch (IllegalArgumentException | NoSuchElementException failure) {
            throw new AuthenticationException("登录凭据无效");
        }
        membership.require(username);
        StpUtil.login(username);
        StpUtil.getSession().set(SaTokenSubject.PRINCIPAL_KEY,
                new AuthPrincipal().setLoginId(username).setUserId(username));
        return R.success(new LoginVO(StpUtil.getTokenValue()));
    }

    /**
     * 查询本次请求已认证的主体。
     *
     * @return 已认证主体及其获准使用的业务租户
     */
    @GetMapping("/auth/me")
    public R<TradeMember> me() {
        return R.success(membership.require(subjects.getSubject().getLoginIdAsString()));
    }

    /**
     * 注销当前登录会话。
     *
     * @return 注销成功响应
     */
    @PostMapping("/auth/logout")
    public R<Void> logout() {
        StpUtil.logout();
        return R.success();
    }
}
