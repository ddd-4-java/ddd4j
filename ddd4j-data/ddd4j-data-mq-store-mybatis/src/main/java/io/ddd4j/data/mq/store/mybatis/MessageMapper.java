package io.ddd4j.data.mq.store.mybatis;

import io.ddd4j.mq.delivery.MQOutboxRecord;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;

/** 宿主会话只执行追加和去重，派发会话负责其余操作。 */
interface MessageMapper {
    int append(@Param("item") MQOutboxRecord item, @Param("headers") String headers,
               @Param("status") short status, @Param("tenant") String tenant);

    int receive(@Param("consumer") String consumer, @Param("id") String id,
                @Param("processed") Instant processed, @Param("tenant") String tenant);

    List<String> due(@Param("now") Instant now, @Param("limit") int limit);

    int claim(@Param("id") String id, @Param("owner") String owner,
              @Param("now") Instant now, @Param("until") Instant until);

    Row load(String id);

    int publish(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    Integer attempts(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now);

    int retry(@Param("id") String id, @Param("owner") String owner, @Param("now") Instant now,
              @Param("status") short status, @Param("next") Instant next, @Param("error") String error);

    int replay(@Param("id") String id, @Param("next") Instant next);

    @Getter
    @Setter
    final class Row {
        private String id;
        private String destination;
        private String body;
        private String headers;
        private Instant availableAt;
        private String owner;
        private Instant leaseUntil;
        private int attempts;
        private String lastError;
        private Instant publishedAt;
    }
}
