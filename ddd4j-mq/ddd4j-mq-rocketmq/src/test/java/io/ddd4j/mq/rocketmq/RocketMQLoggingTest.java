package io.ddd4j.mq.rocketmq;

import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.logging.org.slf4j.Logger;
import org.apache.rocketmq.logging.org.slf4j.LoggerFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 检查 RocketMQ 重定位的日志接口与宿主日志系统之间的连接。
 */
@Slf4j
class RocketMQLoggingTest {

    /** 确认客户端使用宿主日志级别，且类路径不再包含内嵌的网络接收器。 */
    @Test
    void shouldRouteClientLogsToHostWithoutEmbeddedReceiver() {
        assertNull(getClass().getResource(
                "/org/apache/rocketmq/logging/ch/qos/logback/classic/net/SocketReceiver.class"));
        String name = log.getName();
        Logger client = LoggerFactory.getILoggerFactory().getLogger(name);
        assertEquals("io.github.aliyunmq.slf4j.api.bridge.ILoggerFactoryAdapter",
                LoggerFactory.getILoggerFactory().getClass().getName());
        assertEquals(name, client.getName());
        assertEquals(log.isDebugEnabled(), client.isDebugEnabled());
        client.info("RocketMQ client logger connected to {}", name);
    }
}
