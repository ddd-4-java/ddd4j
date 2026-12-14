package io.ddd4j.sample.order.testkit.http;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 检查缓慢但持续发送数据的服务端也受整次请求超时约束。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class HttpDeadlineTest {
    /**
     * 同步和异步调用在响应体仍持续到达时终止读取。
     *
     * @throws Exception 访问流式响应或等待请求结束失败时
     */
    @Test
    void deadlineIncludesStreamingBody() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                exchange.sendResponseHeaders(200, 0);
                for (int i = 0; i < 30; i++) {
                    exchange.getResponseBody().write(65);
                    exchange.getResponseBody().flush();
                    Thread.sleep(50);
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            HttpClient client = HttpClient.newHttpClient();
            assertThrows(IOException.class, () -> client.send(
                    HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(450)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()));
            ExecutionException failure = assertThrows(ExecutionException.class, () -> client.sendAsync(
                    HttpRequest.newBuilder(uri).timeout(Duration.ofMillis(450)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()).get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(failure.getCause() instanceof IOException);
        } finally {
            server.stop(0);
        }
    }
}
