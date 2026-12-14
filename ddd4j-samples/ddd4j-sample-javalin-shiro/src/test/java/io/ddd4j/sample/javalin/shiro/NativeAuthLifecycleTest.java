package io.ddd4j.sample.javalin.shiro;

import java.util.Collections;
import com.google.common.collect.ImmutableList;
import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Injector;
import io.ddd4j.auth.shiro.subject.ShiroSubject;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.SpiRegistrationScope;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectDataProvider;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.core.subject.SubjectStrategy;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.guice.module.GuiceDddModule;
import io.ddd4j.guice.context.GuiceContext;
import io.ddd4j.guice.projection.GuiceViewManager;
import io.ddd4j.sample.javalin.shiro.config.AuthModule;
import io.ddd4j.sample.javalin.shiro.goods.domain.Goods;
import io.ddd4j.sample.javalin.shiro.goods.domain.GoodsRepository;
import io.ddd4j.sample.javalin.shiro.goods.infrastructure.InMemoryGoodsRepository;
import io.ddd4j.sample.javalin.shiro.rbac.repository.InMemoryPermissionRepository;
import io.ddd4j.sample.javalin.shiro.rbac.repository.InMemoryRoleRepository;
import io.ddd4j.sample.javalin.shiro.rbac.repository.InMemoryUserRepository;
import io.ddd4j.sample.javalin.shiro.rbac.service.RbacService;
import io.javalin.Javalin;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.DefaultSessionManager;
import org.apache.shiro.session.mgt.eis.MemorySessionDAO;
import org.junit.jupiter.api.Test;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 <code>NativeAuthLifecycle</code> 在<code>restoresCallerBindings</code>、<code>closeRestoresCallerState</code>等操作中的行为契约。
 */
class NativeAuthLifecycleTest {
    /**
     * 通过 <code>servletProxy()</code> 取得当前测试需要的结果。
     *
     * @param <T>  当前契约测试所使用的 Java 类型
     * @param type 用来解析、检查或构造测试对象的 Java 类型
     * @return 当前测试使用的结果，取自 <code>servletProxy(type, null)</code>
     */
    private static <T> T servletProxy(Class<T> type) {
        return servletProxy(type, null);
    }

    /**
     * 按 <code>("getHeader".equals(method.getName()) &amp;&amp; "ddd4j-token".equals(args[0]))</code> 等实际条件选择当前用例返回的结果。
     *
     * @param <T>   当前契约测试所使用的 Java 类型
     * @param type  用来解析、检查或构造测试对象的 Java 类型
     * @param token 从测试登录获得的会话凭据
     * @return 根据测试条件返回的可能值，包括 <code>token</code>、<code>fail("unexpected servlet call: " + method)</code>
     */
    private static <T> T servletProxy(Class<T> type, String token) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    if ("getHeader".equals(method.getName()) && "ddd4j-token".equals(args[0])) {
                        return token;
                    }
                    return fail("unexpected servlet call: " + method);
                }));
    }

    /**
     * \u9a8c\u8bc1\u88ab\u6d4b\u8c03\u7528 \u629b\u51fa <code>IllegalStateException.class</code>\uff0c<code>actual</code> \u4e0e\u2026\u4e3a\u540c\u4e00\u5b9e\u4f8b <code>failure</code>\uff0c<code>observations</code> \u7b49\u4e8e <code>ImmutableList.of(Optional.of("framework-context-present"))</code>\u3002
     * @throws Exception \u53cd\u5c04\u8bbf\u95ee\u88ab\u6d4b\u6210\u5458\u65f6\u5931\u8d25
     */
    @Test
    void restoresCallerBindingsWhenSubjectProviderThrows() throws Exception {
        List<Optional<String>> observations = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("subject provider failure");
        java.util.Map<java.lang.Object, java.lang.Object> previousShiroResources = org.apache.shiro.util.ThreadContext.getResources();
        DefaultSecurityManager manager = new DefaultSecurityManager();
        try (ThreadContext.Scope callerScope = ThreadContext.open();
             io.ddd4j.sample.javalin.shiro.NativeAuthLifecycle lifecycle = new NativeAuthLifecycle(manager, observations::add)) {
            observations.clear();
            ThreadContext.put("caller", new Object());
            java.util.Map<java.lang.Object, java.lang.Object> callerResources = ThreadContext.getResources();

            org.apache.shiro.subject.Subject callerSubject = new org.apache.shiro.subject.Subject.Builder(manager).buildSubject();
            org.apache.shiro.util.ThreadContext.bind(callerSubject);
            java.util.Map<java.lang.Object, java.lang.Object> callerShiroResources = org.apache.shiro.util.ThreadContext.getResources();

            // 仅替换主体解析，避免为这个失败路径注册一套全局 Guice 运行时。
            Field field = NativeAuthLifecycle.class.getDeclaredField("provider");
            field.setAccessible(true);
            field.set(lifecycle, new SubjectProvider() {
                @Override
                public Subject getSubject() {
                    ThreadContext.put("request", new Object());
                    throw failure;
                }
            });

            IllegalStateException actual = assertThrows(IllegalStateException.class, () -> lifecycle.doFilter(
                    servletProxy(HttpServletRequest.class), servletProxy(HttpServletResponse.class),
                    (request, response) -> fail("request must stop when its subject cannot be resolved")));

            assertAll(
                    () -> assertSame(failure, actual),
                    () -> assertEquals(callerResources, ThreadContext.getResources()),
                    () -> assertSame(callerSubject, org.apache.shiro.util.ThreadContext.getSubject()),
                    () -> assertEquals(callerShiroResources, org.apache.shiro.util.ThreadContext.getResources()),
                    () -> assertEquals(ImmutableList.of(Optional.of("framework-context-present")), observations));
        } finally {
            org.apache.shiro.util.ThreadContext.remove();
            org.apache.shiro.util.ThreadContext.setResources(previousShiroResources);
        }
    }

    /**
     * 验证<code>GuiceContext.getInjector()</code> 与…为同一实例 <code>injector</code>，<code>SubjectKit.subjectProvider</code> 与…为同一实例 <code>injector.getInstance(SubjectProvider.class)</code>，<code>org.apache.shiro.util.ThreadContext.getResources()</code> 等于 <code>callerShiroResources</code>。
     */
    @Test
    void closeRestoresCallerStateWhenOwnedRuntimeThrows() {
        IllegalStateException failure = new IllegalStateException("owned Guice runtime close failure");
        AtomicInteger runtimeCloses = new AtomicInteger();
        AtomicInteger managerDestroys = new AtomicInteger();
        DefaultSecurityManager manager = new DefaultSecurityManager() {
            @Override
            public void destroy() {
                managerDestroys.incrementAndGet();
                super.destroy();
            }
        };
        DefaultSecurityManager callerManager = new DefaultSecurityManager();
        SubjectProvider originalProvider = SubjectKit.subjectProvider;
        SubjectDataProvider originalData = SubjectKit.dataProvider;
        SubjectStrategy originalStrategy = SubjectKit.strategy;
        Injector originalInjector = GuiceContext.isInitialized() ? GuiceContext.getInjector() : null;
        Map<Object, Object> originalShiroResources = org.apache.shiro.util.ThreadContext.getResources();

        Injector callerInjector = Guice.createInjector();
        SubjectProvider callerProvider = new SubjectProvider() {
        };
        SubjectDataProvider callerData = new SubjectDataProvider() {
        };
        SubjectStrategy callerStrategy = new SubjectStrategy();
        InMemoryGoodsRepository callerRepository = new InMemoryGoodsRepository();
        String repositoryKey = RepositoryRegistry.key(Goods.class);
        try (ThreadContext.Scope original = ThreadContext.open();
             SpiRegistrationScope callerSpi = new SpiRegistrationScope()) {
            SubjectKit.register(callerProvider);
            SubjectKit.setDataProvider(callerData);
            SubjectKit.setStrategy(callerStrategy);
            GuiceContext.setInjector(callerInjector);
            callerSpi.register(repositoryKey, Repository.class, callerRepository)
                    .register(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, callerProvider)
                    .start();

            try (NativeAuthLifecycle lifecycle = new NativeAuthLifecycle(manager, ignored -> {
            })) {
                InMemoryUserRepository users = new InMemoryUserRepository();
                InMemoryRoleRepository roles = new InMemoryRoleRepository();
                InMemoryPermissionRepository permissions = new InMemoryPermissionRepository();
                RbacService rbac = new RbacService(users, roles, permissions);
                Injector injector = Guice.createInjector(GuiceDddModule.basic(),
                        new AuthModule(users, roles, permissions, rbac), new AbstractModule() {
                            @Override
                            protected void configure() {
                                bind(Subject.class).toInstance(new ShiroSubject());
                                bind(GuiceViewManager.class).toInstance(new GuiceViewManager() {
                                    @Override
                                    public void close() {
                                        runtimeCloses.incrementAndGet();
                                        super.close();
                                        throw failure;
                                    }
                                });
                            }
                        });
                lifecycle.attach(injector);
                GoodsRepository appRepository = injector.getInstance(GoodsRepository.class);
                lifecycle.repositories.register(repositoryKey, Repository.class, appRepository)
                        .start();
                Javalin app = Javalin.create();
                lifecycle.attach(app);
                app.start("127.0.0.1", 0);

                ThreadContext.put(new Object(), new Object());
                ThreadContext.set("caller-value", "preserved");
                Map<Object, Object> callerResources = ThreadContext.getResources();
                org.apache.shiro.subject.Subject callerSubject =
                        new org.apache.shiro.subject.Subject.Builder(callerManager).buildSubject();
                org.apache.shiro.util.ThreadContext.bind(callerManager);
                org.apache.shiro.util.ThreadContext.bind(callerSubject);
                Map<Object, Object> callerShiroResources = org.apache.shiro.util.ThreadContext.getResources();

                assertSame(injector, GuiceContext.getInjector());
                assertSame(injector.getInstance(SubjectProvider.class), SubjectKit.subjectProvider);
                assertSame(injector.getInstance(SubjectDataProvider.class), SubjectKit.dataProvider);
                assertSame(SubjectStrategy.instance, SubjectKit.strategy);
                assertSame(appRepository, BaseContext.get(repositoryKey, Repository.class).orElse(null));
                assertTrue(app.jettyServer().server().isStarted());

                IllegalStateException actual = assertThrows(IllegalStateException.class, lifecycle::close);
                lifecycle.close();

                assertAll(
                        () -> assertSame(failure, actual),
                        () -> assertEquals(1, runtimeCloses.get()),
                        () -> assertEquals(1, managerDestroys.get()),
                        () -> assertTrue(app.jettyServer().server().isStopped()),
                        () -> assertSame(callerRepository, BaseContext.get(repositoryKey, Repository.class).orElse(null)),
                        () -> assertSame(callerProvider, BaseContext.get(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class).orElse(null)),
                        () -> assertSame(callerInjector,
                                GuiceContext.isInitialized() ? GuiceContext.getInjector() : null),
                        () -> assertSame(callerProvider, SubjectKit.subjectProvider),
                        () -> assertSame(callerData, SubjectKit.dataProvider),
                        () -> assertSame(callerStrategy, SubjectKit.strategy),
                        () -> assertEquals(callerResources, ThreadContext.getResources()),
                        () -> assertEquals(callerResources, ThreadContext.getValues()),
                        () -> assertSame(callerSubject, org.apache.shiro.util.ThreadContext.getSubject()),
                        () -> assertSame(callerManager, org.apache.shiro.util.ThreadContext.getSecurityManager()),
                        () -> assertEquals(callerShiroResources, org.apache.shiro.util.ThreadContext.getResources()));
            }
        } finally {
            if (Objects.nonNull(originalInjector)) {
                GuiceContext.setInjector(originalInjector);
            } else {
                GuiceContext.clear();
            }
            SubjectKit.subjectProvider = originalProvider;
            SubjectKit.dataProvider = originalData;
            SubjectKit.strategy = originalStrategy;
            org.apache.shiro.util.ThreadContext.remove();
            org.apache.shiro.util.ThreadContext.setResources(originalShiroResources);
            callerManager.destroy();
        }
    }

    /**
     * 验证被测调用 抛出 <code>IllegalStateException.class</code>，<code>actual</code> 与…为同一实例 <code>failure</code>，<code>observedShiro</code> 等于 <code>Collections.singletonList(callerShiroResources)</code>。
     *
     * @throws Exception 反射访问被测成员时失败
     */
    @Test
    void restoresCallerBindingsWhenNativeSessionLookupThrows() throws Exception {
        IllegalStateException failure = new IllegalStateException("native session lookup failure");
        DefaultSecurityManager manager = new DefaultSecurityManager();
        DefaultSessionManager sessionManager = new DefaultSessionManager();
        sessionManager.setSessionDAO(new MemorySessionDAO() {
            @Override
            protected Session doReadSession(Serializable sessionId) {
                ThreadContext.put("request-session", sessionId);
                org.apache.shiro.util.ThreadContext.put("request-session", sessionId);
                throw failure;
            }
        });
        manager.setSessionManager(sessionManager);
        DefaultSecurityManager callerManager = new DefaultSecurityManager();
        Map<Object, Object> originalShiroResources = org.apache.shiro.util.ThreadContext.getResources();
        List<Map<Object, Object>> observedFramework = new ArrayList<>();
        List<Map<Object, Object>> observedShiro = new ArrayList<>();

        try (ThreadContext.Scope original = ThreadContext.open();
             NativeAuthLifecycle lifecycle = new NativeAuthLifecycle(manager, ignored -> {
                 observedFramework.add(ThreadContext.getResources());
                 observedShiro.add(org.apache.shiro.util.ThreadContext.getResources());
             })) {
            observedFramework.clear();
            observedShiro.clear();
            ThreadContext.put("caller", new Object());
            org.apache.shiro.subject.Subject callerSubject =
                    new org.apache.shiro.subject.Subject.Builder(callerManager).buildSubject();
            org.apache.shiro.util.ThreadContext.bind(callerManager);
            org.apache.shiro.util.ThreadContext.bind(callerSubject);
            Map<Object, Object> callerResources = ThreadContext.getResources();
            Map<Object, Object> callerShiroResources = org.apache.shiro.util.ThreadContext.getResources();

            Field field = NativeAuthLifecycle.class.getDeclaredField("provider");
            field.setAccessible(true);
            field.set(lifecycle, new SubjectProvider() {
                @Override
                public Subject getSubject() {
                    return fail("provider must not run when native session lookup fails");
                }
            });

            IllegalStateException actual = assertThrows(IllegalStateException.class, () -> lifecycle.doFilter(
                    servletProxy(HttpServletRequest.class, "failed-session"), servletProxy(HttpServletResponse.class),
                    (request, response) -> fail("filter chain must not run when native session lookup fails")));

            assertAll(
                    () -> assertSame(failure, actual),
                    () -> assertEquals(callerResources, ThreadContext.getResources()),
                    () -> assertEquals(callerShiroResources, org.apache.shiro.util.ThreadContext.getResources()),
                    () -> assertEquals(Collections.singletonList(callerResources), observedFramework),
                    () -> assertEquals(Collections.singletonList(callerShiroResources), observedShiro));
        } finally {
            org.apache.shiro.util.ThreadContext.remove();
            org.apache.shiro.util.ThreadContext.setResources(originalShiroResources);
            callerManager.destroy();
        }
    }
}
