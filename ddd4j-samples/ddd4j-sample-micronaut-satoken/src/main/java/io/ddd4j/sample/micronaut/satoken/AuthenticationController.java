package io.ddd4j.sample.micronaut.satoken;

import com.google.common.collect.ImmutableMap;
import cn.dev33.satoken.stp.StpUtil;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;

import java.util.Map;

/**
 * 原生登录、主体查询与退出入口；固定账号只用于样例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Controller("/auth")
@NativeAuthenticated
public class AuthenticationController {
    /**
     * 处理当前示例应用登录状态的原生认证组件。
     */
    private final NativeAuth auth;

    /**
     * 绑定当前示例使用的认证组件。
     *
     * @param auth 原生会话装配
     */
    public AuthenticationController(NativeAuth auth) {
        this.auth = auth;
    }

    /**
     * 校验演示凭证并建立原生会话。
     *
     * @param request 演示凭证
     * @return 会话令牌
     */
    @Post("/login")
    public Map<String, String> login(@Body Map<String, String> request) {
        return ImmutableMap.of("token", auth.login(request.get("username"), request.get("password")));
    }

    /**
     * 查询本次请求已认证的主体。
     *
     * @return 已认证账号
     */
    @Get("/me")
    public Map<String, String> me() {
        return ImmutableMap.of("principal", StpUtil.getLoginIdAsString());
    }

    /**
     * 注销当前登录会话。
     *
     * @return 退出结果
     */
    @Post("/logout")
    public Map<String, Boolean> logout() {
        StpUtil.logout();
        return ImmutableMap.of("loggedOut", true);
    }
}
