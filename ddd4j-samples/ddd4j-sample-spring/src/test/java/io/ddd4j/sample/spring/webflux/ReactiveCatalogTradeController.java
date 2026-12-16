package io.ddd4j.sample.spring.webflux;

import io.ddd4j.annotation.api.RawResponse;
import io.ddd4j.sample.adapter.http.endpoint.ReactiveCatalogApi;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring WebFlux 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class ReactiveCatalogTradeController {
    /**
     * 共用的商品交易 HTTP 操作。
     */
    private final ReactiveCatalogApi api;

    /**
     * 绑定宿主提供的交易入口，不在请求线程创建连接或主动订阅。
     *
     * @param api 由 Spring 管理的交易端点
     */
    public ReactiveCatalogTradeController(ReactiveCatalogApi api) {
        this.api = api;
    }

    /**
     * 沿用上游的订阅和取消信号，将业务结果映射为 HTTP 响应。
     *
     * @param operation 待订阅后执行的交易操作
     * @return 一次订阅对应一次业务调用的响应
     */
    private static Mono<ResponseEntity<JsonNode>> respond(Mono<Reply> operation) {
        return operation.map(reply -> ResponseEntity.status(reply.getStatus()).body(JsonMapper.shared().readTree(reply.getBody())));
    }

    /**
     * 处理商品创建请求，将商品命令交给共用的商品交易用例。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   商品创建数据
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @PostMapping("/goods/{code}")
    public Mono<ResponseEntity<JsonNode>> createGoods(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code, @RequestBody CreateGoodsSpuCmd body) {
        return respond(api.createGoods(tenant, code, body));
    }

    /**
     * 按租户及商品编码读取商品和规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @GetMapping("/goods/{code}")
    public Mono<ResponseEntity<JsonNode>> goods(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code) {
        return respond(api.goods(tenant, code));
    }

    /**
     * 执行下单命令，使用路径中的订单号标识新订单。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @param body   下单数据
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @PostMapping("/orders/{code}")
    public Mono<ResponseEntity<JsonNode>> placeOrder(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code, @RequestBody PlaceTradeOrderCmd body) {
        return respond(api.placeOrder(tenant, code, body));
    }

    /**
     * 向订单用例提交实付金额并返回确认结果。
     *
     * @param idempotencyKey 支付请求幂等键
     * @param tenant         请求头提供的租户标识
     * @param orderNo        租户内业务订单号
     * @param body           带人民币分值的支付确认数据
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @PostMapping("/orders/{orderNo}/payment")
    public Mono<ResponseEntity<JsonNode>> confirmPayment(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                         @RequestHeader("X-Tenant-Id") String tenant,
                                                         @PathVariable("orderNo") String orderNo, @RequestBody JsonNode body) {
        return respond(api.confirmPayment(idempotencyKey, tenant, orderNo, body.toString()));
    }

    /**
     * 提交取消订单命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @PostMapping("/orders/{orderNo}/cancel")
    public Mono<ResponseEntity<JsonNode>> cancelOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                      @PathVariable("orderNo") String orderNo) {
        return respond(api.cancelOrder(tenant, orderNo));
    }

    /**
     * 提交完成履约命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @PostMapping("/orders/{orderNo}/fulfill")
    public Mono<ResponseEntity<JsonNode>> fulfillOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                       @PathVariable("orderNo") String orderNo) {
        return respond(api.fulfillOrder(tenant, orderNo));
    }

    /**
     * 按租户和订单号查询订单。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @RawResponse
    @GetMapping("/orders/{code}")
    public Mono<ResponseEntity<JsonNode>> order(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code) {
        return respond(api.order(tenant, code));
    }
}
