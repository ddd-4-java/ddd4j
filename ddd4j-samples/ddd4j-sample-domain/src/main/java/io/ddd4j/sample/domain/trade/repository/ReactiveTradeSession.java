package io.ddd4j.sample.domain.trade.repository;

import io.ddd4j.sample.domain.goods.repository.ReactiveGoodsSpuRepository;

import reactor.core.publisher.Mono;

import java.util.function.BiFunction;

/**
 * 一次响应式交易的资源边界。两个仓储共享当前租户和事务，只在回调返回的发布者中使用。
 * 成功提交后才能发出结果，失败或事务中取消时回滚并释放资源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ReactiveTradeSession {
    /**
     * 在订阅时执行商品与订单操作。
     *
     * @param <T>    回调的结果类型
     * @param tenant 当前交易的租户编号
     * @param work   使用本次交易仓储的操作
     * @return 事务完成后才发出结果的发布者
     */
    <T> Mono<T> execute(String tenant,
                        BiFunction<ReactiveGoodsSpuRepository, ReactiveTradeOrderRepository, Mono<T>> work);
}
