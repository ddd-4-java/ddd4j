package io.ddd4j.sample.spring.cqrs.adapter.web.controller;

import io.ddd4j.annotation.BusinessType;
import io.ddd4j.annotation.api.ApiModule;
import io.ddd4j.annotation.api.ApiOperationLog;
import io.ddd4j.core.api.R;
import io.ddd4j.sample.adapter.http.endpoint.CatalogCqrs;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import io.ddd4j.sample.client.vo.GoodsSpuVO;
import io.ddd4j.sample.client.vo.TradeOrderVO;
import io.ddd4j.sample.spring.cqrs.projection.SpringOrderProjection;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import static io.ddd4j.sample.adapter.http.spring.TradeResponses.respond;

/**
 * Spring MVC 商品交易 HTTP 入口，接入示例的命令总线及订单投影。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApiModule(module = "trade", business = "商品交易")
@RestController
@RequestMapping(path = "/orders/catalog", produces = "application/json")
public class CatalogTradeController {
    /**
     * 共用的商品交易用例入口。
     */
    private final CatalogCqrs catalog;
    /**
     * 消费已提交订单的变更通知，并推进该订单的读模型。
     */
    private final SpringOrderProjection projection;

    /**
     * 使用启动配置注入的订单入口。
     *
     * @param catalog    当前宿主的交易端点
     * @param projection 处理本轮待投影事件的订单视图运行器
     */
    public CatalogTradeController(CatalogCqrs catalog, SpringOrderProjection projection) {
        this.projection = projection;
        this.catalog = catalog;
    }

    /**
     * 处理商品创建请求，将商品命令交给共用的商品交易用例。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param input  商品创建数据
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @ApiOperationLog(opt = BusinessType.INSERT, business = "商品建档")
    @PostMapping("/goods/{code}")
    public ResponseEntity<R<GoodsSpuVO>> createGoods(@RequestHeader("X-Tenant-Id") String tenant,
                                                     @PathVariable("code") String code, @RequestBody CreateGoodsSpuCmd input) {
        Reply reply = catalog.createGoods(tenant, code, input);
        return respond(reply, GoodsSpuVO.class);
    }

    /**
     * 按租户及商品编码读取商品和规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @GetMapping("/goods/{code}")
    public ResponseEntity<R<GoodsSpuVO>> goods(@RequestHeader("X-Tenant-Id") String tenant,
                                               @PathVariable("code") String code) {
        Reply reply = catalog.goods(tenant, code);
        return respond(reply, GoodsSpuVO.class);
    }

    /**
     * 执行下单命令，使用路径中的订单号标识新订单。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @param input  下单数据
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @ApiOperationLog(opt = BusinessType.INSERT, business = "下单")
    @PostMapping("/orders/{code}")
    public ResponseEntity<R<TradeOrderVO>> placeOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                      @PathVariable("code") String code, @RequestBody PlaceTradeOrderCmd input) {
        Reply reply = catalog.placeOrder(tenant, code, input);
        return respond(reply, TradeOrderVO.class);
    }

    /**
     * 向订单用例提交实付金额并返回确认结果。
     *
     * @param idempotencyKey 支付请求幂等键
     * @param tenant         请求头提供的租户标识
     * @param orderNo        租户内业务订单号
     * @param body           带人民币分值的支付确认数据
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "支付确认")
    @PostMapping("/orders/{orderNo}/payment")
    public ResponseEntity<R<TradeOrderVO>> confirmPayment(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                          @RequestHeader("X-Tenant-Id") String tenant,
                                                          @PathVariable("orderNo") String orderNo, @RequestBody String body) {
        Reply reply = catalog.confirmPayment(idempotencyKey, tenant, orderNo, body);
        return respond(reply, TradeOrderVO.class);
    }

    /**
     * 提交取消订单命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "取消订单")
    @PostMapping("/orders/{orderNo}/cancel")
    public ResponseEntity<R<TradeOrderVO>> cancelOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                       @PathVariable("orderNo") String orderNo) {
        Reply reply = catalog.cancelOrder(tenant, orderNo);
        return respond(reply, TradeOrderVO.class);
    }

    /**
     * 提交完成履约命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "确认履约")
    @PostMapping("/orders/{orderNo}/fulfill")
    public ResponseEntity<R<TradeOrderVO>> fulfillOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                        @PathVariable("orderNo") String orderNo) {
        Reply reply = catalog.fulfillOrder(tenant, orderNo);
        return respond(reply, TradeOrderVO.class);
    }

    /**
     * 按租户和订单号查询订单投影。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @GetMapping("/orders/{code}")
    public ResponseEntity<R<TradeOrderVO>> order(@RequestHeader("X-Tenant-Id") String tenant,
                                                 @PathVariable("code") String code) {
        Reply reply = catalog.order(tenant, code);
        return respond(reply, TradeOrderVO.class);
    }

    /**
     * 通过读取已提交订单重建订单投影。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @return 携带统一业务响应和原始 HTTP 状态的结果
     */
    @PostMapping("/projections/orders/{code}")
    public ResponseEntity<R<TradeOrderVO>> project(@RequestHeader("X-Tenant-Id") String tenant,
                                                   @PathVariable("code") String code) {
        Reply reply = projection.advance(tenant, code)
                ? catalog.order(tenant, code) : catalog.project(tenant, code);
        return respond(reply, TradeOrderVO.class);
    }
}
