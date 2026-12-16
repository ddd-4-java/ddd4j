package io.ddd4j.sample.testkit.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.kit.lang.StrKit;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 两个原生认证 WAR 共用相同的 HTTP、响应结构、租户和数据库审计断言。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SpringAuthDriver {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();
    private final String base;
    private final BlockingQueue<Optional<String>> observations;
    private final String credentialHeader;
    private final String credentialPrefix;
    private final String tenant = System.getProperty("SAMPLE_TENANT_ID",
            System.getenv().getOrDefault("SAMPLE_TENANT_ID", "shop-a"));
    private int lastStatus;

    /**
     * @param base             应用地址，包含实际部署上下文
     * @param observations     请求完成时服务端外层过滤器采集的上下文
     * @param credentialHeader 原生认证头或 Cookie
     * @param credentialPrefix 凭据值前缀
     */
    public SpringAuthDriver(String base, BlockingQueue<Optional<String>> observations,
                            String credentialHeader, String credentialPrefix) {
        this.base = base;
        this.observations = observations;
        this.credentialHeader = credentialHeader;
        this.credentialPrefix = credentialPrefix;
    }

    /**
     * @return 最近一次真实 HTTP 状态码
     */
    public int lastStatus() {
        return lastStatus;
    }

    /**
     * @return 当前工作线程在请求退出后是否残留认证上下文
     */
    public Optional<String> contextPrincipal() {
        try {
            return Objects.requireNonNull(observations.poll(10, TimeUnit.SECONDS), "request observation missing");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * @param username 登录名
     * @param password 登录口令
     * @return 后端签发的会话凭据
     */
    public String login(String username, String password) {
        String body;
        try {
            body = "username=" + URLEncoder.encode(username, StandardCharsets.UTF_8.name())
                    + "&password=" + URLEncoder.encode(password, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException failure) {
            throw new IllegalStateException(failure);
        }
        JsonNode result = request("POST", "/auth/login", "", body, tenant);
        String token = result.path("token").asText();
        if (StrKit.isBlank(token) || result.has("password")) {
            throw new AssertionError("登录响应未正确提供会话凭据");
        }
        return token;
    }

    /**
     * @param token 登录凭据
     * @return 当前会话实际主体
     */
    public String authenticatedPrincipal(String token) {
        return request("GET", "/auth/me", token, "", tenant).path("loginId").asText();
    }

    /**
     * @param token 要注销的登录凭据
     */
    public void logout(String token) {
        request("POST", "/auth/logout", token, "", tenant);
    }

    /**
     * @param method HTTP 方法
     * @param path   应用相对路径
     * @param token  登录凭据
     * @param body   请求数据
     * @return 业务响应的 JSON 数据
     */
    public String call(String method, String path, String token, String body) {
        return call(method, path, token, body, tenant);
    }

    /**
     * @param method   HTTP 方法
     * @param path     应用相对路径
     * @param token    登录凭据
     * @param body     请求数据
     * @param tenantId 请求指定的租户
     * @return 业务响应的 JSON 数据
     */
    public String call(String method, String path, String token, String body, String tenantId) {
        return request(method, path, token, body, tenantId).toString();
    }

    /**
     * 使用选定的原生请求头验证业务码与 HTTP 状态。
     *
     * @param method   HTTP 方法
     * @param path     应用相对路径
     * @param token    登录凭据
     * @param body     请求数据
     * @param tenantId 当前请求选择的租户
     * @return 从统一响应提取的业务数据
     */
    private JsonNode request(String method, String path, String token, String body, String tenantId) {
        try {
            String type = "/auth/login".equals(path) ? "application/x-www-form-urlencoded" : "application/json";
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", type).header("X-Tenant-Id", tenantId).header("X-User-Id", "987654")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
            if (path.endsWith("/payment")) {
                builder.header("Idempotency-Key", "checkout-confirmation");
            }
            if (!token.isEmpty()) {
                builder.header(credentialHeader, credentialPrefix + token);
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            lastStatus = response.statusCode();
            JsonNode envelope = JSON.readTree(response.body());
            int expected = lastStatus >= 400 ? lastStatus : 200;
            if (Objects.isNull(envelope) || envelope.path("code").asInt(-1) != expected
                    || !envelope.path("msg").isTextual()) {
                throw new AssertionError(path + " 响应结构或业务状态码异常，HTTP " + lastStatus);
            }
            if (lastStatus == 401 || lastStatus == 403) {
                throw new SecurityException(envelope.path("msg").asText());
            }
            if (lastStatus >= 400) {
                throw new IllegalStateException("HTTP " + lastStatus + " " + envelope.path("msg").asText());
            }
            return envelope.path("data");
        } catch (IOException exception) {
            throw new AssertionError(path + " 无法读取真实 HTTP JSON 响应", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    /**
     * 验证四表的创建人、改价人和历史成交快照，覆盖伪造用户头无效的场景。
     *
     * @param url      隔离测试库 URL
     * @param username 数据库用户
     * @param password 数据库口令
     * @param orderNo  当前订单号
     */
    public void assertOrderAudit(String url, String username, String password, String orderNo) {
        String sql = "SELECT g.created_by, s.created_by, o.created_by, i.created_by, s.updated_by, "
                + "s.sale_price_cent, i.unit_price_cent FROM trade_order o "
                + "JOIN trade_order_item i ON i.order_id=o.id AND i.tenant_id=o.tenant_id "
                + "JOIN goods_sku s ON s.id=i.sku_id AND s.tenant_id=i.tenant_id "
                + "JOIN goods_spu g ON g.id=s.spu_id AND g.tenant_id=s.tenant_id "
                + "WHERE o.tenant_id=? AND o.order_no=?";
        try (Connection connection = DriverManager.getConnection(url, username, password);
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenant);
            statement.setString(2, orderNo);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next() || rows.getLong(6) != 1800L || rows.getLong(7) != 1250L) {
                    throw new AssertionError("调价后未找到正确的目录价格和成交快照");
                }
                for (int index = 1; index <= 5; index++) {
                    if (rows.getLong(index) != 1002L) {
                        throw new AssertionError("审计字段没有记录已认证的写入人，列号 " + index);
                    }
                }
            }
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
