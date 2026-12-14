package io.ddd4j.kit.lang;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 验证 Jackson 版本适配后公开日期时间 JSON 契约在三线一致。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class JsonKitDateTimeContractTest {

    /**
     * 验证<code>JsonKit.toJson(value)</code> 等于 <code>"\"2026-10-13\""</code>，<code>JsonKit.toObject("\"2026-10-13\"", LocalDate.class)</code> 等于 <code>value</code>。
     */
    @Test
    void localDateUsesTheConfiguredCalendarFormat() {
        LocalDate value = LocalDate.of(2026, 10, 13);
        assertEquals("\"2026-10-13\"", JsonKit.toJson(value));
        assertEquals(value, JsonKit.toObject("\"2026-10-13\"", LocalDate.class));
    }

    /**
     * 验证<code>JsonKit.toJson(value)</code> 等于 <code>"\"2026-10-13 09:08:07\""</code>，<code>JsonKit.toObject("\"2026-10-13 09:08:07\"", LocalDateTime.class)</code> 等于 <code>value</code>。
     */
    @Test
    void localDateTimeUsesTheConfiguredSecondPrecisionFormat() {
        LocalDateTime value = LocalDateTime.of(2026, 10, 13, 9, 8, 7);
        assertEquals("\"2026-10-13 09:08:07\"", JsonKit.toJson(value));
        assertEquals(value, JsonKit.toObject("\"2026-10-13 09:08:07\"", LocalDateTime.class));
    }

    /**
     * 验证<code>JsonKit.toJson(value)</code> 等于 <code>"\"2026-10-13T01:08:07Z\""</code>，<code>JsonKit.toObject("\"2026-10-13T01:08:07Z\"", Instant.class)</code> 等于 <code>value</code>。
     */
    @Test
    void instantUsesIsoStringFormat() {
        Instant value = Instant.parse("2026-10-13T01:08:07Z");
        assertEquals("\"2026-10-13T01:08:07Z\"", JsonKit.toJson(value));
        assertEquals(value, JsonKit.toObject("\"2026-10-13T01:08:07Z\"", Instant.class));
    }

    /**
     * 验证<code>JsonKit.toJson(value)</code> 等于 <code>"\"PT1M7S\""</code>，<code>JsonKit.toObject("\"PT1M7S\"", Duration.class)</code> 等于 <code>value</code>。
     */
    @Test
    void durationUsesIsoStringFormat() {
        Duration value = Duration.ofSeconds(67);
        assertEquals("\"PT1M7S\"", JsonKit.toJson(value));
        assertEquals(value, JsonKit.toObject("\"PT1M7S\"", Duration.class));
    }
}
