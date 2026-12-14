package io.ddd4j.data.mybatisplus.context;

import com.google.common.collect.ImmutableList;
import com.alibaba.ttl.threadpool.TtlExecutors;
import com.baomidou.mybatisplus.enhance.context.TenantContext;
import io.ddd4j.core.context.ThreadContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 <code>Ddd4jTenantContextConcurrency</code> 在 <code>rejectsForeignThreadClose</code> 等场景中的行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jTenantContextConcurrencyTest {

    /**
     * 用于检查当前请求上下文是否保留或已清除的标记。
     */
    private static final String REQUEST_MARKER = Ddd4jTenantContextConcurrencyTest.class.getName();

    /**
     * 当前测试使用的框架上下文或请求作用域。
     */
    private final Ddd4jTenantContext context = new Ddd4jTenantContext();
    /**
     * 供测试替身转发实际行为的底层实现。
     */
    private final TenantContext delegate = context.asEnhanceContext();

    /**
     * 调用 <code>executor.shutdownNow()</code>、<code>executor.awaitTermination()</code> 执行当前夹具操作。
     *
     * @param executor 当前测试涉及的命令执行器或线程执行器
     * @throws InterruptedException 等待测试操作时被中断
     */
    private static void shutdown(ExecutorService executor) throws InterruptedException {
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }

    /**
     * 测试后依次清除<code>ThreadContext</code>。
     */
    @AfterEach
    void clearRequestContext() {
        ThreadContext.clear();
    }

    /**
     * 验证被测调用 抛出 <code>IllegalStateException.class</code>，<code>delegate.getCurrentTenantId()</code> 等于 <code>"owner-original"</code>。
     *
     * @param enhanceEntry 参数化用例提供的候选 <code>enhanceEntry</code> 值
     * @throws Exception 等待并发操作时失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsForeignThreadCloseWithoutChangingEitherTenantOrConsumingScope(boolean enhanceEntry) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        context.setCurrentTenantId("owner-original");
        try (AutoCloseable scope = enhanceEntry ? delegate.open("owner-temporary") : context.open("owner-temporary")) {
            executor.submit(() -> {
                context.setCurrentTenantId("worker-tenant");
                try {
                    assertThrows(IllegalStateException.class, scope::close);
                    assertEquals("worker-tenant", delegate.getCurrentTenantId());
                } finally {
                    ThreadContext.clear();
                }
            }).get(10, TimeUnit.SECONDS);
            assertEquals("owner-temporary", delegate.getCurrentTenantId());
        } finally {
            shutdown(executor);
        }
        assertEquals("owner-original", delegate.getCurrentTenantId());
    }

    /**
     * 验证被测调用 抛出 <code>IllegalStateException.class</code>，<code>delegate.getCurrentTenantId()</code>为空。
     *
     * @param enhanceEntry 参数化用例提供的候选 <code>enhanceEntry</code> 值
     * @throws Exception 等待并发操作时失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejectsForeignThreadCloseEvenAfterOwnerClosedScope(boolean enhanceEntry) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        AutoCloseable scope = enhanceEntry ? delegate.open("temporary") : context.open("temporary");
        scope.close();
        try {
            executor.submit(() -> {
                context.setCurrentTenantId("worker-tenant");
                try {
                    assertThrows(IllegalStateException.class, scope::close);
                    assertEquals("worker-tenant", delegate.getCurrentTenantId());
                } finally {
                    ThreadContext.clear();
                }
            }).get(10, TimeUnit.SECONDS);
            assertNull(delegate.getCurrentTenantId());
        } finally {
            shutdown(executor);
        }
    }

    /**
     * 验证<code>delegate.getCurrentTenantId()</code> 等于 <code>"original"</code>，<code>delegate.getCurrentTenantId()</code> 等于 <code>"subsequent"</code>。
     *
     * @param enhanceEntry 参数化用例提供的候选 <code>enhanceEntry</code> 值
     * @throws Exception 准备或释放被测运行资源时失败
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void repeatedOwnerCloseDoesNotOverwriteSubsequentTenant(boolean enhanceEntry) throws Exception {
        context.setCurrentTenantId("original");
        AutoCloseable scope = enhanceEntry ? delegate.open("temporary") : context.open("temporary");
        scope.close();
        assertEquals("original", delegate.getCurrentTenantId());
        context.setCurrentTenantId("subsequent");
        scope.close();
        assertEquals("subsequent", delegate.getCurrentTenantId());
    }

    /**
     * 验证<code>delegate.getCurrentTenantId()</code> 等于 <code>tenant</code>，<code>delegate.getCurrentTenantId()</code>为空，<code>ThreadContext.get(REQUEST_MARKER)</code>为空。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void sharedDelegateKeepsOverlappingThreadScopesIsolated() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(4);
        CyclicBarrier barrier = new CyclicBarrier(4);
        List<Future<?>> tasks = new ArrayList<>();
        context.setCurrentTenantId("parent-tenant");
        try {
            for (String tenant : ImmutableList.of("tenant-a", "tenant-b", "tenant-c", "tenant-d")) {
                tasks.add(executor.submit(() -> {
                    context.setCurrentTenantId("worker-" + tenant);
                    ThreadContext.set(REQUEST_MARKER, tenant);
                    try {
                        for (int round = 0; round < 50; round++) {
                            // 屏障保证四个线程的租户作用域重叠，不能退化成串行验证。
                            try (Ddd4jTenantContext.Scope scope = context.open(tenant)) {
                                barrier.await(10, TimeUnit.SECONDS);
                                assertEquals(tenant, delegate.getCurrentTenantId());
                                try (Ddd4jTenantContext.Scope nested = context.open(null)) {
                                    assertNull(delegate.getCurrentTenantId());
                                    assertEquals(tenant, ThreadContext.get(REQUEST_MARKER));
                                }
                                assertEquals(tenant, delegate.getCurrentTenantId());
                                delegate.setCurrentTenantId("updated-" + tenant);
                                barrier.await(10, TimeUnit.SECONDS);
                                assertEquals("updated-" + tenant, context.getCurrentTenantId());
                                barrier.await(10, TimeUnit.SECONDS);
                            }
                            assertEquals("worker-" + tenant, delegate.getCurrentTenantId());
                        }
                    } finally {
                        ThreadContext.clear();
                    }
                    return null;
                }));
            }
            for (Future<?> task : tasks) {
                task.get(20, TimeUnit.SECONDS);
            }
            assertEquals("parent-tenant", delegate.getCurrentTenantId());
            assertNull(ThreadContext.get(REQUEST_MARKER));
        } finally {
            shutdown(executor);
        }
    }

    /**
     * 验证<code>Thread.currentThread()</code> 与…为同一实例 <code>worker</code>，<code>delegate.getCurrentTenantId()</code>为空，<code>error.getCause()</code> 与…为同一实例 <code>failure</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void reusedWorkerRestoresTenantAfterSuccessfulAndFailedScopes() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        IllegalArgumentException failure = new IllegalArgumentException("request failed");
        try {
            Thread worker = executor.submit(() -> {
                ThreadContext.clear();
                return Thread.currentThread();
            }).get(10, TimeUnit.SECONDS);
            for (String tenant : ImmutableList.of("tenant-a", "tenant-b", "tenant-c")) {
                Future<?> task = executor.submit(() -> {
                    assertSame(worker, Thread.currentThread());
                    assertNull(delegate.getCurrentTenantId());
                    try (Ddd4jTenantContext.Scope scope = context.open(tenant)) {
                        assertEquals(tenant, delegate.getCurrentTenantId());
                        if ("tenant-b".equals(tenant)) {
                            throw failure;
                        }
                    }
                });
                if ("tenant-b".equals(tenant)) {
                    ExecutionException error = assertThrows(ExecutionException.class,
                            () -> task.get(10, TimeUnit.SECONDS));
                    assertSame(failure, error.getCause());
                } else {
                    task.get(10, TimeUnit.SECONDS);
                }
                assertNull(executor.submit(delegate::getCurrentTenantId).get(10, TimeUnit.SECONDS));
            }
        } finally {
            shutdown(executor);
        }
    }

    /**
     * 验证<code>release.await(10, TimeUnit.SECONDS)</code>为真，<code>started.await(10, TimeUnit.SECONDS)</code>为真，<code>delegate.getCurrentTenantId()</code> 等于 <code>"parent-after-submission"</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void queuedAsyncTasksCaptureSubmissionTenantAndRestoreWorkerAfterFailure() throws Exception {
        ExecutorService raw = Executors.newSingleThreadExecutor();
        ExecutorService wrapped = TtlExecutors.getTtlExecutorService(raw);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        IllegalArgumentException failure = new IllegalArgumentException("async request failed");
        try {
            // 先启动线程并留下独立上下文，排除建线程时继承父值造成的假阳性。
            raw.submit(() -> context.setCurrentTenantId("worker-baseline")).get(10, TimeUnit.SECONDS);
            Future<?> blocker = raw.submit(() -> {
                started.countDown();
                assertTrue(release.await(10, TimeUnit.SECONDS));
                return null;
            });
            assertTrue(started.await(10, TimeUnit.SECONDS));

            context.setCurrentTenantId("tenant-a");
            CompletableFuture<Object> first = CompletableFuture.supplyAsync(() -> {
                assertEquals("tenant-a", delegate.getCurrentTenantId());
                delegate.setCurrentTenantId("task-a-only");
                ThreadContext.set(REQUEST_MARKER, "task-a-marker");
                return delegate.getCurrentTenantId();
            }, wrapped);
            Future<Object> afterFirst = raw.submit(delegate::getCurrentTenantId);

            context.setCurrentTenantId("tenant-b");
            CompletableFuture<Object> second = CompletableFuture.supplyAsync(() -> {
                assertEquals("tenant-b", delegate.getCurrentTenantId());
                assertNull(ThreadContext.get(REQUEST_MARKER));
                try (Ddd4jTenantContext.Scope scope = context.open("task-b-only")) {
                    throw failure;
                }
            }, wrapped);
            Future<Object> afterSecond = raw.submit(delegate::getCurrentTenantId);

            context.clear();
            CompletableFuture<Object> anonymous = CompletableFuture.supplyAsync(() -> {
                assertNull(ThreadContext.get(REQUEST_MARKER));
                return delegate.getCurrentTenantId();
            }, wrapped);
            context.setCurrentTenantId("parent-after-submission");
            release.countDown();

            blocker.get(10, TimeUnit.SECONDS);
            assertEquals("task-a-only", first.get(10, TimeUnit.SECONDS));
            assertEquals("worker-baseline", afterFirst.get(10, TimeUnit.SECONDS));
            ExecutionException error = assertThrows(ExecutionException.class,
                    () -> second.get(10, TimeUnit.SECONDS));
            assertSame(failure, error.getCause());
            assertEquals("worker-baseline", afterSecond.get(10, TimeUnit.SECONDS));
            assertNull(anonymous.get(10, TimeUnit.SECONDS));
            assertEquals("worker-baseline", raw.submit(delegate::getCurrentTenantId).get(10, TimeUnit.SECONDS));
            assertEquals("parent-after-submission", delegate.getCurrentTenantId());
            assertNull(ThreadContext.get(REQUEST_MARKER));
        } finally {
            release.countDown();
            shutdown(raw);
        }
    }

    /**
     * 验证<code>delegate.getCurrentTenantId()</code> 等于 <code>"request-tenant"</code>，<code>delegate.getCurrentTenantId()</code> 等于 <code>"outer-tenant"</code>，<code>task.get(10, TimeUnit.SECONDS)</code> 等于 <code>"request-tenant"</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void nestedAsyncTasksRestoreEachWorkerAndDoNotWriteBackToParent() throws Exception {
        ExecutorService outerRaw = Executors.newSingleThreadExecutor();
        ExecutorService innerRaw = Executors.newSingleThreadExecutor();
        ExecutorService outer = TtlExecutors.getTtlExecutorService(outerRaw);
        ExecutorService inner = TtlExecutors.getTtlExecutorService(innerRaw);
        try {
            outerRaw.submit(() -> context.setCurrentTenantId("outer-worker")).get(10, TimeUnit.SECONDS);
            innerRaw.submit(() -> context.setCurrentTenantId("inner-worker")).get(10, TimeUnit.SECONDS);
            context.setCurrentTenantId("request-tenant");

            Future<Object> task = outer.submit(() -> {
                assertEquals("request-tenant", delegate.getCurrentTenantId());
                try (Ddd4jTenantContext.Scope scope = context.open("outer-tenant")) {
                    CompletableFuture<Object> child = CompletableFuture.supplyAsync(() -> {
                        assertEquals("outer-tenant", delegate.getCurrentTenantId());
                        try (Ddd4jTenantContext.Scope nested = context.open("inner-tenant")) {
                            assertEquals("inner-tenant", delegate.getCurrentTenantId());
                        }
                        return delegate.getCurrentTenantId();
                    }, inner);
                    assertEquals("outer-tenant", child.get(10, TimeUnit.SECONDS));
                    assertEquals("outer-tenant", delegate.getCurrentTenantId());
                }
                return delegate.getCurrentTenantId();
            });

            assertEquals("request-tenant", task.get(10, TimeUnit.SECONDS));
            assertEquals("request-tenant", delegate.getCurrentTenantId());
            assertEquals("outer-worker", outerRaw.submit(delegate::getCurrentTenantId).get(10, TimeUnit.SECONDS));
            assertEquals("inner-worker", innerRaw.submit(delegate::getCurrentTenantId).get(10, TimeUnit.SECONDS));
        } finally {
            shutdown(outerRaw);
            shutdown(innerRaw);
        }
    }
}
