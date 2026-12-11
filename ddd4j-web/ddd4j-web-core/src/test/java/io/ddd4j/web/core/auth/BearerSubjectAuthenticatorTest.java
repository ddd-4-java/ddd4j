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
package io.ddd4j.web.core.auth;

import io.ddd4j.core.auth.AuthPrincipal;
import io.ddd4j.core.auth.AuthRequest;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.memory.InMemorySubject;
import io.ddd4j.core.subject.memory.InMemorySubjectProvider;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.web.core.context.WebRequestContext;
import io.ddd4j.web.core.context.WebContextScope;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import io.ddd4j.core.constant.SpiKeys;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;
import io.ddd4j.web.core.error.WebStatusException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

/** \u9a8c\u8bc1 <code>BearerSubjectAuthenticator</code> \u5728<code>authenticate</code>\u7b49\u64cd\u4f5c\u4e2d\u7684\u884c\u4e3a\u5951\u7ea6\u3002 */
@ExtendWith(MockitoExtension.class)
class BearerSubjectAuthenticatorTest {

    /** \u7528\u4e8e\u9694\u79bb <code>Subject</code> \u8c03\u7528\u5e76\u8bb0\u5f55\u4ea4\u4e92\u7684\u6d4b\u8bd5\u66ff\u8eab\u3002 */
    @Mock
    private Subject subject;

    /** \u6d4b\u8bd5\u7ed3\u675f\u540e\u6267\u884c <code>BaseContext.clear()</code> \u5b8c\u6210\u8d44\u6e90\u56de\u6536\u6216\u72b6\u6001\u6062\u590d\u3002 */
    @AfterEach
    void tearDown() {
        BaseContext.clear();
    }

    /** \u9a8c\u8bc1<code>result</code> \u4e0e\u2026\u4e3a\u540c\u4e00\u5b9e\u4f8b <code>principal</code>\u3002 */
    @Test
    void authenticateReturnsPrincipalOfVerifiedSubject() {
        AuthPrincipal principal = new AuthPrincipal().setUserId("user-1");
        when(subject.verify("valid-token")).thenReturn(principal);
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));

        AuthPrincipal result = new BearerSubjectAuthenticator().authenticate("Bearer valid-token");

        assertSame(principal, result);
    }

    /** \u9a8c\u8bc1\u88ab\u6d4b\u8c03\u7528 \u629b\u51fa <code>WebStatusException.class</code>\u3002 */
    @Test
    void authenticateRejectsInvalidToken() {
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(subject));

        assertThrows(WebStatusException.class,
                () -> new BearerSubjectAuthenticator().authenticate("Bearer invalid"));
    }

    /** \u9a8c\u8bc1\u88ab\u6d4b\u8c03\u7528 \u629b\u51fa <code>WebStatusException.class</code>\u3002 */
    @Test
    void authenticateRejectsMissingProvider() {
        assertThrows(WebStatusException.class,
                () -> new BearerSubjectAuthenticator().authenticate("Bearer valid-token"));
    }

    /** 已注册的提供者在匿名请求上可以返回空主体，此时拒绝 Bearer 请求。 */
    @Test
    void missingSubjectReturnsUnauthorized() {
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider(null));
        WebStatusException failure = assertThrows(WebStatusException.class,
                () -> new BearerSubjectAuthenticator().authenticate("Bearer token"));
        assertEquals(401, failure.getStatus());
    }

    /** 同一工作线程连续认证两个账号；在另一线程读权限及注销时仍只操作该令牌。 */
    @Test
    void verifiedSessionsKeepTheirIdentityAcrossWorkers() {
        InMemorySubject backend = new InMemorySubject(event -> { });
        InMemorySubjectProvider provider = new InMemorySubjectProvider(backend);
        BaseContext.inject(SpiKeys.SUBJECT_PROVIDER, SubjectProvider.class, provider);
        String first = backend.login(AuthRequest.of("runtime-a").setPrincipal(new AuthPrincipal()
                .setLoginId("runtime-a").setPerms(java.util.Collections.singleton("read"))));
        String second = backend.login(AuthRequest.of("runtime-b").setPrincipal(new AuthPrincipal()
                .setLoginId("runtime-b").setPerms(java.util.Collections.singleton("write"))));
        try {
            BearerSubjectAuthenticator authenticator = new BearerSubjectAuthenticator();
            Subject a = authenticator.authenticateSubject("Bearer " + first).subject();
            Subject b = authenticator.authenticateSubject("Bearer " + second).subject();
            CompletableFuture.runAsync(() -> {
                assertEquals("runtime-a", a.getLoginId());
                assertTrue(a.isPermitted("read"));
                assertFalse(a.isPermitted("write"));
                a.logout();
                assertNull(a.getPrincipal());
                assertEquals("runtime-b", b.getLoginId());
                assertTrue(b.isPermitted("write"));
            }).join();
            assertThrows(WebStatusException.class, () -> authenticator.authenticateSubject("Bearer " + first));
            WebRequestContext request = new WebRequestContext("request", null, null, null,
                    Locale.GERMANY, null, "GET", "/public");
            try (WebContextScope outer = WebContextScope.open(request)) {
                ThreadContext.bind(b);
                assertSame(b, SubjectKit.getSubject());
                try (WebContextScope inner = WebContextScope.open(request)) {
                    assertFalse(SubjectKit.getSubject().isAuthenticated());
                }
                assertSame(b, SubjectKit.getSubject());
            }
        } finally {
            backend.logout("runtime-a");
            backend.logout("runtime-b");
            backend.clear();
        }
    }

    /**
     * \u521b\u5efa <code>new SubjectProvider</code> \u4f9b\u5f53\u524d\u6d4b\u8bd5\u8def\u5f84\u8c03\u7528\u3002
     * @param subject \u7528\u4e8e\u9694\u79bb <code>Subject</code> \u8c03\u7528\u5e76\u8bb0\u5f55\u4ea4\u4e92\u7684\u6d4b\u8bd5\u66ff\u8eab
     * @return \u5f53\u524d\u6d4b\u8bd5\u4f7f\u7528\u7684\u7ed3\u679c\uff0c\u53d6\u81ea <code>new SubjectProvider(){ &#64;Override public Subject getSubject() { return subject; } }</code>
     */
    private SubjectProvider provider(Subject subject) {
        return new SubjectProvider() {
            @Override
            public Subject getSubject() {
                return subject;
            }
        };
    }
}
