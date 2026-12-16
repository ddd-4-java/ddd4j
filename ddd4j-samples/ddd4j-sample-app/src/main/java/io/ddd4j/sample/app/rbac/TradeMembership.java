package io.ddd4j.sample.app.rbac;

import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.exception.AuthorizationException;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.rbac.model.User;

import java.util.Map;
import java.util.Objects;

/**
 * 校验当前应用中的账户状态和租户成员关系。请求头只能选择已经授权的租户。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class TradeMembership {
    private final RbacService accounts;
    private final Map<String, TradeMember> members;

    /**
     * @param accounts 会话所属应用的用户服务
     * @param members  按登录名索引的可信成员
     */
    public TradeMembership(RbacService accounts, Map<String, TradeMember> members) {
        this.accounts = Objects.requireNonNull(accounts);
        this.members = ImmutableMap.copyOf(members);
    }

    /**
     * @param loginId 会话中的真实登录名
     * @return 已启用的业务成员
     * @throws AuthorizationException 用户已停用或不属于演示应用
     */
    public TradeMember require(String loginId) {
        TradeMember member = StrKit.isBlank(loginId) ? null : members.get(loginId);
        User user = Objects.isNull(member) ? null : accounts.getUser(loginId);
        if (Objects.isNull(user) || user.isDisabled()) {
            throw new AuthorizationException("当前账号不可访问交易应用");
        }
        return member;
    }
}
