package io.ddd4j.sample.adapter.http.endpoint;

import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.ddd4j.core.cqrs.query.QueryBus;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.app.projection.CatalogOrderView;
import io.ddd4j.sample.client.command.ChangeTradeOrderCmd;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;

import java.util.Objects;

/**
 * 写入走框架命令总线。订单查询读取可从四表重建的独立读模型。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogCqrs implements CatalogEndpoints {
    /**
     * 共用的商品交易 HTTP 操作。
     */
    private final CatalogApi api;
    /**
     * CQRS 示例由运行框架装配的命令总线。
     */
    private final CommandBus commands;
    /**
     * 从已提交订单读取数据的投影视图。
     */
    private final CatalogOrderView view;
    /**
     * 处理订单快照查询的总线。
     */
    private final QueryBus projectedQueries;
    /**
     * 绑定框架命令总线和商品交易用例。
     *
     * @param api              商品交易入口
     * @param commands         所用框架的命令总线
     * @param view             本次装配独有的订单投影
     * @param projectedQueries 只读取本投影的查询总线
     */
    public CatalogCqrs(CatalogApi api, CommandBus commands, CatalogOrderView view, QueryBus projectedQueries) {
        this.api = api;
        this.commands = commands;
        this.view = view;
        this.projectedQueries = projectedQueries;
    }

    /**
     * 获取商品交易命令执行器。
     *
     * @param api 商品交易入口
     * @return 命令执行器
     */
    public static CommandExecutor<Command> executor(CatalogApi api) {
        return api.executor();
    }

    @Override
    public void close() {
        api.close();
    }

    /**
     * 将商品创建请求交给商品目录命令处理。
     *
     * <p>此实现调用 <code>api.createGoods(commands, tenant, code, body)</code>。</p>
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 实际返回<code>api.createGoods(commands, tenant, code, body)</code>
     */
    @Override
    public Reply createGoods(String tenant, String code, String body) {
        return api.createGoods(commands, tenant, code, body);
    }

    /**
     * 保留控制器的类型化请求，通过宿主命令总线创建商品。
     *
     * @param tenant  请求所属租户
     * @param code    租户内业务编号
     * @param command 已解析的业务命令
     * @return 包含创建结果的响应
     */
    public Reply createGoods(String tenant, String code, CreateGoodsSpuCmd command) {
        return api.createGoods(commands, tenant, code, command);
    }

    /**
     * 查询指定商品。
     *
     * <p>此实现调用 <code>api.goods(tenant, code)</code>。</p>
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 实际返回<code>api.goods(tenant, code)</code>
     */
    @Override
    public Reply goods(String tenant, String code) {
        return api.goods(tenant, code);
    }

    /**
     * 将下单请求交给交易命令处理。
     *
     * <p>此实现调用 <code>api.placeOrder(commands, tenant, code, body)</code>。</p>
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 实际返回<code>api.placeOrder(commands, tenant, code, body)</code>
     */
    @Override
    public Reply placeOrder(String tenant, String code, String body) {
        return api.placeOrder(commands, tenant, code, body);
    }

    /**
     * 保留控制器的类型化请求，通过宿主命令总线创建订单。
     *
     * @param tenant  请求所属租户
     * @param code    租户内业务编号
     * @param command 已解析的业务命令
     * @return 包含创建结果的响应
     */
    public Reply placeOrder(String tenant, String code, PlaceTradeOrderCmd command) {
        return api.placeOrder(commands, tenant, code, command);
    }

    /**
     * 将支付确认请求交给交易命令处理。
     *
     * <p>此实现调用 <code>api.submitPayment(commands, orderNo, tenant, orderNo, body)</code>。</p>
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @param body    请求 JSON 正文
     * @return 实际返回<code>api.submitPayment(commands, orderNo, tenant, orderNo, body)</code>
     */
    @Override
    public Reply confirmPayment(String tenant, String orderNo, String body) {
        return submitPayment(orderNo, tenant, orderNo, body);
    }

    @Override
    public Reply submitPayment(String key, String tenant, String orderNo, String body) {
        return api.submitPayment(commands, key, tenant, orderNo, body);
    }

    /**
     * 将订单取消请求交给交易命令处理。
     *
     * <p>此实现调用 <code>api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.CANCEL)</code>。</p>
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 实际返回<code>api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.CANCEL)</code>
     */
    @Override
    public Reply cancelOrder(String tenant, String orderNo) {
        return api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.CANCEL);
    }

    /**
     * 将订单履约请求交给交易命令处理。
     *
     * <p>此实现调用 <code>api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.FULFILL)</code>。</p>
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 实际返回<code>api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.FULFILL)</code>
     */
    @Override
    public Reply fulfillOrder(String tenant, String orderNo) {
        return api.changeOrder(commands, tenant, orderNo, ChangeTradeOrderCmd.Action.FULFILL);
    }

    /**
     * 查询指定订单。
     *
     * <p>此实现调用 <code>api.order(tenant, code)</code>。</p>
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 根据执行路径返回<code>api.order(tenant, code)</code>、<code>api.projectedOrder(projectedQueries, tenant, code)</code>
     */
    @Override
    public Reply order(String tenant, String code) {
        if (Objects.isNull(tenant) || Objects.isNull(code)) {
            return api.order(tenant, code);
        }
        return api.projectedOrder(projectedQueries, tenant, code);
    }

    /**
     * 按已提交的订单快照重建读模型。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 业务操作响应
     */
    public Reply project(String tenant, String code) {
        return api.project(view, tenant, code);
    }

    @Override
    public Reply pageGoods(String tenant, String name, String page, String size) {
        return api.pageGoods(tenant, name, page, size);
    }

    @Override
    public Reply pageOrders(String tenant, String state, String page, String size) {
        return api.pageOrders(tenant, state, page, size);
    }

    @Override
    public Reply batchGoods(String tenant, String body) {
        return api.batchGoods(tenant, body);
    }

    @Override
    public Reply rename(String tenant, String code, String body) {
        return api.rename(tenant, code, body);
    }

    @Override
    public Reply changeSale(String tenant, String code, String body) {
        return api.changeSale(tenant, code, body);
    }

    @Override
    public Reply addSkus(String tenant, String code, String body) {
        return api.addSkus(tenant, code, body);
    }

    @Override
    public Reply changePrices(String tenant, String code, String body) {
        return api.changePrices(tenant, code, body);
    }

    @Override
    public Reply removeSku(String tenant, String code, String skuCode) {
        return api.removeSku(tenant, code, skuCode);
    }

    @Override
    public Reply deleteGoods(String tenant, String code) {
        return api.deleteGoods(tenant, code);
    }
}
