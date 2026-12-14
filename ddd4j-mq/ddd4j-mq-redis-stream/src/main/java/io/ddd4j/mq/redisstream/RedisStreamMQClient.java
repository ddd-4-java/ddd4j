/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.mq.redisstream;
import java.util.Objects;

import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.mq.MQClient;
import io.ddd4j.mq.MQProperties;
import io.ddd4j.mq.delivery.MQDeliveryHeaders;
import io.ddd4j.mq.event.MQEvent;
import io.ddd4j.mq.lifecycle.MQClientLifecycle;
import io.ddd4j.mq.lifecycle.MQStartupStatus;
import io.ddd4j.mq.listener.MQListener;
import io.ddd4j.mq.message.Acknowledgment;
import io.ddd4j.mq.message.MessageHeaders;
import io.ddd4j.mq.util.TagMatcher;
import lombok.extern.slf4j.Slf4j;
import redis.clients.jedis.StreamEntryID;
import redis.clients.jedis.UnifiedJedis;
import redis.clients.jedis.params.XReadGroupParams;
import redis.clients.jedis.params.XAutoClaimParams;
import redis.clients.jedis.resps.StreamEntry;
import redis.clients.jedis.resps.StreamGroupInfo;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Redis Stream 客户端实现（纯 Java，零 Spring 依赖）。
 *
 * <p>100% 对齐 base-mq {@code RedisStreamClient} 风格：仅 3 个公开方法
 * {@link #impl()} / {@link #initProducer} / {@link #initConsumer}，
 * 逻辑全部内联，守护线程循环。
 *
 * <ul>
 *   <li>{@link #initProducer} —— 同步执行 {@code jedis.xadd(streamKey, payload)}，
 *       仅在 Redis 确认写入后向调用方返回</li>
 *   <li>{@link #initConsumer} —— {@code xgroupCreate}（如不存在）+ 守护线程 {@code xreadGroup} 轮询，
 *       每条消息反序列化、构建 {@link RedisStreamAcknowledgment} 后调 {@link #consume} 统一消费，
 *       autoAck=false 时手动 {@code xack}</li>
 * </ul>
 *
 * <p>Stream key 通过 {@link MQClient#resolveTopic(MQEvent, MQProperties)} /
 * {@link MQClient#resolveTopic(MQListener, MQProperties)} 解析；
 * 默认拼接符 {@code :}（Redis Stream 习惯），可由 {@link #defaultConcat()} 覆写决定。
 * tag header 通过 {@link #tagHeaderKey()}（默认 {@code "ddd4jTag"}）写入 stream 字段，
 * 消费者读取同 key 走应用层 {@link TagMatcher#match} 过滤（Redis Stream 无 broker 端 selector）。
 *
 * <p>注：构造方法 1 接收 {@link UnifiedJedis} 而非旧版 {@code Jedis}——Jedis 7.x 已将
 * {@code Jedis} 与 {@code UnifiedJedis} 拆为兄弟接口，{@link RedisStreamAcknowledgment}
 * 的契约需要 {@code UnifiedJedis}，故统一走该类型（{@code JedisPooled} / 任何标准 Jedis 7.x 客户端均可注入）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j(topic = "### DDD4J-MQ : redisStreamMQClient ###")
public class RedisStreamMQClient implements MQClient {

    /**
     * 运行 Redis Stream 订阅读取循环的执行器集合。
     */
    private final List<ExecutorService> consumerExecutors = new CopyOnWriteArrayList<>();
    /**
     * 注册工作循环时由当前适配器拥有的消费者连接。
     */
    private final List<UnifiedJedis> ownedConsumerClients = new CopyOnWriteArrayList<>();

    /**
     * 双构造：构造方法 1 直接持有外部注入的 Jedis 客户端（UnifiedJedis 形态）。
     */
    private final UnifiedJedis injectedJedis;
    /**
     * 双构造：构造方法 2 持有 properties，第一次调用时 lazy 构造 Jedis。
     */
    private final RedisStreamMQProperties properties;
    /**
     * 协调消息客户端启动、初始化和关闭的生命周期。
     */
    private final MQClientLifecycle lifecycle = new MQClientLifecycle();
    /**
     * 组件的启动状态和启动失败诊断信息。
     */
    private final MQStartupStatus startupStatus = new MQStartupStatus("redisStream");
    /**
     * lazy 构造的 Jedis（volatile 保证发布可见性）。
     */
    private volatile UnifiedJedis lazyJedis;

    /**
     * 使用已有 Jedis 客户端创建 Stream 消息客户端。
     *
     * @param jedis Jedis 客户端
     */
    public RedisStreamMQClient(UnifiedJedis jedis) {
        this.injectedJedis = jedis;
        this.properties = null;
    }

    /**
     * 根据连接配置创建 Stream 消息客户端。
     *
     * @param properties Redis Stream 配置
     */
    public RedisStreamMQClient(RedisStreamMQProperties properties) {
        this.injectedJedis = null;
        this.properties = properties;
    }

    /**
     * 检查 Redis Stream 读取结果是否包含至少一条消息。
     *
     * @param messages Redis 返回的按 Stream 分组的读取结果
     * @return 存在可处理条目时返回 true
     */
    private static boolean hasEntries(List<Map.Entry<String, List<StreamEntry>>> messages) {
        return Objects.nonNull(messages) && messages.stream()
                .anyMatch(entry -> Objects.nonNull(entry.getValue()) && !entry.getValue().isEmpty());
    }

    /**
     * 优先从原生消息的标准头读取消息标识，缺少时回退到兼容头。
     *
     * @param fields 当前 Redis Stream 条目的字段映射
     * @return 用于后续消费确认的业务消息标识，头均缺失时为空
     */
    static String messageId(Map<String, String> fields) {
        String messageId = fields.get(MessageHeaders.HEADER_MESSAGE_ID);
        return StrKit.isNotEmpty(messageId)
                ? messageId
                : fields.get(MessageHeaders.LEGACY_HEADER_MESSAGE_ID);
    }

    /**
     * 获取当前实例使用的 Jedis 客户端（注入优先，否则 lazy 构造）。
     *
     * @return 当前适配器使用的 Jedis 客户端
     */
    private UnifiedJedis jedis() {
        if (Objects.nonNull(injectedJedis)) {
            return injectedJedis;
        }
        UnifiedJedis j = lazyJedis;
        if (Objects.isNull(j)) {
            synchronized (this) {
                j = lazyJedis;
                if (Objects.isNull(j)) {
                    j = properties.newJedis();
                    lazyJedis = j;
                    UnifiedJedis ownedJedis = j;
                    lifecycle.register("redis-stream-client", ownedJedis::close);
                }
            }
        }
        return j;
    }

    /**
     * 返回此消息适配器在 DDD4J 中登记的实现名。
     *
     * @return 实际返回<code>"redisStream"</code>，供调用方取得当前值
     */
    @Override
    public String impl() {
        return "redisStream";
    }

    /**
     * 返回管理连接、生产者和消费者资源的生命周期对象。
     *
     * @return 当前消息适配器用于登记和关闭资源的生命周期对象
     */
    @Override
    public MQClientLifecycle lifecycle() {
        return lifecycle;
    }

    // ========================= 生产者 =========================

    /**
     * 返回消息客户端当前记录的启动状态。
     *
     * @return 当前消息适配器记录的启动状态
     */
    @Override
    public MQStartupStatus startupStatus() {
        return startupStatus;
    }

    // ========================= 消费者 =========================

    /**
     * Redis Stream 默认拼接符 {@code :}（Redis 命名习惯）。
     *
     * @return 默认的流名称连接字符串
     */
    @Override
    public String defaultConcat() {
        return ":";
    }

    /**
     * 准备消息生产者并返回可发布事件的入口。
     *
     * @param properties MQ 配置
     * @return 接收待发布事件的函数
     */
    @Override
    public Consumer<MQEvent> initProducer(MQProperties properties) {
        return mqEvent -> {
            String payload = serialization().serialize(mqEvent).toString();
            String streamKey = resolveTopic(mqEvent, properties);
            Map<String, String> fields = new HashMap<>();
            fields.put("payload", payload);
            fields.putAll(mqEvent.headerMap());
            if (Objects.nonNull(mqEvent.getTag())) {
                fields.put(tagHeaderKey(), mqEvent.getTag());
            }
            try {
                jedis().xadd(streamKey, StreamEntryID.NEW_ENTRY, fields);
                log.info("Publish MQ [{}]: {}", streamKey, payload);
            } catch (Exception exception) {
                log.error("Publish MQ [{}]: {} failed!", streamKey, payload, exception);
                throw new IllegalStateException("Publish Redis Stream event failed: " + mqEvent.getMsgId(), exception);
            }
        };
    }

    /**
     * 为监听器建立消息消费所需的订阅和客户端资源。
     *
     * <p>此实现调用 <code>streamProperties.getConsumerName()</code>。</p>
     *
     * @param listener   监听器定义
     * @param properties MQ 配置
     * @return 消费者完成注册时为真
     * @throws Exception 当前框架、存储或底层客户端无法完成此操作时
     */
    @Override
    public boolean initConsumer(MQListener listener, MQProperties properties) throws Exception {
        RedisStreamMQProperties streamProperties = this.properties;
        if (Objects.isNull(streamProperties) && properties instanceof RedisStreamMQProperties) {
            streamProperties = (RedisStreamMQProperties) properties;
        }
        final RedisStreamMQProperties consumerSettings = streamProperties;
        String configuredConsumerName = Objects.nonNull(streamProperties)
                ? streamProperties.getConsumerName() : null;
        String consumerName = StrKit.isNotEmpty(configuredConsumerName)
                && !"ddd4j".equals(configuredConsumerName)
                ? configuredConsumerName + "-" + listener.getMethod().getName()
                : listener.getMethod().getName();
        final UnifiedJedis consumerJedis;
        if (Objects.nonNull(this.properties)) {
            consumerJedis = this.properties.newJedis();
            ownedConsumerClients.add(consumerJedis);
            lifecycle.register("redis-stream-consumer-client", consumerJedis::close);
        } else {
            consumerJedis = jedis();
        }
        // 订阅 streamKey=namespace:topic[:tag]（应用层过滤全部正向 tag，故多 stream 各订阅一份）
        List<String> topics = new ArrayList<>();
        String mainTopic = resolveTopic(listener, properties);
        topics.add(mainTopic);
        if (StrKit.isNotEmpty(listener.getTags())) {
            Set<String> tags = TagMatcher.findIncludes(listener.getTags());
            for (String tag : tags) {
                String t = resolveTopic(namespace(listener.getNamespace(), properties),
                        listener.getTopic(), tag, concat(null));
                if (!topics.contains(t)) {
                    topics.add(t);
                }
            }
        }

        Map<String, StreamEntryID> streamKeys = new HashMap<>();
        Map<String, StreamEntryID> pendingKeys = new HashMap<>();
        Map<String, StreamEntryID> claimCursors = new HashMap<>();
        try {
            UnifiedJedis jedis = consumerJedis;
            // 创建消费组（忽略已存在）
            for (String topic : topics) {
                if (!jedis.exists(topic)) {
                    Map<String, String> empty = new HashMap<>();
                    empty.put("payload", "{}");
                    jedis.xadd(topic, StreamEntryID.NEW_ENTRY, empty);
                }
                List<StreamGroupInfo> streamGroupInfos = jedis.xinfoGroups(topic);
                List<String> streamGroupInfoGroupNames = streamGroupInfos.stream().map(StreamGroupInfo::getName)
                        .collect(Collectors.toList());
                if (!streamGroupInfoGroupNames.contains(listener.getGroup())) {
                    jedis.xgroupCreate(topic, listener.getGroup(), new StreamEntryID("0-0"), true);
                }
                streamKeys.put(topic, StreamEntryID.UNRECEIVED_ENTRY);
                pendingKeys.put(topic, new StreamEntryID("0-0"));
                claimCursors.put(topic, new StreamEntryID("0-0"));
            }
        } catch (Exception e) {
            log.error("Create consumer group failed!", e);
            return false;
        }

        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ddd4j-redis-stream-" + listener.getRouteExpression(this.defaultConcat()));
            t.setDaemon(true);
            return t;
        });
        consumerExecutors.add(executor);
        lifecycle.register("redis-stream-consumer-executor", executor::shutdownNow);
        executor.submit(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    UnifiedJedis jedis = consumerJedis;
                    // 稳定 consumer 重启后先恢复自己的 PEL，再读取尚未投递的新消息。
                    List<Map.Entry<String, List<StreamEntry>>> messages = jedis.xreadGroup(listener.getGroup(),
                            consumerName,
                            XReadGroupParams.xReadGroupParams().count(10), pendingKeys);
                    if (!hasEntries(messages) && Objects.nonNull(consumerSettings)
                            && consumerSettings.isAutoClaimEnabled()) {
                        List<Map.Entry<String, List<StreamEntry>>> claimedMessages = new ArrayList<>();
                        for (String topic : topics) {
                            Map.Entry<StreamEntryID, List<StreamEntry>> claimed = jedis.xautoclaim(
                                    topic, listener.getGroup(), consumerName,
                                    consumerSettings.getClaimMinIdleMillis(), claimCursors.get(topic),
                                    XAutoClaimParams.xAutoClaimParams()
                                            .count(Math.max(1, consumerSettings.getCount())));
                            claimCursors.put(topic, claimed.getKey());
                            if (Objects.nonNull(claimed.getValue()) && !claimed.getValue().isEmpty()) {
                                claimedMessages.add(new AbstractMap.SimpleEntry<>(topic, claimed.getValue()));
                            }
                        }
                        messages = claimedMessages;
                    }
                    if (!hasEntries(messages)) {
                        messages = jedis.xreadGroup(listener.getGroup(), consumerName,
                                XReadGroupParams.xReadGroupParams().count(10).block(1000), streamKeys);
                    }
                    if (!hasEntries(messages)) {
                        // 没有消息，短暂休眠，避免CPU占用过高
                        TimeUnit.MILLISECONDS.sleep(1000);
                        continue;
                    }

                    for (Map.Entry<String, List<StreamEntry>> entry : messages) {
                        for (StreamEntry streamEntry : entry.getValue()) {
                            String payload = streamEntry.getFields().get("payload");
                            String tag = streamEntry.getFields().get(tagHeaderKey());
                            if (!TagMatcher.match(tag, listener.getTags())) {
                                jedis.xack(entry.getKey(), listener.getGroup(), streamEntry.getID());
                                continue;
                            }
                            MQEvent mqEvent = serialization().deserialize(payload, listener.payloadType());
                            if (Objects.isNull(mqEvent)) {
                                jedis.xack(entry.getKey(), listener.getGroup(), streamEntry.getID());
                                log.warn("Consume MQ [{}] failed: the mqEvent is null", listener.getRouteExpression(this.defaultConcat()));
                                continue;
                            }
                            String messageId = messageId(streamEntry.getFields());
                            if (StrKit.isNotEmpty(messageId)) {
                                mqEvent.setMsgId(messageId);
                            }
                            String correlationId = streamEntry.getFields().get(MQDeliveryHeaders.CORRELATION_ID);
                            if (StrKit.isNotEmpty(correlationId)) {
                                mqEvent.setCorrelationId(correlationId);
                            }
                            String causationId = streamEntry.getFields().get(MQDeliveryHeaders.CAUSATION_ID);
                            if (StrKit.isNotEmpty(causationId)) {
                                mqEvent.setCausationId(causationId);
                            }
                            Acknowledgment ack = new RedisStreamAcknowledgment(
                                    jedis, entry.getKey(), listener.getGroup(), streamEntry.getID(),
                                    mqEvent.getMsgId(), mqEvent.getCorrelationId());
                            try {
                                // 消费消息
                                consume(listener, mqEvent, ack);
                                // 仅在持久化与业务处理均成功后确认；autoAck 不得早于处理。
                                if (!ack.isAcknowledged()) {
                                    ack.ackSingle();
                                }
                            } catch (Throwable e) {
                                log.error("Consume MQ [{}] failed: {}", listener.getRouteExpression(this.defaultConcat()), payload, e);
                            }
                        }
                    }
                } catch (Throwable e) {
                    log.error("Consume MQ [{}] failed!", listener.getRouteExpression(this.defaultConcat()), e);
                    try {
                        TimeUnit.MILLISECONDS.sleep(5000);
                    } catch (InterruptedException ex) {
                        throw new RuntimeException(ex);
                    }
                }
            }
        });

        return true;
    }

    /**
     * 释放消息客户端拥有的运行资源，并在退出时登记组件已停止。
     */
    @Override
    public void close() {
        try {
            lifecycle.close();
        } finally {
            consumerExecutors.clear();
            ownedConsumerClients.clear();
            lazyJedis = null;
            startupStatus.stopped();
        }
    }

}
