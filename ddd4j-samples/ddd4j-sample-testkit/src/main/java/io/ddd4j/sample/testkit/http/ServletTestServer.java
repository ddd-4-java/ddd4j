package io.ddd4j.sample.testkit.http;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.coyote.AbstractProtocol;
import org.apache.tomcat.util.scan.StandardJarScanner;
import org.springframework.util.FileSystemUtils;
import org.springframework.web.context.ConfigurableWebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;
import org.springframework.web.servlet.FrameworkServlet;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;

/**
 * 在临时 Servlet 容器部署样例自身的 web.xml，测试只提供数据库参数和可选的请求观察器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ServletTestServer implements AutoCloseable {
    private final Tomcat tomcat = new Tomcat();
    private final Path base;
    private ServletContext servletContext;

    private ServletTestServer() throws IOException {
        base = Files.createTempDirectory("ddd4j-mvc-");
        tomcat.setBaseDir(base.toString());
        tomcat.setAddDefaultWebXmlToWebapp(false);
        tomcat.setPort(0);
        tomcat.getConnector().setProperty("address", "127.0.0.1");
    }

    /**
     * 部署当前模块，启用观察器时使用同一请求线程验证清理。
     *
     * @param path     应用上下文路径，空串表示根路径
     * @param url      测试数据源地址
     * @param user     数据库用户名
     * @param password 数据库密码
     * @param observer 在业务过滤器退出后观察请求的测试过滤器，可为空
     * @return 可在用例结束时关闭的容器
     */
    public static ServletTestServer start(String path, String url, String user, String password, Filter observer) {
        ServletTestServer server;
        try {
            server = new ServletTestServer();
        } catch (IOException failure) {
            throw new IllegalStateException("无法初始化测试目录", failure);
        }
        try {
            Tomcat tomcat = server.tomcat;
            Context web = tomcat.addWebapp(path, Paths.get("src/main/webapp").toAbsolutePath().toString());
            web.setParentClassLoader(ServletTestServer.class.getClassLoader());
            StandardJarScanner scanner = new StandardJarScanner();
            scanner.setScanClassPath(false);
            web.setJarScanner(scanner);
            web.addParameter("CATALOG_JDBC_URL", url);
            web.addParameter("CATALOG_DB_USER", user);
            web.addParameter("CATALOG_DB_PASSWORD", password);
            if (Objects.nonNull(observer)) {
                AbstractProtocol<?> protocol = (AbstractProtocol<?>) tomcat.getConnector().getProtocolHandler();
                protocol.setMinSpareThreads(1);
                protocol.setMaxThreads(1);
                web.addServletContainerInitializer((classes, context) -> context.addFilter("observation", observer)
                        .addMappingForUrlPatterns(EnumSet.of(DispatcherType.REQUEST), false, "/*"), Collections.emptySet());
            }
            tomcat.start();
            server.servletContext = web.getServletContext();
            if (!web.getState().isAvailable() || !server.context().isActive() || !server.mvc().isActive()) {
                throw new IllegalStateException("Spring 根容器或 DispatcherServlet 未就绪");
            }
            return server;
        } catch (Exception | Error failure) {
            try {
                server.close();
            } catch (RuntimeException closing) {
                failure.addSuppressed(closing);
            }
            throw new IllegalStateException("部署 web.xml 失败", failure);
        }
    }

    /**
     * @return 持有订单服务的根容器
     */
    public ConfigurableWebApplicationContext context() {
        return (ConfigurableWebApplicationContext) WebApplicationContextUtils.getRequiredWebApplicationContext(servletContext);
    }

    /**
     * @return DispatcherServlet 持有的 MVC 子容器
     */
    public ConfigurableWebApplicationContext mvc() {
        return (ConfigurableWebApplicationContext) Objects.requireNonNull(
                servletContext.getAttribute(FrameworkServlet.SERVLET_CONTEXT_PREFIX + "dispatcher"));
    }

    /**
     * @return 容器实际监听的本地端口
     */
    public int port() {
        return tomcat.getConnector().getLocalPort();
    }

    /**
     * 由 Servlet 生命周期关闭子容器和根容器，释放临时目录。
     */
    @Override
    public void close() {
        try {
            try {
                tomcat.stop();
            } finally {
                tomcat.destroy();
            }
        } catch (Exception failure) {
            throw new IllegalStateException("停止测试容器失败", failure);
        } finally {
            FileSystemUtils.deleteRecursively(base.toFile());
        }
    }
}
