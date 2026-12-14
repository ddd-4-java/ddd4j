package io.ddd4j.mq.kafka;

import io.ddd4j.core.context.BaseContext;
import io.ddd4j.mq.MQProperties;
import io.ddd4j.mq.annotation.MQEventListener;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.event.MQEventSerialization;
import io.ddd4j.mq.listener.MQListener;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.MockConsumer;
import org.apache.kafka.clients.consumer.OffsetResetStrategy;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.stream.Collectors;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 多分区批次重试必须保留未处理消息，且同一分区不能越过失败记录。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class KafkaConsumerBatchRetryTest {

    /**
     * 在下一次消费前清除线程绑定的上下文。
     */
    @AfterEach
    void clearContext() {
        BaseContext.clear();
    }

    /**
     * 单条消费失败后各分区仍按自身顺序处理。
     *
     * @throws Exception 初始化模拟消费或执行分区重试失败时
     */
    @Test
    void shouldProcessEveryPartitionInOrderAfterOneRecordFails() throws Exception {
        MockConsumer<String, String> consumer = new MockConsumer<>(OffsetResetStrategy.EARLIEST);
        ExecutorService executor = mock(ExecutorService.class);
        KafkaMQClient client = new KafkaMQClient(new KafkaMQProperties(), null) {
            @Override
            public Consumer<MQEvent> initProducer(MQProperties properties) {
                return null;
            }

            @Override
            org.apache.kafka.clients.consumer.Consumer<String, String> createConsumer(Properties properties) {
                return consumer;
            }

            @Override
            ExecutorService createConsumerExecutor(MQListener listener) {
                return executor;
            }
        };
        RetryHandler handler = new RetryHandler();
        Method method = RetryHandler.class.getMethod("handle", MQEvent.class);
        MQListener listener = MQListener.of(handler, method, method.getAnnotation(MQEventListener.class));
        MQProperties properties = new MQProperties();
        properties.setEnabled(true);
        properties.setBroker("kafka");
        properties.setAutoAck(false);
        TopicPartition first = new TopicPartition("orders", 0);
        TopicPartition second = new TopicPartition("orders", 1);
        Map<TopicPartition, OffsetAndMetadata> committed = new HashMap<>();

        consumer.schedulePollTask(() -> {
            consumer.rebalance(Arrays.asList(first, second));
            Map<TopicPartition, Long> beginningOffsets = new HashMap<>();
            beginningOffsets.put(first, 0L);
            beginningOffsets.put(second, 0L);
            consumer.updateBeginningOffsets(beginningOffsets);
            addRecords(consumer, 2);
        });
        // MockConsumer 按当前 position 过滤这些记录，模拟 broker 重投以及后续新消息。
        consumer.schedulePollTask(() -> addRecords(consumer, 3));
        consumer.schedulePollTask(() -> {
            committed.putAll(consumer.committed(new HashSet<>(Arrays.asList(first, second))));
            client.close();
        });

        try {
            client.init(Arrays.asList(listener), properties, serialization(), null);
            ArgumentCaptor<Runnable> worker = ArgumentCaptor.forClass(Runnable.class);
            verify(executor).execute(worker.capture());
            worker.getValue().run();

            assertEquals(Arrays.asList("0:0", "0:1", "0:2"), handler.handled.stream()
                    .filter(id -> id.startsWith("0:")).collect(Collectors.toList()));
            assertEquals(Arrays.asList("1:0", "1:1", "1:2"), handler.handled.stream()
                    .filter(id -> id.startsWith("1:")).collect(Collectors.toList()));
            assertEquals(3L, committed.get(first).offset());
            assertEquals(3L, committed.get(second).offset());
        } finally {
            client.close();
        }
    }

    /**
     * 向两个分区提供相同长度的事件日志。
     *
     * @param consumer 本轮重试场景使用的模拟消费者
     * @param count    每个分区预置的消息数量
     */
    private static void addRecords(MockConsumer<String, String> consumer, int count) {
        for (int partition = 0; partition < 2; partition++) {
            for (int offset = 0; offset < count; offset++) {
                consumer.addRecord(new ConsumerRecord<>("orders", partition, offset,
                        "key", partition + ":" + offset));
            }
        }
    }

    /**
     * 创建供 Kafka 重试场景读取消息的序列化组件。
     *
     * @return 本次消费使用的消息编解码器
     */
    private static MQEventSerialization serialization() {
        return new MQEventSerialization() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T serialize(Object value) {
                return (T) value.toString();
            }

            @Override
            public <S, T> T deserialize(S value, Class<T> type) {
                MQEvent event = new MQEvent();
                event.setTopic("orders");
                event.setMsgId(value.toString());
                return type.cast(event);
            }
        };
    }

    /**
     * 首次消费失败，后续记录业务实际完成的顺序。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class RetryHandler {
        /**
         * 是否已经触发预设的首次消费失败。
         */
        private boolean failed;
        /**
         * 消息实际进入处理器的顺序。
         */
        private final List<String> handled = new ArrayList<>();

        /**
         * 记录消费顺序并按测试安排模拟单条消息失败。
         *
         * @param event 当前用例交给处理器的事件
         */
        @MQEventListener(topic = "orders", tags = "*")
        public void handle(MQEvent event) {
            if (!failed) {
                failed = true;
                throw new IllegalStateException("retry first delivery");
            }
            handled.add(event.getMsgId());
        }
    }
}
