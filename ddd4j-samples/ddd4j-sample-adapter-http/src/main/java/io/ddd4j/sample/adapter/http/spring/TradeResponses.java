package io.ddd4j.sample.adapter.http.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.api.R;
import io.ddd4j.sample.adapter.http.response.Reply;
import org.springframework.http.ResponseEntity;

/**
 * MVC 只暴露客户端视图。共享命令总线的错误保留原 HTTP 状态。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class TradeResponses {
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private TradeResponses() {
    }

    /**
     * 将聚合或投影映射到固定的对外视图。
     *
     * @param value 待转换的聚合或投影
     * @param type  目标视图的类型令牌
     * @param <T>   对外返回的视图类型
     */
    static <T> T view(Object value, Class<T> type) {
        return JSON.convertValue(value, type);
    }

    /**
     * CQRS 入口复用跨框架端点时只转换一次响应，避免把错误包装成成功。
     *
     * @param reply 命令或查询返回的结果
     * @param type  客户端视图类型
     * @param <T>   对外返回的视图类型
     * @return 保留原 HTTP 状态码并携带业务视图的响应
     */
    public static <T> ResponseEntity<R<T>> respond(Reply reply, Class<T> type) {
        int status = reply.getStatus();
        R<T> body = status >= 400 ? R.of(status, reply.getPayload().path("error").asText("交易失败"))
                : R.success(view(reply.getPayload(), type));
        return ResponseEntity.status(status).body(body);
    }
}
