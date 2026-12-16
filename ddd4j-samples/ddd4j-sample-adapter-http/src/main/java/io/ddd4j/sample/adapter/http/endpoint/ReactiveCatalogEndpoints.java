package io.ddd4j.sample.adapter.http.endpoint;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.adapter.http.response.Reply;
import reactor.core.publisher.Mono;

/**
 * 商品交易 HTTP 适配器使用的四个用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface ReactiveCatalogEndpoints {
    /**
     * 创建商品和初始规格。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 业务操作响应
     */
    Mono<Reply> createGoods(String tenant, String code, String body);

    /**
     * 查询指定商品。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 业务操作响应
     */
    Mono<Reply> goods(String tenant, String code);

    /**
     * 创建交易订单。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 业务操作响应
     */
    Mono<Reply> placeOrder(String tenant, String code, String body);

    /**
     * 确认订单支付。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @param body    请求 JSON 正文
     * @return 业务操作响应
     */
    Mono<Reply> confirmPayment(String tenant, String orderNo, String body);

    /**
     * 校验支付请求头，再交给当前入口的命令总线。相同租户、订单与实付金额的重试复用支付结果。
     *
     * @param idempotencyKey 客户端为同一次支付重试提供的非空请求键
     * @param tenant         租户编号
     * @param orderNo        租户内订单编号
     * @param body           含实付金额的请求正文
     * @return 缺少请求键时返回 400，否则返回支付确认结果
     */
    default Mono<Reply> confirmPayment(String idempotencyKey, String tenant, String orderNo, String body) {
        if (StrKit.isBlank(idempotencyKey)) {
            return Mono.just(new Reply(400, JsonNodeFactory.instance.objectNode().put("error", "Idempotency-Key 不能为空")));
        }
        return submitPayment(idempotencyKey, tenant, orderNo, body);
    }

    /**
     * 将校验后的请求键完整传递给订单命令，不依赖线程上下文。
     *
     * @param key     幂等键
     * @param tenant  租户标识
     * @param orderNo 订单号
     * @param body    支付请求
     * @return 首次确认结果或业务冲突
     */
    Mono<Reply> submitPayment(String key, String tenant, String orderNo, String body);

    /**
     * 取消指定订单。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 业务操作响应
     */
    Mono<Reply> cancelOrder(String tenant, String orderNo);

    /**
     * 完成指定订单的履约。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 业务操作响应
     */
    Mono<Reply> fulfillOrder(String tenant, String orderNo);

    /**
     * 查询指定订单。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 业务操作响应
     */
    Mono<Reply> order(String tenant, String code);

    /**
     * 商品条件分页。
     *
     * @param tenant 请求所属租户
     * @param name   商品名称筛选条件
     * @param page   从 1 开始的页号
     * @param size   每页记录数
     * @return 带规格的商品分页结果对应的 HTTP 响应的异步结果
     */
    Mono<Reply> pageGoods(String tenant, String name, String page, String size);

    /**
     * 订单状态分页。
     *
     * @param tenant 请求所属租户
     * @param state  订单状态筛选值
     * @param page   从 1 开始的页号
     * @param size   每页记录数
     * @return 带成交明细的订单分页结果对应的 HTTP 响应的异步结果
     */
    Mono<Reply> pageOrders(String tenant, String state, String page, String size);

    /**
     * 批量查询商品。
     *
     * @param tenant 请求所属租户
     * @param body   请求正文
     * @return 当前租户可见的商品列表对应的 HTTP 响应的异步结果
     */
    Mono<Reply> batchGoods(String tenant, String body);

    /**
     * 修改商品名称。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param body   请求正文
     * @return 改名后的商品对应的 HTTP 响应的异步结果
     */
    Mono<Reply> rename(String tenant, String code, String body);

    /**
     * 上架或下架商品。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param body   请求正文
     * @return 切换销售状态后的商品对应的 HTTP 响应的异步结果
     */
    Mono<Reply> changeSale(String tenant, String code, String body);

    /**
     * 整批新增规格。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param body   请求正文
     * @return 包含新增规格的商品对应的 HTTP 响应的异步结果
     */
    Mono<Reply> addSkus(String tenant, String code, String body);

    /**
     * 调整规格报价。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param body   请求正文
     * @return 整批调整售价后的商品对应的 HTTP 响应的异步结果
     */
    Mono<Reply> changePrices(String tenant, String code, String body);

    /**
     * 移除商品的指定规格。
     *
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @param skuCode 待移除的规格编码
     * @return 移除指定规格后的商品对应的 HTTP 响应的异步结果
     */
    Mono<Reply> removeSku(String tenant, String code, String skuCode);

    /**
     * 商品及规格逻辑删除。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @return 逻辑删除结果对应的 HTTP 响应
     */
    Mono<Reply> deleteGoods(String tenant, String code);
}
