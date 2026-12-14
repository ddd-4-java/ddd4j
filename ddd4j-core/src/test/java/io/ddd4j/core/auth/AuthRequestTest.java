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
package io.ddd4j.core.auth;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import io.ddd4j.core.auth.session.AuthSessionConfig;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests for {@link AuthRequest}.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class AuthRequestTest {

    /**
     * 验证<code>request.getLoginId()</code> 等于 <code>"u1"</code>。
     */
    @Test
    void of_shouldCreateWithLoginId() {
        AuthRequest request = AuthRequest.of("u1");

        assertThat(request.getLoginId()).isEqualTo("u1");
    }

    /**
     * 验证<code>request.getLoginId()</code> 等于 <code>42L</code>。
     */
    @Test
    void constructor_shouldSetLoginId() {
        AuthRequest request = new AuthRequest(42L);

        assertThat(request.getLoginId()).isEqualTo(42L);
    }

    /**
     * 验证<code>request.getLoginIdAsString()</code> 等于 <code>"123"</code>。
     */
    @Test
    void getLoginIdAsString_shouldStringifyLoginId() {
        AuthRequest request = AuthRequest.of(123L);

        assertThat(request.getLoginIdAsString()).isEqualTo("123");
    }

    /**
     * 验证<code>request.getLoginIdAsString()</code>为空。
     */
    @Test
    void getLoginIdAsString_shouldReturnNullWhenAbsent() {
        AuthRequest request = new AuthRequest();

        assertThat(request.getLoginIdAsString()).isNull();
    }

    /**
     * 验证<code>result</code> 指向同一实例 <code>request</code>，<code>request.getTimeout()</code> 等于 <code>600L</code>。
     */
    @Test
    void setTimeout_shouldBeChainableAndForwardToSessionConfig() {
        AuthRequest request = AuthRequest.of("u1");

        AuthRequest result = request.setTimeout(600L);

        assertThat(result).isSameAs(request);
        assertThat(request.getTimeout()).isEqualTo(600L);
    }

    /**
     * 验证<code>mapper.readValue(mapper.writeValueAsString(inherited), AuthSessionConfig.class) .hasTimeoutOverride()</code>为假，<code>mapper.readValue(mapper.writeValueAsString(permanent), AuthSessionConfig.class) .hasTimeoutOverride()</code>为真。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void sessionConfigRoundTripDistinguishesInheritedAndPermanentTtl() throws Exception {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        AuthSessionConfig inherited = new AuthSessionConfig();
        AuthSessionConfig permanent = new AuthSessionConfig().setTimeout(-1);

        assertThat(mapper.readValue(mapper.writeValueAsString(inherited), AuthSessionConfig.class)
                .hasTimeoutOverride()).isFalse();
        assertThat(mapper.readValue(mapper.writeValueAsString(permanent), AuthSessionConfig.class)
                .hasTimeoutOverride()).isTrue();
    }

    /**
     * 验证<code>mapper.readTree(mapper.writeValueAsString(AuthRequest.of("u1"))).has("timeout")</code>为假，<code>mapper.readTree(mapper.writeValueAsString(AuthRequest.of("u1").setTimeout(-1))) .get("timeout").asLong()</code> 等于 <code>-1</code>，<code>legacy.getTimeout()</code> 等于 <code>-1</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void requestOmitsInheritedTimeoutAndPreservesExplicitFlatCompatibility() throws Exception {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

        assertThat(mapper.readTree(mapper.writeValueAsString(AuthRequest.of("u1"))).has("timeout"))
                .isFalse();
        assertThat(mapper.readTree(mapper.writeValueAsString(AuthRequest.of("u1").setTimeout(-1)))
                .get("timeout").asLong()).isEqualTo(-1);
        AuthRequest legacy = mapper.readValue("{\"loginId\":\"u1\",\"timeout\":-1}", AuthRequest.class);
        assertThat(legacy.getSessionConfig().hasTimeoutOverride()).isTrue();
        assertThat(legacy.getTimeout()).isEqualTo(-1);
    }

    /**
     * 验证<code>inherited.path("loginIdAsString").asString()</code> 等于 <code>"actual"</code>，<code>inherited.has("timeout")</code>为假。
     *
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    @Test
    void strictRequestRoundTripPreservesLoginIdAndTimeoutPresence() throws Exception {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        JsonNode inherited = mapper.valueToTree(AuthRequest.of("actual"));
        JsonNode permanent = mapper.valueToTree(AuthRequest.of("actual").setTimeout(-1));

        assertThat(inherited.path("loginIdAsString").asString()).isEqualTo("actual");
        assertThat(inherited.has("timeout")).isFalse();
        assertThat(permanent.path("timeout").asLong()).isEqualTo(-1);

        AuthRequest inheritedRoundTrip = mapper.treeToValue(inherited, AuthRequest.class);
        AuthRequest permanentRoundTrip = mapper.treeToValue(permanent, AuthRequest.class);
        assertThat(inheritedRoundTrip.getLoginId()).isEqualTo("actual");
        assertThat(permanentRoundTrip.getLoginId()).isEqualTo("actual");
        assertThat(inheritedRoundTrip.getSessionConfig().hasTimeoutOverride()).isFalse();
        assertThat(permanentRoundTrip.getSessionConfig().hasTimeoutOverride()).isTrue();
        assertThat(permanentRoundTrip.getTimeout()).isEqualTo(-1);
    }

    /**
     * 验证<code>actual.getLoginId()</code> 等于 <code>"actual"</code>，<code>actual.getLoginIdAsString()</code> 等于 <code>"actual"</code>，<code>mapper.readValue("{\"unmapped\":true}", AuthRequest.class)</code> 抛出 <code>UnrecognizedPropertyException.class</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void strictRequestTreatsComputedLoginIdAsReadOnly() throws Exception {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        AuthRequest actual = mapper.readValue(
                "{\"loginId\":\"actual\",\"loginIdAsString\":\"supplied\"}", AuthRequest.class);
        AuthRequest computedOnly = mapper.readValue("{\"loginIdAsString\":\"supplied\"}", AuthRequest.class);

        assertThat(actual.getLoginId()).isEqualTo("actual");
        assertThat(actual.getLoginIdAsString()).isEqualTo("actual");
        assertThat(computedOnly.getLoginId()).isNull();
        assertThatThrownBy(() -> mapper.readValue("{\"unmapped\":true}", AuthRequest.class))
                .isInstanceOf(UnrecognizedPropertyException.class);
    }

    /**
     * 验证<code>request.getDeviceType()</code> 等于 <code>"mobile"</code>。
     */
    @Test
    void setDeviceType_shouldForwardToSessionConfig() {
        AuthRequest request = AuthRequest.of("u1").setDeviceType("mobile");

        assertThat(request.getDeviceType()).isEqualTo("mobile");
    }

    /**
     * 验证<code>request.getPrincipal()</code> 指向同一实例 <code>principal</code>。
     */
    @Test
    void setPrincipal_shouldRoundTrip() {
        AuthPrincipal principal = new AuthPrincipal().setLoginId("u1");
        AuthRequest request = AuthRequest.of("u1").setPrincipal(principal);

        assertThat(request.getPrincipal()).isSameAs(principal);
    }

    /**
     * 验证<code>result</code> 指向同一实例 <code>request</code>，<code>request.getExtra()</code> 含对应条目 <code>"k"</code>、<code>"v"</code>。
     */
    @Test
    void extra_shouldAddEntryAndChain() {
        AuthRequest request = AuthRequest.of("u1");

        AuthRequest result = request.extra("k", "v");

        assertThat(result).isSameAs(request);
        assertThat(request.getExtra()).containsEntry("k", "v");
    }

    /**
     * 验证<code>request.extra(null, "v")</code> 抛出 <code>NullPointerException.class</code>。
     */
    @Test
    void extra_shouldRejectNullKey() {
        AuthRequest request = AuthRequest.of("u1");

        assertThatThrownBy(() -> request.extra(null, "v"))
                .isInstanceOf(NullPointerException.class);
    }

    /**
     * 验证<code>a</code> 等于 <code>b</code>，<code>a.hashCode()</code> 等于 <code>b.hashCode()</code>，<code>a</code> 不等于 <code>c</code>。
     */
    @Test
    void equals_shouldBeBasedOnLoginId() {
        AuthRequest a = AuthRequest.of("u1");
        AuthRequest b = AuthRequest.of("u1");
        AuthRequest c = AuthRequest.of("u2");

        assertThat(a).isEqualTo(b);
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
        assertThat(a).isNotEqualTo(c);
    }

    /**
     * 验证<code>s</code> 包含 <code>"u1"</code>。
     */
    @Test
    void toString_shouldContainLoginIdAndRealm() {
        AuthRequest request = AuthRequest.of("u1").setRealm("admin");

        String s = request.toString();

        assertThat(s).contains("u1").contains("admin");
    }

    /**
     * 验证<code>request.getRealm()</code> 等于 <code>"user"</code>。
     */
    @Test
    void realm_shouldRoundTrip() {
        AuthRequest request = AuthRequest.of("u1").setRealm("user");

        assertThat(request.getRealm()).isEqualTo("user");
    }

    /**
     * 显式设置的正数秒数应写入顶层，并在读回后仍覆盖默认会话策略。
     *
     * @throws Exception 登录请求读写失败时抛出
     */
    @Test
    void positiveTimeoutSurvivesRequestRoundTrip() throws Exception {
        JsonMapper mapper = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        JsonNode json = mapper.valueToTree(AuthRequest.of("actual").setTimeout(120));
        assertThat(json.get("timeout").asLong()).isEqualTo(120L);
        AuthRequest restored = mapper.treeToValue(json, AuthRequest.class);
        assertThat(restored.getSessionConfig().hasTimeoutOverride()).isTrue();
        assertThat(restored.getTimeout()).isEqualTo(120L);
    }
}
