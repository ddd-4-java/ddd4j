package io.ddd4j.sample.adapter.http.endpoint;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.core.cqrs.query.QueryBus;
import io.ddd4j.sample.adapter.http.response.CatalogResponse;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.app.ReactiveCatalogService;
import io.ddd4j.sample.app.projection.ProjectedTradeOrderQuery;
import io.ddd4j.sample.app.projection.ReactiveOrderView;
import io.ddd4j.sample.app.projection.TradeOrderSnapshot;
import io.ddd4j.sample.client.command.ChangeTradeOrderCmd;
import io.ddd4j.sample.client.command.ConfirmTradePaymentCmd;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * WebFlux 和 Vert.x 共用的非阻塞交易入口，命令分派返回冷发布者，订阅和取消归 HTTP 宿主。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ReactiveCatalogApi implements ReactiveCatalogEndpoints {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final ReactiveCatalogService service;
    private final CommandBus commands;
    private final ReactiveOrderView view;
    private final QueryBus queries;

    /**
     * 接收已组装的响应式用例。普通模式不创建投影。
     *
     * @param service  交易应用服务
     * @param commands 写入总线
     * @param view     显式重建的视图，普通模式为空
     * @param queries  对应的投影查询总线，普通模式为空
     */
    public ReactiveCatalogApi(ReactiveCatalogService service, CommandBus commands,
                              ReactiveOrderView view, QueryBus queries) {
        this.service = service;
        this.commands = commands;
        this.view = view;
        this.queries = queries;
    }

    /**
     * @return 当前交易服务，宿主切换到 CQRS 模式时沿用原交易边界
     */
    public ReactiveCatalogService service() {
        return service;
    }

    @Override
    public Mono<Reply> createGoods(String tenant, String code, String body) {
        return invoke(201, () -> create(tenant, code, json.readValue(body, CreateGoodsSpuCmd.class)));
    }

    /**
     * Spring 已完成请求体绑定时直接使用命令。
     *
     * @param tenant  当前交易的租户编号
     * @param code    租户内的业务编码
     * @param command 本次请求的交易命令
     * @return 创建商品后的 HTTP 响应
     */
    public Mono<Reply> createGoods(String tenant, String code, CreateGoodsSpuCmd command) {
        return invoke(201, () -> create(tenant, code, command));
    }

    private Mono<?> create(String tenant, String code, CreateGoodsSpuCmd command) {
        if (Objects.isNull(command)) {
            throw new IllegalArgumentException("商品命令不能为空");
        }
        command.setTenantId(tenant);
        command.setSpuCode(code);
        return dispatch(command);
    }

    @Override
    public Mono<Reply> placeOrder(String tenant, String code, String body) {
        return invoke(201, () -> place(tenant, code, json.readValue(body, PlaceTradeOrderCmd.class)));
    }

    /**
     * 使用请求路径的租户和订单编号。
     *
     * @param tenant  当前交易的租户编号
     * @param code    租户内的业务编码
     * @param command 本次请求的交易命令
     * @return 提交订单后的 HTTP 响应
     */
    public Mono<Reply> placeOrder(String tenant, String code, PlaceTradeOrderCmd command) {
        return invoke(201, () -> place(tenant, code, command));
    }

    private Mono<?> place(String tenant, String code, PlaceTradeOrderCmd command) {
        if (Objects.isNull(command)) {
            throw new IllegalArgumentException("下单命令不能为空");
        }
        command.setTenantId(tenant);
        command.setOrderNo(code);
        return dispatch(command);
    }

    @Override
    public Mono<Reply> confirmPayment(String tenant, String number, String body) {
        return submitPayment(number, tenant, number, body);
    }

    @Override
    public Mono<Reply> submitPayment(String key, String tenant, String number, String body) {
        return invoke(200, () -> dispatch(new ConfirmTradePaymentCmd(tenant, number, CatalogResponse.paymentAmount(json, body), key)));
    }

    @Override
    public Mono<Reply> cancelOrder(String tenant, String number) {
        return invoke(200, () -> dispatch(new ChangeTradeOrderCmd(tenant, number, ChangeTradeOrderCmd.Action.CANCEL)));
    }

    @Override
    public Mono<Reply> fulfillOrder(String tenant, String number) {
        return invoke(200, () -> dispatch(new ChangeTradeOrderCmd(tenant, number, ChangeTradeOrderCmd.Action.FULFILL)));
    }

    @Override
    public Mono<Reply> goods(String tenant, String code) {
        return invoke(200, () -> service.goods(tenant, code));
    }

    @Override
    public Mono<Reply> order(String tenant, String code) {
        if (Objects.isNull(view) || Objects.isNull(tenant) || Objects.isNull(code)) {
            return invoke(200, () -> service.order(tenant, code));
        }
        return invoke(200, () -> Mono.fromCallable(() ->
                queries.<TradeOrderSnapshot>ask(new ProjectedTradeOrderQuery(tenant, code))));
    }

    /**
     * 只有显式投影请求才会更新 CQRS 读模型。
     *
     * @param tenant 当前交易的租户编号
     * @param code   租户内的业务编码
     * @return 以已提交数据重建的订单快照响应
     */
    public Mono<Reply> project(String tenant, String code) {
        return invoke(200, () -> view.rebuild(new ProjectedTradeOrderQuery(tenant, code)));
    }

    private Mono<?> dispatch(Command command) {
        return commands.<Mono<?>>execute(command).getData();
    }

    private Mono<Reply> invoke(int status, Callable<Mono<?>> action) {
        return Mono.fromCallable(action).flatMap(result -> result.map(value -> new Reply(status, json.valueToTree(value))))
                .onErrorResume(error -> Mono.just(CatalogResponse.failure(error)));
    }

    @Override
    public Mono<Reply> pageGoods(String tenant, String name, String page, String size) {
        return invoke(200, () -> service.pageGoods(tenant, CatalogResponse.page(name, null, page, size)));
    }

    @Override
    public Mono<Reply> pageOrders(String tenant, String state, String page, String size) {
        return invoke(200, () -> service.pageOrders(tenant, CatalogResponse.page(null, state, page, size)));
    }

    @Override
    public Mono<Reply> batchGoods(String tenant, String body) {
        return invoke(200, () -> service.batchGoods(tenant, CatalogResponse.codes(json, body)));
    }

    @Override
    public Mono<Reply> rename(String tenant, String code, String body) {
        return invoke(200, () -> service.rename(tenant, code, CatalogResponse.update(json, body).getSpuName()));
    }

    @Override
    public Mono<Reply> changeSale(String tenant, String code, String body) {
        return invoke(200, () -> service.changeSale(tenant, code, CatalogResponse.sale(json, body)));
    }

    @Override
    public Mono<Reply> addSkus(String tenant, String code, String body) {
        return invoke(200, () -> service.addSkus(tenant, code, CatalogResponse.update(json, body).getSkus()));
    }

    @Override
    public Mono<Reply> changePrices(String tenant, String code, String body) {
        return invoke(200, () -> service.changePrices(tenant, code, CatalogResponse.update(json, body).getPrices()));
    }

    @Override
    public Mono<Reply> removeSku(String tenant, String code, String skuCode) {
        return invoke(200, () -> service.removeSku(tenant, code, skuCode));
    }

    @Override
    public Mono<Reply> deleteGoods(String tenant, String code) {
        return invoke(200, () -> service.deleteGoods(tenant, code).thenReturn(Boolean.TRUE));
    }
}
