package io.ddd4j.mq.rabbitmq;

import com.rabbitmq.client.CancelCallback;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.mq.annotation.MQEventListener;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.event.MQEventSerialization;
import io.ddd4j.mq.lifecycle.MQInitializationException;
import io.ddd4j.mq.lifecycle.MQStartupState;
import io.ddd4j.mq.listener.MQListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 原生订阅失败必须进入 MQ 启动状态机，并按监听器要求回滚相应资源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class RabbitMQConsumerStartupTest {
    /**
     * 为消费者启动测试提供模拟通道的 RabbitMQ 连接。
     */
    private Connection connection;
    /**
     * 客户端启动时创建的发布通道。
     */
    private Channel producer;
    /**
     * 订阅失败发生前已打开的通道。
     */
    private Channel started;
    /**
     * 是否已经触发预设的首次消费失败。
     */
    private Channel failed;
    /**
     * 用来核对可选订阅失败后继续启动的通道。
     */
    private Channel later;
    /**
     * 正在验证订阅启动和资源释放的 RabbitMQ 客户端。
     */
    private RabbitMQClient client;
    /**
     * 本轮消费者启动使用的客户端配置。
     */
    private RabbitMQProperties properties;
    /**
     * 模拟订阅阶段失败的异常。
     */
    private final IOException subscriptionFailure = new IOException("subscription denied");

    /**
     * 准备可模拟订阅失败的 RabbitMQ 连接和消费者。
     *
     * @throws Exception 创建监听器或配置模拟订阅通道失败时
     */
    @BeforeEach
    void setUp() throws Exception {
        connection = mock(Connection.class);
        producer = mock(Channel.class);
        started = mock(Channel.class);
        failed = mock(Channel.class);
        later = mock(Channel.class);
        for (Channel channel : Arrays.asList(producer, started, failed, later)) {
            when(channel.isOpen()).thenReturn(true);
        }
        when(connection.createChannel()).thenReturn(producer, started, failed, later);
        when(failed.basicConsume(anyString(), eq(false), any(DeliverCallback.class), any(CancelCallback.class)))
                .thenThrow(subscriptionFailure);
        properties = new RabbitMQProperties();
        properties.setEnabled(true);
        properties.setBroker("rabbit");
        properties.setExchange("events");
        properties.setAutoAck(false);
        properties.setProducerChannelPoolSize(1);
        client = new RabbitMQClient(connection);
    }

    /**
     * 关闭客户端并清除测试注册的全局上下文。
     */
    @AfterEach
    void tearDown() {
        try {
            client.close();
        } finally {
            BaseContext.clear();
        }
    }

    /**
     * 必需订阅失败时终止启动并释放已取得的资源。
     *
     * @throws Exception 创建监听器或配置模拟订阅通道失败时
     */
    @Test
    void requiredSubscriptionFailureMustFailStartupAndRollbackEarlierResources() throws Exception {
        List<MQListener> listeners = Arrays.asList(listener("first", true), listener("failed", true),
                listener("later", true));

        MQInitializationException exception = assertThrows(MQInitializationException.class,
                () -> client.init(listeners, properties, mock(MQEventSerialization.class), null));

        assertSame(subscriptionFailure, exception.getCause());
        assertEquals(MQStartupState.FAILED, client.startupStatus().snapshot().state());
        assertEquals(1, client.startupStatus().snapshot().failures().size());
        assertNull(BaseContext.get(MQEvent.MQ_EVENT_PUBLISHER));
        verify(producer).close();
        verify(started).close();
        verify(failed).close();
        verify(connection, times(3)).createChannel();
        verify(connection, never()).close();
    }

    /**
     * 可选订阅失败时允许其余监听器继续运行。
     *
     * @throws Exception 创建监听器或配置模拟订阅通道失败时
     */
    @Test
    void optionalSubscriptionFailureMustDegradeAndContinueOtherListeners() throws Exception {
        List<MQListener> listeners = Arrays.asList(listener("first", true), listener("failed", false),
                listener("later", true));

        client.init(listeners, properties, mock(MQEventSerialization.class), null);

        assertEquals(MQStartupState.DEGRADED, client.startupStatus().snapshot().state());
        assertEquals(1, client.startupStatus().snapshot().failures().size());
        assertFalse(client.startupStatus().snapshot().failures().get(0).required());
        assertNotNull(BaseContext.get(MQEvent.MQ_EVENT_PUBLISHER));
        verify(failed).close();
        verify(producer, never()).close();
        verify(started, never()).close();
        verify(later).basicConsume(anyString(), eq(false), any(DeliverCallback.class), any(CancelCallback.class));
        verify(connection, never()).close();
    }

    /**
     * 将处理方法封装为客户端可以注册的监听器。
     *
     * @param group    测试订阅使用的消费组名
     * @param required 订阅失败时是否阻止客户端启动
     * @return 本次订阅使用的监听器描述
     * @throws Exception 创建监听器或配置模拟订阅通道失败时
     */
    private static MQListener listener(String group, boolean required) throws Exception {
        Method method = Handler.class.getMethod("handle", MQEvent.class);
        MQListener listener = MQListener.of(new Handler(), method, method.getAnnotation(MQEventListener.class));
        listener.setGroup(group);
        listener.setRequired(required);
        return listener;
    }

    /**
     * 本用例只注册订阅，业务消费由适配器往返测试覆盖。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Handler {
        /**
         * 接收订阅消息以观察客户端分发行为。
         *
         * @param event 当前用例交给处理器的事件
         */
        @MQEventListener(topic = "orders", tags = "*")
        public void handle(MQEvent event) {
        }
    }
}
