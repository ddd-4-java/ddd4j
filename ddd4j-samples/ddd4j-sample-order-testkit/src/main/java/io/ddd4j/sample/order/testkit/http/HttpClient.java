package io.ddd4j.sample.order.testkit.http;

import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.*;

/**
 * 使用现有 Apache HTTP 组件执行 各版本线示例的集成请求。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class HttpClient {
    /**
     * 请求完成时立即移除定时任务，空闲时释放后台线程。
     */
    private static final ScheduledThreadPoolExecutor DEADLINES = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "sample-http-deadline");
        thread.setDaemon(true);
        return thread;
    });

    static {
        DEADLINES.setRemoveOnCancelPolicy(true);
        DEADLINES.setKeepAliveTime(30, TimeUnit.SECONDS);
        DEADLINES.allowCoreThreadTimeOut(true);
    }

    /**
     * 保存 <code>connect Timeout</code> 对应的 <code>Duration</code> 数据。
     */
    private final Duration connectTimeout;

    /**
     * 构造商品交易示例用于发送 HTTP 请求的客户端。
     *
     * @param connectTimeout 传入此操作的 <code>Duration</code> 类型 <code>connectTimeout</code>
     */
    private HttpClient(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    /**
     * 按 <code>new Http Client</code> 的契约计算并返回结果。
     *
     * @return 返回表达式 <code>newBuilder().build()</code>
     */
    public static HttpClient newHttpClient() {
        return newBuilder().build();
    }

    /**
     * 按 <code>new Builder</code> 的契约计算并返回结果。
     *
     * @return 当前操作得到的 <code>Builder</code> 结果
     */
    public static Builder newBuilder() {
        return new Builder();
    }

    /**
     * 发送请求并在时限内读取完整响应。
     *
     * @param <T>     当前操作使用的泛型类型
     * @param request 待发送或处理的 HTTP 请求
     * @param handler 传入此操作的 <code>HttpResponse.BodyHandler&lt;T&gt;</code> 类型 <code>handler</code>
     * @return 当前操作得到的 <code>HttpResponse&lt;T&gt;</code> 结果
     * @throws IOException          读取或写入测试数据时发生 I/O 错误
     * @throws InterruptedException 等待测试操作时被中断
     */
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        if (Thread.interrupted()) {
            throw new InterruptedException("HTTP request interrupted");
        }
        return exchange(request.newExchange(), request.timeout(), handler);
    }

    /**
     * 发送一次可独立取消的 HTTP 交换并读取响应体。
     *
     * @param <T>      正文类型
     * @param exchange 当前调用独占的 Apache 请求
     * @param timeout  完整交换时限
     * @param handler  正文读取器
     * @return 状态、响应头和正文
     * @throws IOException 传输或读取失败
     */
    private <T> HttpResponse<T> exchange(HttpUriRequestBase exchange, Duration timeout,
                                         HttpResponse.BodyHandler<T> handler) throws IOException {
        URI uri;
        try {
            uri = exchange.getUri();
        } catch (java.net.URISyntaxException failure) {
            throw new IOException(failure);
        }
        org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager connector = PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setConnectTimeout(Timeout.ofMilliseconds(connectTimeout.toMillis())).build())
                .build();
        try (CloseableHttpClient client = HttpClients.custom().setConnectionManager(connector)
                .setDefaultRequestConfig(RequestConfig.custom().setResponseTimeout(Timeout.ofSeconds(20)).build())
                .disableRedirectHandling().disableAutomaticRetries().build()) {
            ScheduledFuture<?> deadline = DEADLINES.schedule(exchange::cancel,
                    timeout.toNanos(), TimeUnit.NANOSECONDS);
            try {
                return client.execute(exchange, response -> new HttpResponse<>(
                        uri, response.getCode(), response.getHeaders(),
                        handler.read(response.getEntity()), response.getVersion().toString()));
            } finally {
                deadline.cancel(false);
            }
        }
    }

    /**
     * 异步发送请求，取消返回的任务时中止它独占的底层交换。
     *
     * @param <T>     当前操作使用的泛型类型
     * @param request 待发送或处理的 HTTP 请求
     * @param handler 传入此操作的 <code>HttpResponse.BodyHandler&lt;T&gt;</code> 类型 <code>handler</code>
     * @return 按条件返回 <code>send(request, handler)</code>、<code>result</code>
     */
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
        HttpUriRequestBase exchange = request.newExchange();
        CompletableFuture<HttpResponse<T>> result = CompletableFuture.supplyAsync(() -> {
            try {
                return exchange(exchange, request.timeout(), handler);
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        });
        result.whenComplete((response, failure) -> {
            if (result.isCancelled()) {
                exchange.cancel();
            }
        });
        return result;
    }

    /**
     * 集中保存 <code>HTTP_1_1</code>，供当前模块使用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public enum Version {
        /**
         * 保存 <code>HTTP 1 1</code> 对应的 <code>Version</code> 数据。
         */
        HTTP_1_1
    }

    /**
     * 集中保存 <code>connectTimeout</code>，供当前模块使用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Builder {
        /**
         * 保存 <code>Duration.ofSeconds(20)</code>，供 <code>Builder</code> 的处理流程复用。
         */
        private Duration connectTimeout = Duration.ofSeconds(20);

        /**
         * 读取<code>this</code> 的当前值。
         *
         * @param timeout 等待 HTTP 操作完成的时间上限
         * @return 返回表达式 <code>this</code>
         */
        public Builder connectTimeout(Duration timeout) {
            this.connectTimeout = timeout;
            return this;
        }

        /**
         * 读取<code>this</code> 的当前值。
         *
         * @param version 传入此操作的 <code>Version</code> 类型 <code>version</code>
         * @return 返回表达式 <code>this</code>
         */
        public Builder version(Version version) {
            return this;
        }

        /**
         * 按 <code>build</code> 的契约计算并返回结果。
         *
         * @return 当前操作得到的 <code>HttpClient</code> 结果
         */
        public HttpClient build() {
            return new HttpClient(connectTimeout);
        }
    }
}
