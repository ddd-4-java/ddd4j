package io.ddd4j.sample.order.testkit;

import io.ddd4j.sample.order.testkit.http.HttpClient;
import io.ddd4j.sample.order.testkit.http.HttpRequest;
import io.ddd4j.sample.order.testkit.http.HttpResponse;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * 使用 Apache HttpClient 的 三条版本线共用的样例 HTTP 传输。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SampleHttpTransport {

    /**
     * 限制工具类实例化。
     */
    private SampleHttpTransport() {
    }

    /**
     * 向示例服务发送 HTTP 请求并读取响应。
     *
     * @param url        服务地址与请求路径
     * @param method     HTTP 方法
     * @param headers    驱动的缺省请求头
     * @param additional 单个请求的附加头
     * @param body       JSON 请求体，可为空
     * @return 实际响应状态码和正文
     * @throws IOException 请求传输失败或调用线程被中断
     */
    public static Response request(String url, String method, Map<String, String> headers,
                                   Map<String, String> additional, String body) throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new IOException("HTTP request interrupted", new InterruptedException());
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json");
        headers.forEach(builder::header);
        additional.forEach(builder::header);
        HttpRequest request = builder.method(method, body).build();
        CompletableFuture<HttpResponse<String>> exchange = HttpClient.newHttpClient()
                .sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            HttpResponse<String> response = exchange.get();
            return new Response(response.statusCode(), response.body());
        } catch (InterruptedException failure) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("HTTP request interrupted", failure);
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof IOException) {
                throw (IOException) cause;
            }
            throw new IOException("HTTP request failed", cause);
        }
    }

    /**
     * 实际 HTTP 响应的状态与正文。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Response {
        /**
         * HTTP 响应状态码。
         */
        private final int statusCode;
        /**
         * HTTP 响应正文。
         */
        private final String body;

        /**
         * 保存测试客户端接收到的状态码与响应正文。
         *
         * @param statusCode HTTP 响应状态码
         * @param body       HTTP 响应正文
         */
        private Response(int statusCode, String body) {
            this.statusCode = statusCode;
            this.body = body;
        }

        /**
         * 获取 HTTP 响应状态码。
         *
         * @return HTTP 响应状态码
         */
        public int statusCode() {
            return statusCode;
        }

        /**
         * 按响应字符集解码 HTTP 正文。
         *
         * @return 按响应声明字符集解码的正文，缺省 UTF-8
         */
        public String body() {
            return body;
        }
    }
}
