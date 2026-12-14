package io.ddd4j.web.micronaut;

import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.web.core.context.WebContextScope;
import io.ddd4j.web.core.context.WebRequestContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 验证 <code>Ddd4jMicronautContext</code> 在<code>constructor</code>、<code>openingScope</code>等操作中的行为契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class Ddd4jMicronautContextTest {

    /**
     * 执行 <code>request Context</code>，调用 <code>Locale.getDefault</code>。
     *
     * @return 当前操作得到的 <code>WebRequestContext</code> 结果
     */
    private WebRequestContext requestContext() {
        return new WebRequestContext("req-1", "trace-1", "tenant-1", null,
                Locale.getDefault(), "127.0.0.1", "GET", "/test");
    }

    /**
     * 测试结束后执行 <code>ThreadContext.clear()</code>、<code>BaseContext.clear()</code>、<code>PropagatedContext.getOrEmpty()</code> 完成资源回收或状态恢复。
     */
    @AfterEach
    void clear() {
        Ddd4jMicronautContext.clear();
        ThreadContext.clear();
        BaseContext.clear();
    }

    /**
     * 验证<code>new Ddd4jMicronautContext(null, Optional.empty())</code> 抛出 <code>NullPointerException</code>。
     */
    @Test
    void constructorRejectsNullRequestContext() {
        assertThrows(NullPointerException.class,
                () -> new Ddd4jMicronautContext(null, Optional.empty()));
    }

    /**
     * 验证<code>new Ddd4jMicronautContext(ctx, null)</code> 抛出 <code>NullPointerException</code>。
     */
    @Test
    void constructorRejectsNullSubject() {
        assertThrows(NullPointerException.class,
                () -> new Ddd4jMicronautContext(requestContext(), null));
    }

    /**
     * 验证<code>propagated.getRequestContext()</code> 指向同一实例 <code>propagated.requestContext()</code>，<code>propagated.getSubject()</code> 指向同一实例 <code>propagated.subject()</code>。
     */
    @Test
    void beanAccessorsExposeTheSameRequestContextAndSubject() {
        WebRequestContext request = requestContext();
        Optional<Subject> subject = Optional.of(mock(Subject.class));
        Ddd4jMicronautContext context = new Ddd4jMicronautContext(request, subject);
        assertSame(context.requestContext(), context.getRequestContext());
        assertSame(context.subject(), context.getSubject());
    }

    /**
     * 验证<code>requestId</code> 等于 <code>"req-1"</code>，<code>scope</code>非空。
     */
    @Test
    void openingScopeWithSubjectBindsRequest() {
        Ddd4jMicronautContext context =
                new Ddd4jMicronautContext(requestContext(), Optional.of(mock(Subject.class)));
        WebContextScope scope = context.openContext();
        try {
            assertEquals("req-1", ThreadContext.get(WebContextScope.REQUEST_ID));
        } finally {
            scope.close();
        }
        assertTrue(ThreadContext.getResources().isEmpty());
    }

    /**
     * 验证<code>requestId</code> 等于 <code>"req-1"</code>。
     */
    @Test
    void openingScopeWithoutSubjectBindsRequest() {
        Ddd4jMicronautContext context =
                new Ddd4jMicronautContext(requestContext(), Optional.empty());
        WebContextScope scope = context.openContext();
        try {
            assertEquals("req-1", ThreadContext.get(WebContextScope.REQUEST_ID));
        } finally {
            scope.close();
        }
        assertTrue(ThreadContext.getResources().isEmpty());
    }

    /**
     * 验证<code>ThreadContext.getResources()</code>非空，<code>ThreadContext.getResources()</code>为空。
     */
    @Test
    void closingScopeRestoresThreadContext() {
        Ddd4jMicronautContext context =
                new Ddd4jMicronautContext(requestContext(), Optional.empty());
        WebContextScope scope = context.openContext();
        assertFalse(ThreadContext.getResources().isEmpty());
        scope.close();
        assertTrue(ThreadContext.getResources().isEmpty());
    }

    /**
     * 验证<code>Ddd4jMicronautContext.current()</code>为空。
     */
    @Test
    void currentIsEmptyBeforeBinding() {
        Ddd4jMicronautContext.clear();
        assertFalse(Ddd4jMicronautContext.current().isPresent());
    }

    /**
     * 验证<code>found</code>存在值，<code>found.get().requestContext()</code> 等于 <code>ctx</code>。
     */
    @Test
    void currentResolvesBoundContext() {
        Ddd4jMicronautContext context =
                new Ddd4jMicronautContext(requestContext(), Optional.empty());
        Ddd4jMicronautContext.set(context);
        assertTrue(Ddd4jMicronautContext.current().isPresent());
        assertEquals(context, Ddd4jMicronautContext.current().get());
        Ddd4jMicronautContext.clear();
        assertFalse(Ddd4jMicronautContext.current().isPresent());
    }

    /**
     * 验证<code>first</code> 等于 <code>equivalent</code>，<code>first</code> 不等于 <code>other</code>，<code>first.toString()</code> 以…开头 <code>"Ddd4jMicronautContext["</code>。
     */
    @Test
    void contextIdentityIncludesRequestAndSubject() {
        Subject subject = mock(Subject.class);
        Ddd4jMicronautContext first = new Ddd4jMicronautContext(requestContext(), Optional.of(subject));
        Ddd4jMicronautContext equivalent = new Ddd4jMicronautContext(requestContext(), Optional.of(subject));
        Ddd4jMicronautContext other = new Ddd4jMicronautContext(requestContext(), Optional.of(mock(Subject.class)));

        assertEquals(first, equivalent);
        assertEquals(first.hashCode(), equivalent.hashCode());
        assertFalse(first.equals(other));
        assertFalse(first.equals("request"));
        assertEquals(Optional.of(subject), first.subject());
        assertTrue(first.toString().startsWith("Ddd4jMicronautContext["));
    }
}
