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
package io.ddd4j.extension.monitor.channel.dingtalk;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link DingTalkClient} 集成测试。
 *
 * <p>使用 JDK 自带的 {@link HttpServer} mock 钉钉 webhook，验证：
 * <ul>
 *   <li>POST 到目标 URL（含 access_token / timestamp / sign）</li>
 *   <li>请求体 payload 与传入一致</li>
 *   <li>签名满足 {@code "timestamp\n" + secret} → HmacSHA256 → Base64 → URL-encode</li>
 * </ul>
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class DingTalkClientTest {

    /**
     * 签发和校验测试令牌固定使用的密钥样本。
     */
    private static final String SECRET = "SEC1234567890abcdef";

    /**
     * 当前测试启动并负责释放的本地服务。
     */
    private HttpServer server;
    /**
     * 当前测试服务绑定的本地端口。
     */
    private int port;

    /**
     * 期望签名（与 {@code DingTalkClient#getSign} 等价）。
     *
     * @param timestamp 签名使用的时间戳
     * @param secret    用于计算签名的密钥
     * @return 用于比较的预期签名
     * @throws Exception 测试签名算法无法创建或初始化
     */
    private static String expectedSign(long timestamp, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] signData = mac.doFinal((timestamp + "\n" + secret).getBytes(StandardCharsets.UTF_8));
        String b64 = java.util.Base64.getEncoder().encodeToString(signData);
        return java.net.URLEncoder.encode(b64, "UTF-8");
    }

    /**
     * 读取 <code>out</code> 供当前测试使用。
     *
     * @param query 用来读取测试数据的查询对象
     * @return 当前测试使用的结果，取自 <code>out</code>
     * @throws java.io.UnsupportedEncodingException 尝试执行当前测试操作失败
     */
    private static Map<String, String> parseQuery(String query) throws java.io.UnsupportedEncodingException {
        Map<String, String> out = new HashMap<>();
        if (Objects.isNull(query)) {
            return out;
        }
        for (String pair : query.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                out.put(URLDecoder.decode(pair.substring(0, idx), "UTF-8"),
                        URLDecoder.decode(pair.substring(idx + 1), "UTF-8"));
            }
        }
        return out;
    }

    /**
     * 测试前依次启动<code>server</code>。
     *
     * @throws IOException 读取或写入测试数据时发生 I/O 错误
     */
    @BeforeEach
    void startServer() throws IOException {
        // 端口 0 让 OS 分配空闲端口，避免冲突
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/robot/send", new Recorder());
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
     * 验证<code>method</code> 等于 <code>"POST"</code>，<code>query</code> 包含 <code>"access_token=access_token_test"</code>，<code>q.get("sign")</code> 等于 <code>expected</code>。
     *
     * @throws Exception 等待并发操作时失败
     */
    @Test
    void sendMarkdownShouldPostValidSignedRequest() throws Exception {
        // 客户端指向 mock server，accessToken 由测试自行提供
        DingTalkClient client = new DingTalkClient("access_token_test", SECRET,
                "http://127.0.0.1:" + port + "/robot/send?access_token=");
        client.sendMarkdown("{\"msgtype\":\"markdown\",\"markdown\":{\"title\":\"t\",\"text\":\"hello\"}}");
        // POST 是同步的，等待异步 server 端 handler 落完
        Thread.sleep(100);

        // 取回 mock server 记录的最新请求
        String method = Recorder.lastMethod;
        String query = Recorder.lastQuery;
        String body = Recorder.lastBody;

        assertThat(method).isEqualTo("POST");
        assertThat(body)
                .contains("\"msgtype\":\"markdown\"")
                .contains("\"text\":\"hello\"");

        assertThat(query)
                .contains("access_token=access_token_test")
                .contains("timestamp=")
                .contains("&sign=");

        Map<String, String> q = parseQuery(query);
        long ts = Long.parseLong(q.get("timestamp"));
        // 客户端写入 URL 时做了 URLEncoder.encode（b64 中的 '+' 不编码、'=' 编码为 %3D）。
        // 我们在服务端解析时已经 URLDecoder 一次恢复为裸 b64，所以期望签名同样做"先 URL 编再解"。
        String expected = java.net.URLDecoder.decode(expectedSign(ts, SECRET), "UTF-8");
        assertThat(q.get("sign")).isEqualTo(expected);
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
