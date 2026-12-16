/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package io.ddd4j.sample.vertx;

import io.ddd4j.sample.vertx.adapter.web.route.VertxOrderRoutes.TokenResponse;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 三线 Vert.x 令牌响应值对象契约。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class VertxTokenResponseContractTest {

    /**
     * 验证<code>response.getToken()</code> 等于 <code>"token-1"</code>，<code>response.token()</code> 等于 <code>response.getToken()</code>，<code>response.toString().contains("token=token-1")</code>为真。
     */
    @Test
    void tokenResponseKeepsBeanAndComponentAccessors() {
        TokenResponse response = new TokenResponse("token-1");
        assertEquals("token-1", response.getToken());
        assertEquals(response.getToken(), response.token());
        assertEquals(response, new TokenResponse("token-1"));
        assertEquals(response.hashCode(), new TokenResponse("token-1").hashCode());
        assertEquals(-1143986792, response.hashCode());
        assertNotEquals(response, new TokenResponse("token-2"));
        assertEquals("VertxOrderRoutes.TokenResponse(token=token-1)", response.toString());
        assertTrue(response.toString().contains("token=token-1"));
    }

    /**
     * 验证<code>Json.decodeValue(json, TokenResponse.class)</code> 等于 <code>response</code>。
     */
    @Test
    void tokenResponseRoundTripsUsingOnlyTheTokenField() {
        TokenResponse response = new TokenResponse("token-1");
        String json = Json.encode(response);
        assertEquals(new JsonObject().put("token", "token-1"), new JsonObject(json));
        assertEquals(response, Json.decodeValue(json, TokenResponse.class));
    }
}
