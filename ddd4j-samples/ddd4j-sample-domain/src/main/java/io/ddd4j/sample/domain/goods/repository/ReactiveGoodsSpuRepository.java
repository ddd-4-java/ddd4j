package io.ddd4j.sample.domain.goods.repository;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.sample.domain.goods.model.GoodsSkuOffer;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 当前租户的响应式商品仓储，调用方不持有数据库连接或持久化对象。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ReactiveGoodsSpuRepository {
    /**
     * 同一事务内新增商品及其明细。
     *
     * @param model 待保存的聚合
     * @return 包含数据库主键的完整聚合
     */
    Mono<GoodsSpu> save(GoodsSpu model);

    /**
     * 在当前租户范围内应用声明的查询条件。
     *
     * @param query 商品筛选和排序条件
     * @return 匹配的商品和规格
     */
    Flux<GoodsSpu> findList(Query<GoodsSpu> query);

    /**
     * 读取当前租户可售报价并持有共享锁。
     *
     * @param shopId  下单门店编号
     * @param skuCode 门店内的规格编码
     * @return 可售报价，不可售时为空发布者
     */
    Mono<GoodsSkuOffer> findOffer(long shopId, String skuCode);

    /**
     * 按业务编号装入商品及规格。
     *
     * @param code 租户内的业务编码
     * @return 当前租户的商品及规格
     */
    Mono<GoodsSpu> findByCode(String code);

    /**
     * 锁定租户内商品并读取完整规格，锁在当前业务事务结束时释放。
     *
     * @param spuCode 商品编码
     * @return 待维护的商品聚合
     */
    Mono<GoodsSpu> lockByCode(String spuCode);

    /**
     * 同步聚合的可编辑属性和规格差异，保留已有规格主键与历史成交快照。
     *
     * @param model 同一事务内锁定后修改的商品
     * @return 重新加载后包含最新审计信息的商品
     */
    Mono<GoodsSpu> replace(GoodsSpu model);

    /**
     * 在当前租户内逻辑删除商品及其全部有效规格。
     *
     * @param model 已锁定的商品
     * @return 当前连接上的删除操作
     */
    Mono<Void> deleteGoods(GoodsSpu model);

    /**
     * 在当前事务内分页读取聚合，按本页主键批量恢复必需明细。
     *
     * @param query 租户、筛选、排序及分页条件
     * @return 包含本页明细和总数的分页结果
     */
    Mono<Page<GoodsSpu>> page(Query<GoodsSpu> query);
}
