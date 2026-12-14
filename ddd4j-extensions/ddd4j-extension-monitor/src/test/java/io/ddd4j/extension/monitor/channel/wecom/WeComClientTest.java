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
package io.ddd4j.extension.monitor.channel.wecom;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link WeComClient} 集成测试。
 *
 * <p>使用 JDK 自带的 {@link HttpServer} mock 企业微信 webhook，验证：
 * <ul>
 *   <li>POST 到正确 URL（含 {@code key}）</li>
 *   <li>请求体是 JSON 且 {@code msgtype=markdown}</li>
 *   <li>JSON 里的 {@code markdown.content} 是原始 markdown 文本</li>
 *   <li>{@code at} 字段存在（默认 none）</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class WeComClientTest {

    /**
     * 当前测试启动并负责释放的本地服务。
     */
    private HttpServer server;
    /**
     * 当前测试服务绑定的本地端口。
     */
    private int port;

    /**
     * 测试前依次启动<code>server</code>。
     *
     * @throws IOException 读取或写入测试数据时发生 I/O 错误
     */
    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/cgi-bin/webhook/send", new Recorder());
        server.start();
    }

    /**
     * 测试后依次停止<code>server</code>。
     */
    @AfterEach
    void stopServer() {
        if (Objects.nonNull(server)) {
            server.stop(0);
        }
    }

    /**
     * 验证<code>method</code> 等于 <code>"POST"</code>，<code>query</code> 等于 <code>"key=wehook_key_test"</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void sendMarkdownShouldPostValidJsonPayload() throws Exception {
        // 客户端指向 mock server，key 自定
        WeComClient client = new WeComClient("wehook_key_test",
                "http://127.0.0.1:" + port + "/cgi-bin/webhook/send?key=");
        client.sendMarkdown("**hello** wecom");
        Thread.sleep(100);

        String method = Recorder.lastMethod;
        String query = Recorder.lastQuery;
        String body = Recorder.lastBody;

        assertThat(method).isEqualTo("POST");
        assertThat(query).isEqualTo("key=wehook_key_test");
        assertThat(body)
                .contains("\"msgtype\":\"markdown\"")
                .contains("\"markdown\":")
                .contains("\"content\":\"**hello** wecom\"")
                .contains("\"at\":");
    }

    /**
     * 简易 recorder，记录最近一次请求的 method / query / body。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static class Recorder implements HttpHandler {
        /**
         * 测试服务器最近收到的 HTTP 方法。
         */
        static volatile String lastMethod;
        /**
         * 测试服务器最近收到的请求查询字符串。
         */
        static volatile String lastQuery;
        /**
         * 测试服务器最近收到的 HTTP 请求正文。
         */
        static volatile String lastBody;

        /**
         * 根据本次调用更新 <code>lastMethod = exchange.getRequestMethod()</code>、<code>lastQuery = uri.getRawQuery()</code>，用于后续测试步骤。
         *
         * @param exchange 当前 HTTP 请求及响应交换对象
         * @throws IOException 读取或写入测试数据时发生 I/O 错误
         */
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            lastMethod = exchange.getRequestMethod();
            URI uri = exchange.getRequestURI();
            lastQuery = uri.getRawQuery();
            try (InputStream is = exchange.getRequestBody()) {
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = is.read(chunk)) != -1) {
                    buf.write(chunk, 0, n);
                }
                lastBody = new String(buf.toByteArray(), StandardCharsets.UTF_8);
            }
            byte[] resp = "{\"errcode\":0,\"errmsg\":\"ok\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        }
    }
}
