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
package io.ddd4j.sample.app;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.ddd.event.DomainEventPublisher;
import io.ddd4j.mq.integration.IntegrationEventEnvelope;
import io.ddd4j.mq.integration.PublishResult;
import io.ddd4j.mq.integration.ReliableEventWriter;
import io.ddd4j.sample.app.integration.TradeOrderIntegrationEventMapper;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.client.command.TradeOrderItemCmd;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;
import io.ddd4j.sample.domain.trade.event.TradeOrderPlaced;
import io.ddd4j.sample.domain.trade.model.TradeOrder;
import io.ddd4j.sample.domain.trade.repository.TradeOrderRepository;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 验证订单业务与 Outbox 写入处于同一事务，并保持旧本地事件发布行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class ReliableCatalogServiceTest {

    /**
     * 创建可触发订单和集成事件写入的下单命令。
     *
     * @return 本轮交易的下单参数
     */
    private static PlaceTradeOrderCmd command() {
        PlaceTradeOrderCmd command = new PlaceTradeOrderCmd();
        command.setTenantId("tenant-a");
        command.setOrderNo("O-1");
        command.setShopId(7L);
        TradeOrderItemCmd item = new TradeOrderItemCmd();
        item.setSkuCode("S1");
        item.setQuantity(1L);
        command.setItems(ImmutableList.of(item));
        return command;
    }

    /**
     * 通过可观察的状态模拟交易的提交与回滚。
     *
     * @param active     标记模拟事务是否处于活动状态
     * @param committed  记录交易是否已经提交
     * @param rolledBack 记录交易是否已经回滚
     * @return 记录事务生命周期的交易接口
     */
    private static TradeSession.Transactions transactions(AtomicBoolean active, AtomicBoolean committed,
                                                          AtomicBoolean rolledBack) {
        TradeSession session = session();
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, java.util.function.Function<TradeSession, T> work) {
                active.set(true);
                try {
                    T result = work.apply(session);
                    committed.set(true);
                    return result;
                } catch (RuntimeException exception) {
                    rolledBack.set(true);
                    throw exception;
                } finally {
                    active.set(false);
                }
            }
        };
    }

    /**
     * 绑定订单处理所需的仓储和事务资源。
     *
     * @return 当前订单业务会话
     */
    private static TradeSession session() {
        GoodsSpuRepository goods = new GoodsSpuRepository() {
            @Override
            public GoodsSpu lockByCode(String spuCode) {
                throw new AssertionError("下单不应修改商品");
            }

            @Override
            public GoodsSpu replace(GoodsSpu model) {
                throw new AssertionError("下单不应更换规格");
            }

            @Override
            public void deleteGoods(GoodsSpu model) {
                throw new AssertionError("下单不应删除商品");
            }

            @Override
            public GoodsSpu findByCode(String code) {
                return null;
            }

            @Override
            public GoodsSkuOffer findOffer(long shopId, String skuCode) {
                return new GoodsSkuOffer(1L, "Lunch", "Weekday", 1250L);
            }

            @Override
            public Optional<GoodsSpu> findById(Long id) {
                return Optional.empty();
            }

            @Override
            public GoodsSpu save(GoodsSpu aggregate) {
                return aggregate;
            }
        };
        TradeOrderRepository orders = new TradeOrderRepository() {
            @Override
            public TradeOrder findByOrderNo(String orderNo) {
                return null;
            }

            @Override
            public TradeOrder lockByOrderNo(String orderNo) {
                return null;
            }

            @Override
            public Optional<TradeOrder> findById(Long id) {
                return Optional.empty();
            }

            @Override
            public TradeOrder save(TradeOrder aggregate) {
                return aggregate;
            }
        };
        return new TradeSession() {
            @Override
            public GoodsSpuRepository goods() {
                return goods;
            }

            @Override
            public TradeOrderRepository orders() {
                return orders;
            }
        };
    }

    /**
     * 订单与集成事件登记在同一事务中。
     */
    @Test
    void shouldWriteOrderAndIntegrationEventInsideSameTransaction() {
        AtomicBoolean active = new AtomicBoolean();
        AtomicBoolean committed = new AtomicBoolean();
        TradeSession.Transactions transactions = transactions(active, committed, new AtomicBoolean());
        ReliableEventWriter writer = Mockito.mock(ReliableEventWriter.class);
        Mockito.when(writer.append(any(), anyString(), any())).thenAnswer(invocation -> {
            assertThat(active).isTrue();
            return PublishResult.STORED_FOR_RETRY;
        });
        DomainEventPublisher publisher = Mockito.mock(DomainEventPublisher.class);
        CatalogService service = new CatalogService(transactions, publisher,
                Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"), ZoneOffset.UTC),
                writer, new TradeOrderIntegrationEventMapper(), "catalog.orders");

        TradeOrder order = service.place(command());

        assertThat(order.getOrderNo()).isEqualTo("O-1");
        assertThat(committed).isTrue();
        assertThat(active).isFalse();
        ArgumentCaptor<IntegrationEventEnvelope> captor = ArgumentCaptor.forClass(IntegrationEventEnvelope.class);
        verify(writer).append(captor.capture(), eq("catalog.orders"), eq(Instant.parse("2026-12-02T10:00:00Z")));
        IntegrationEventEnvelope event = captor.getValue();
        assertThat(event.eventType()).isEqualTo("catalog.trade-order-placed");
        assertThat(event.schemaVersion()).isEqualTo(1);
        assertThat(event.aggregateType()).isEqualTo("TradeOrder");
        assertThat(event.aggregateId()).isEqualTo("O-1");
        assertThat(event.tenantId()).isEqualTo("tenant-a");
        assertThat(event.payload().path("grossAmountCent").asLong()).isEqualTo(1250L);
        ArgumentCaptor<TradeOrderPlaced> notification = ArgumentCaptor.forClass(TradeOrderPlaced.class);
        verify(publisher).publish(notification.capture());
        assertThat(event.eventId()).isEqualTo(notification.getValue().getEventId().asString());
    }

    /**
     * 发件箱失败时撤销业务事务并阻止成功通知。
     */
    @Test
    void outboxFailureMustAbortBusinessTransactionWithoutPublishingSuccess() {
        AtomicBoolean active = new AtomicBoolean();
        AtomicBoolean rolledBack = new AtomicBoolean();
        TradeSession.Transactions transactions = transactions(active, new AtomicBoolean(), rolledBack);
        ReliableEventWriter writer = Mockito.mock(ReliableEventWriter.class);
        Mockito.when(writer.append(any(), anyString(), any()))
                .thenThrow(new IllegalStateException("outbox failed"));
        DomainEventPublisher publisher = Mockito.mock(DomainEventPublisher.class);
        CatalogService service = new CatalogService(transactions, publisher, Clock.systemUTC(),
                writer, new TradeOrderIntegrationEventMapper(), "catalog.orders");

        assertThatThrownBy(() -> service.place(command()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("outbox failed");
        assertThat(rolledBack).isTrue();
        assertThat(active).isFalse();
        verify(publisher, never()).publish(any(TradeOrderPlaced.class));
    }

}
