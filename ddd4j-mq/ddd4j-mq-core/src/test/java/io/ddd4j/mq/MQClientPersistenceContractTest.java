package io.ddd4j.mq;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.BaseContext;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.kit.lang.MapKit;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.event.MQEventSerialization;
import io.ddd4j.mq.listener.MQListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 <code>MQClientPersistenceContract</code> 在 <code>persist</code> 等场景中的行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class MQClientPersistenceContractTest {

    /**
     * 测试后依次清除<code>BaseContext</code>。
     */
    @AfterEach
    void clearContext() {
        BaseContext.clear();
    }

    /**
     * 嵌套消费即使处理失败也要恢复调用方的租户。
     *
     * @throws Throwable 处理器将消费失败传递给客户端时
     */
    @Test
    void nestedConsumptionRestoresTheCallingTenantEvenWhenTheInnerHandlerFails() throws Throwable {
        MQClient client = client();
        client.init(Collections.emptyList(), properties(), serialization(), message ->
                assertEquals(message.getTenantId(), ThreadContext.get(ContextConstants.TENANT_ID)));
        IllegalStateException failure = new IllegalStateException("inner handler");
        MQListener inner = listener(message -> {
            assertNull(ThreadContext.get(ContextConstants.TENANT_ID));
            assertFalse(ThreadContext.contains("outer"));
            ThreadContext.set("inner", true);
            throw failure;
        });
        MQListener outer = listener(message -> {
            assertEquals("orders", ThreadContext.get(ContextConstants.TENANT_ID));
            assertFalse(ThreadContext.contains("request"));
            ThreadContext.set("outer", true);
            assertSame(failure, assertThrows(IllegalStateException.class, () -> client.consume(inner, event())));
            assertEquals("orders", ThreadContext.get(ContextConstants.TENANT_ID));
            assertFalse(ThreadContext.contains("inner"));
            assertEquals(Boolean.TRUE, ThreadContext.get("outer"));
        });
        MQEvent order = event();
        order.setTenantId("orders");
        try (ThreadContext.Scope scope = ThreadContext.open(new HashMap<>(MapKit.ofMap(ContextConstants.TENANT_ID, "caller", "request", 1)))) {
            client.consume(outer, order, null);
            assertEquals(MapKit.ofMap(ContextConstants.TENANT_ID, "caller", "request", 1), ThreadContext.getResources());
            assertSame(failure, assertThrows(IllegalStateException.class, () -> client.consume(inner, event(), null)));
            assertEquals(MapKit.ofMap(ContextConstants.TENANT_ID, "caller", "request", 1), ThreadContext.getResources());
        }
    }

    /**
     * 将处理方法封装为客户端可以注册的监听器。
     *
     * @param handler 执行消息处理的回调
     * @return 本次订阅使用的监听器描述
     * @throws NoSuchMethodException 找不到约定的监听方法时
     */
    private MQListener listener(MessageHandler handler) throws NoSuchMethodException {
        return MQListener.builder().bean(handler).method(MessageHandler.class.getMethod("handle", MQEvent.class))
                .topic("orders").tags("*").supports(Collections.singletonList("*"))
                .group("test").namespace("").separator(".").build();
    }

    /**
     * 验证<code>client.consume(listener(invoked), event(), null)</code> 抛出 <code>IllegalStateException.class</code>，<code>invoked.get()</code>为假。
     *
     * @throws Throwable 读取测试数据或等待测试结果失败
     */
    @Test
    void persistShouldFailBeforeBusinessHandlerWhenStorerIsMissing() throws Throwable {
        AtomicBoolean invoked = new AtomicBoolean();
        MQClient client = client();
        MQProperties properties = properties();
        client.init(Collections.<MQListener>emptyList(), properties, serialization(), null);

        assertThrows(IllegalStateException.class,
                () -> client.consume(listener(invoked), event(), null));
        assertFalse(invoked.get());
    }

    /**
     * 验证<code>client.consume(listener(invoked), event(), null)</code> 抛出 <code>IllegalStateException.class</code>，<code>invoked.get()</code>为假。
     *
     * @throws Throwable 读取测试数据或等待测试结果失败
     */
    @Test
    void persistShouldFailBeforeBusinessHandlerWhenStoreFails() throws Throwable {
        AtomicBoolean invoked = new AtomicBoolean();
        MQClient client = client();
        MQProperties properties = properties();
        client.init(Collections.<MQListener>emptyList(), properties, serialization(), event -> {
            assertNull(ThreadContext.get(ContextConstants.TENANT_ID));
            throw new IllegalStateException("store unavailable");
        });

        try (ThreadContext.Scope scope = ThreadContext.open(Collections.singletonMap(ContextConstants.TENANT_ID, "caller"))) {
            assertThrows(IllegalStateException.class, () -> client.consume(listener(invoked), event(), null));
            assertEquals("caller", ThreadContext.get(ContextConstants.TENANT_ID));
        }
        assertFalse(invoked.get());
    }

    /**
     * 构造 <code>MQClient</code> 作为当前测试的输入或结果。
     *
     * @return 提供给后续契约断言的 <code>MQClient</code> 结果
     */
    private MQClient client() {
        return new MQClient() {
            @Override
            public String impl() {
                return "test";
            }

            @Override
            public Consumer<MQEvent> initProducer(MQProperties properties) {
                return null;
            }

            @Override
            public boolean initConsumer(MQListener listener, MQProperties properties) {
                return false;
            }
        };
    }

    /**
     * 读取 <code>properties</code> 供当前测试使用。
     *
     * @return 当前测试使用的结果，取自 <code>properties</code>
     */
    private MQProperties properties() {
        MQProperties properties = new MQProperties();
        properties.setEnabled(true);
        properties.setBroker("test");
        properties.setPersist(true);
        return properties;
    }

    /**
     * 构造 <code>MQEventSerialization</code> 作为当前测试的输入或结果。
     *
     * @return 提供给后续契约断言的 <code>MQEventSerialization</code> 结果
     */
    private MQEventSerialization serialization() {
        return new MQEventSerialization() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T serialize(Object event) {
                return (T) "{}";
            }

            @Override
            public <S, T> T deserialize(S value, Class<T> type) {
                return null;
            }
        };
    }

    /**
     * 调用 <code>Handler.class.getMethod()</code>、<code>MQListener.builder()</code>、<code>Collections.singletonList()</code> 执行当前夹具操作。
     *
     * @param invoked 本次调用使用的 <code>AtomicBoolean</code> 参数 <code>invoked</code>
     * @return 提供给后续契约断言的 <code>MQListener</code> 结果
     * @throws Exception 当前用例准备资源或调用测试入口失败
     */
    private MQListener listener(AtomicBoolean invoked) throws Exception {
        Handler handler = new Handler(invoked);
        Method method = Handler.class.getMethod("handle", MQEvent.class);
        return MQListener.builder().bean(handler).method(method).topic("orders").tags("*")
                .supports(Collections.singletonList("*")).group("test").namespace("").separator(".").build();
    }

    /**
     * 读取 <code>event</code> 供当前测试使用。
     *
     * @return 当前测试使用的结果，取自 <code>event</code>
     */
    private MQEvent event() {
        MQEvent event = new MQEvent();
        event.setTopic("orders");
        return event;
    }

    /**
     * 模拟监听器的消息处理回调，允许处理失败向上传递。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public interface MessageHandler {
        /**
         * 接收订阅消息以观察客户端分发行为。
         *
         * @param event 当前用例交给处理器的事件
         * @throws Throwable 处理器将消费失败传递给客户端时
         */
        void handle(MQEvent event) throws Throwable;
    }

    /**
     * 将 <code>invoked</code> 等状态一起传入当前测试，供调用或结果断言使用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class Handler {
        /**
         * 记录受测执行器或监听器是否被调用。
         */
        private final AtomicBoolean invoked;

        /**
         * 设置 <code>invoked</code>，用于构造 <code>Handler</code> 测试实例。
         *
         * @param invoked 用于初始化 <code>Handler</code> 的 <code>AtomicBoolean</code> 值
         */
        Handler(AtomicBoolean invoked) {
            this.invoked = invoked;
        }

        /**
         * 调用 <code>invoked.set()</code> 执行当前夹具操作。
         *
         * @param event 交给被测入口处理的测试领域事件
         */
        public void handle(MQEvent event) {
            invoked.set(true);
        }
    }
}
