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
package io.ddd4j.core.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.exception.ValidateException;
import org.junit.jupiter.api.Test;

import java.io.Serializable;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link R}.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class RTest {

    /**
     * 验证<code>response.getMsg()</code> 等于 <code>"quota exceeded"</code>，<code>response.getData()</code>为空，<code>response.getCode()</code> 等于 <code>ApiCode.FAIL.getCode()</code>。
     */
    @Test
    void fail_withString_shouldTreatArgumentAsMessage() {
        R<Object> response = R.fail("quota exceeded");
        assertThat(response.getMsg()).isEqualTo("quota exceeded");
        assertThat(response.getData()).isNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.FAIL.getCode());
    }

    /**
     * 验证<code>response.getData()</code>为空，<code>response.getCode()</code> 等于 <code>ApiCode.FAIL.getCode()</code>，<code>response.getMsg()</code> 等于 <code>ApiCode.FAIL.getDesc()</code>。
     */
    @Test
    void fail_withNullObject_shouldKeepFailureMetadata() {
        R<Object> response = ApiCode.FAIL.toResponse((Object) null);
        assertThat(response.getData()).isNull();
        assertThat(response.getCode()).isEqualTo(ApiCode.FAIL.getCode());
        assertThat(response.getMsg()).isEqualTo(ApiCode.FAIL.getDesc());
    }

    /**
     * 验证<code>response.getData()</code> 指向同一实例 <code>payload</code>，<code>response.getCode()</code> 等于 <code>ApiCode.FAIL.getCode()</code>，<code>response.isOk()</code>为假。
     */
    @Test
    void fail_withObjectData_shouldPreservePayload() {
        Map<String, String> payload = Collections.singletonMap("reason", "quota");
        R<Map<String, String>> response = ApiCode.FAIL.toResponse(payload);
        assertThat(response.getData()).isSameAs(payload);
        assertThat(response.getCode()).isEqualTo(ApiCode.FAIL.getCode());
        assertThat(response.getMsg()).isEqualTo(ApiCode.FAIL.getDesc());
        assertThat(response.isOk()).isFalse();
    }

    /**
     * 验证<code>r.getCode()</code> 等于 <code>ApiCode.OK.getCode()</code>，<code>r.getMsg()</code> 等于 <code>ApiCode.OK.getDesc()</code>，<code>r.isEmpty()</code>为真。
     */
    @Test
    void ok_shouldReturnSuccessCodeAndNullData() {
        R<String> r = R.ok();

        assertThat(r.getCode()).isEqualTo(ApiCode.OK.getCode());
        assertThat(r.getMsg()).isEqualTo(ApiCode.OK.getDesc());
        assertThat(r.getData()).isNull();
        assertThat(r.isOk()).isTrue();
        assertThat(r.isEmpty()).isTrue();
    }

    /**
     * 验证<code>r.getCode()</code> 等于 <code>ApiCode.OK.getCode()</code>，<code>r.getData()</code> 等于 <code>"hello"</code>，<code>r.isEmpty()</code>为假。
     */
    @Test
    void ok_withData_shouldCarryPayload() {
        R<String> r = R.ok("hello");

        assertThat(r.getCode()).isEqualTo(ApiCode.OK.getCode());
        assertThat(r.getData()).isEqualTo("hello");
        assertThat(r.isOk()).isTrue();
        assertThat(r.isEmpty()).isFalse();
    }

    /**
     * 验证<code>r.getMsg()</code> 等于 <code>"custom-msg"</code>，<code>r.getData()</code> 等于 <code>"data"</code>，<code>r.isOk()</code>为真。
     */
    @Test
    void ok_withMsgAndData_shouldUseProvidedMessage() {
        R<String> r = R.ok("custom-msg", "data");

        assertThat(r.getMsg()).isEqualTo("custom-msg");
        assertThat(r.getData()).isEqualTo("data");
        assertThat(r.isOk()).isTrue();
    }

    /**
     * 验证<code>r.getCode()</code> 等于 <code>ApiCode.FAIL.getCode()</code>，<code>r.isOk()</code>为假。
     */
    @Test
    void fail_shouldReturnFailCode() {
        R<String> r = R.fail();

        assertThat(r.getCode()).isEqualTo(ApiCode.FAIL.getCode());
        assertThat(r.isOk()).isFalse();
    }

    /**
     * 验证<code>r.getCode()</code> 等于 <code>ApiCode.FAIL.getCode()</code>，<code>r.getMsg()</code> 等于 <code>"boom"</code>，<code>r.isOk()</code>为假。
     */
    @Test
    void fail_withMsg_shouldCarryMessage() {
        R<String> r = R.fail("boom");

        assertThat(r.getCode()).isEqualTo(ApiCode.FAIL.getCode());
        assertThat(r.getMsg()).isEqualTo("boom");
        assertThat(r.isOk()).isFalse();
    }

    /**
     * 验证<code>r.getCode()</code> 等于 <code>403</code>，<code>r.getMsg()</code> 等于 <code>"forbidden"</code>，<code>r.isOk()</code>为假。
     */
    @Test
    void fail_withCodeAndMsg_shouldCarryBoth() {
        R<String> r = R.of(403, "forbidden");

        assertThat(r.getCode()).isEqualTo(403);
        assertThat(r.getMsg()).isEqualTo("forbidden");
        assertThat(r.isOk()).isFalse();
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>409</code>，<code>response.getMsg()</code> 等于 <code>ApiCode.FAIL.getDesc()</code>，<code>response.getData()</code>为空。
     */
    @Test
    void fail_withSerializableCode_shouldPreserveCodeAndDefaultMessage() {
        R<Object> response = R.fail((Serializable) 409);
        assertThat(response.getCode()).isEqualTo(409);
        assertThat(response.getMsg()).isEqualTo(ApiCode.FAIL.getDesc());
        assertThat(response.getData()).isNull();
    }

    /**
     * 验证<code>r.isOk()</code>为真。
     */
    @Test
    void isOk_shouldAcceptSuccessCodeToo() {
        R<String> r = new R<>(ApiCode.SUCCESS.getCode(), ApiCode.SUCCESS.getDesc(), "data");

        assertThat(r.isOk()).isTrue();
    }

    /**
     * 验证<code>R.empty(null)</code>为真，<code>R.empty(R.ok())</code>为真，<code>R.empty(R.ok("data"))</code>为假。
     */
    @Test
    void empty_shouldDetectNullDataOrNullResponse() {
        assertThat(R.empty(null)).isTrue();
        assertThat(R.empty(R.ok())).isTrue();
        assertThat(R.empty(R.ok("data"))).isFalse();
    }

    /**
     * 验证<code>target.getCode()</code> 等于 <code>source.getCode()</code>，<code>target.getMsg()</code> 等于 <code>source.getMsg()</code>，<code>target.getData()</code>为空。
     */
    @Test
    void transform_shouldCopyCodeAndMsg() {
        R<String> source = R.fail("error");

        R<Integer> target = R.transform(source);

        assertThat(target.getCode()).isEqualTo(source.getCode());
        assertThat(target.getMsg()).isEqualTo(source.getMsg());
        assertThat(target.getData()).isNull();
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>200</code>，<code>response.getMsg()</code> 等于 <code>"created"</code>，<code>response.getData()</code>为空。
     */
    @Test
    void success_withString_shouldPreserveCustomMessage() {
        R<Object> response = R.success("created");
        assertThat(response.getCode()).isEqualTo(200);
        assertThat(response.getMsg()).isEqualTo("created");
        assertThat(response.getData()).isNull();
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>ApiCode.SUCCESS.getCode()</code>，<code>response.getMsg()</code> 等于 <code>ApiCode.SUCCESS.getReason()</code>，<code>response.getData()</code> 等于 <code>"payload"</code>。
     */
    @Test
    void success_withObjectString_shouldPreservePayload() {
        R<Object> response = R.success((Object) "payload");
        assertThat(response.getCode()).isEqualTo(ApiCode.SUCCESS.getCode());
        assertThat(response.getMsg()).isEqualTo(ApiCode.SUCCESS.getReason());
        assertThat(response.getData()).isEqualTo("payload");
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>"404"</code>，<code>response.getMsg()</code> 等于 <code>"missing"</code>，<code>response.getData()</code>为空。
     */
    @Test
    void of_withStringCode_shouldPreserveExplicitSerializableCode() {
        R<Object> response = R.of((Serializable) "404", "missing");
        assertThat(response.getCode()).isEqualTo("404");
        assertThat(response.getMsg()).isEqualTo("missing");
        assertThat(response.getData()).isNull();
    }

    /**
     * 验证<code>json.get("code").asInt()</code> 等于 <code>400</code>，<code>json.get("msg").asText()</code> 等于 <code>"invalid input"</code>，<code>okJson.has("error")</code>为假。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void jackson_shouldPreserveResponseFieldsAndValidationErrors() throws Exception {
        Map<String, String> error = new HashMap<>();
        error.put("field", "email");
        error.put("message", "invalid");
        List<Map<String, String>> errors = Collections.singletonList(error);
        R<Object> response = R.of((CustomApiCode) ApiCode.BAD_REQUEST, "invalid input", errors);
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.readTree(mapper.writeValueAsString(response));
        assertThat(json.get("code").asInt()).isEqualTo(400);
        assertThat(json.get("msg").asText()).isEqualTo("invalid input");
        assertThat(json.get("error").get(0).get("field").asText()).isEqualTo("email");
        assertThat(json.has("message")).isFalse();
        JsonNode okJson = mapper.readTree(mapper.writeValueAsString(R.ok("payload")));
        assertThat(okJson.get("code").asInt()).isZero();
        assertThat(okJson.get("data").asText()).isEqualTo("payload");
        assertThat(okJson.has("error")).isFalse();
    }

    /**
     * 验证<code>response.getCode()</code> 等于 <code>42001</code>，<code>response.getMsg()</code> 等于 <code>"retry later"</code>，<code>response.isOk()</code>为假。
     */
    @Test
    void customApiCode_shouldBuildResponseWithMessageAndPayload() {
        CustomApiCode customCode = new CustomApiCode() {
            @Override
            public Integer getCode() {
                return 42001;
            }

            @Override
            public String getReason() {
                return "quota exhausted";
            }
        };

        R<String> response = customCode.toResponse("retry later", "payload");

        assertThat(response.getCode()).isEqualTo(42001);
        assertThat(response.getMsg()).isEqualTo("retry later");
        assertThat(response.getData()).isEqualTo("payload");
        assertThat(response.isOk()).isFalse();
    }

    /**
     * 验证<code>exception.getCode()</code> 等于 <code>400</code>，<code>exception.getMessage()</code> 等于 <code>"invalid input"</code>。
     */
    @Test
    void validationFailure_shouldUseUnifiedBadRequestCode() {
        ValidateException exception = new ValidateException("invalid input");

        assertThat(exception.getCode()).isEqualTo(400);
        assertThat(exception.getMessage()).isEqualTo("invalid input");
    }


}
