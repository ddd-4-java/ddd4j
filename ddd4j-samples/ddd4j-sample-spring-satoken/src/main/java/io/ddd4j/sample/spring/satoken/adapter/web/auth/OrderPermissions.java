package io.ddd4j.sample.spring.satoken.adapter.web.auth;

import cn.dev33.satoken.stp.StpInterface;
import com.google.common.collect.ImmutableList;
import io.ddd4j.sample.app.rbac.RbacService;

import java.util.List;

/**
 * 为样例读者和写入者提供不同的订单权限。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class OrderPermissions implements StpInterface {
    private final RbacService accounts;

    /**
     * 绑定当前 Web 应用的共享授权服务。
     *
     * @param accounts 根容器创建的账户服务
     */
    public OrderPermissions(RbacService accounts) {
        this.accounts = accounts;
    }

    @Override
    public List<String> getPermissionList(Object loginId, String loginType) {
        return ImmutableList.copyOf(accounts.listPermissionCodesOfUser(String.valueOf(loginId)));
    }

    @Override
    public List<String> getRoleList(Object loginId, String loginType) {
        return ImmutableList.copyOf(accounts.listRoleCodesOfUser(String.valueOf(loginId)));
    }
}
