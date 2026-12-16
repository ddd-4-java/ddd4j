package io.ddd4j.sample.spring.satoken.adapter.web.auth;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.context.SaTokenContext;
import cn.dev33.satoken.context.SaTokenContextForThreadLocal;
import cn.dev33.satoken.servlet.model.SaRequestForServlet;
import cn.dev33.satoken.servlet.model.SaResponseForServlet;
import cn.dev33.satoken.servlet.model.SaStorageForServlet;
import cn.dev33.satoken.stp.StpInterface;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import java.io.IOException;


/**
 * 在应用生命周期绑定 Sa-Token 权限源，并在每次请求结束时清理线程上下文。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SaTokenContextFilter implements Filter {
    private final StpInterface permissions;
    private final SaTokenContext context = new SaTokenContextForThreadLocal();
    private StpInterface previous;
    private SaTokenContext previousContext;

    /**
     * @param permissions 当前应用的订单权限源
     */
    public SaTokenContextFilter(StpInterface permissions) {
        this.permissions = permissions;
    }

    /**
     * 在根容器启动时注册当前应用的上下文和权限源。
     */
    public void bind() {
        previous = SaManager.getStpInterface();
        previousContext = SaManager.getSaTokenContext();
        SaManager.setSaTokenContext(context);
        SaManager.setStpInterface(permissions);
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest http = (HttpServletRequest) request;
        context.setContext(new SaRequestForServlet(http), new SaResponseForServlet((HttpServletResponse) response),
                new SaStorageForServlet(http));
        try {
            chain.doFilter(request, response);
        } finally {
            context.clearContext();
        }
    }

    /**
     * 仅恢复仍由当前应用持有的绑定。
     */
    public void close() {
        if (SaManager.getSaTokenContext() == context) {
            SaManager.setSaTokenContext(previousContext);
        }
        if (SaManager.getStpInterface() == permissions) {
            SaManager.setStpInterface(previous);
        }
    }
}
