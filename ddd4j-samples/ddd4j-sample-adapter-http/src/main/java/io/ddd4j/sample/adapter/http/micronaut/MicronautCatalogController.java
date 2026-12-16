package io.ddd4j.sample.adapter.http.micronaut;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.response.Reply;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.*;

import java.util.Objects;

/**
 * 各 Micronaut 宿主共用的商品交易请求与响应映射。路由前缀和访问控制归宿主。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class MicronautCatalogController {
    /**
     * 共用的商品交易用例入口。
     */
    private final CatalogEndpoints catalog;

    /**
     * 注入已由宿主装配的交易入口。
     *
     * @param catalog 商品与订单操作
     */
    protected MicronautCatalogController(CatalogEndpoints catalog) {
        this.catalog = catalog;
    }

    /**
     * 统一保留交易入口的状态码与响应正文，避免对 JSON 字符串再次编码。
     *
     * @param reply 交易入口返回的响应
     * @return 宿主原生的 HTTP 响应
     */
    protected static HttpResponse<String> respond(Reply reply) {
        return HttpResponse.<String>status(HttpStatus.valueOf(reply.getStatus()))
                .contentType(MediaType.APPLICATION_JSON_TYPE).body(reply.getBody());
    }

    /**
     * 处理商品创建请求，将商品命令交给共用的商品交易用例。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param input  商品创建数据
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Post("/goods/{code}")
    public HttpResponse<String> createGoods(@Header("X-Tenant-Id") String tenant,
                                            @PathVariable("code") String code, @Body String input) {
        return respond(catalog.createGoods(tenant, code, input));
    }

    /**
     * 按租户及商品编码读取商品和规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Get("/goods/{code}")
    public HttpResponse<String> goods(@Header("X-Tenant-Id") String tenant,
                                      @PathVariable("code") String code) {
        return respond(catalog.goods(tenant, code));
    }

    /**
     * 执行下单命令，使用路径中的订单号标识新订单。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @param input  下单数据
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Post("/orders/{code}")
    public HttpResponse<String> placeOrder(@Header("X-Tenant-Id") String tenant,
                                           @PathVariable("code") String code, @Body String input) {
        return respond(catalog.placeOrder(tenant, code, input));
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
    @Post("/orders/{orderNo}/payment")
    public HttpResponse<String> confirmPayment(@Nullable @Header("Idempotency-Key") String idempotencyKey,
                                               @Header("X-Tenant-Id") String tenant,
                                               @PathVariable("orderNo") String orderNo, @Nullable @Body String body) {
        return respond(catalog.confirmPayment(idempotencyKey, tenant, orderNo, Objects.toString(body, "{}")));
    }

    /**
     * 提交取消订单命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Post("/orders/{orderNo}/cancel")
    public HttpResponse<String> cancel(@Header("X-Tenant-Id") String tenant, @PathVariable("orderNo") String orderNo) {
        return respond(catalog.cancelOrder(tenant, orderNo));
    }

    /**
     * 提交完成履约命令。
     *
     * @param tenant  请求头提供的租户标识
     * @param orderNo 租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Post("/orders/{orderNo}/fulfill")
    public HttpResponse<String> fulfillOrder(@Header("X-Tenant-Id") String tenant, @PathVariable("orderNo") String orderNo) {
        return respond(catalog.fulfillOrder(tenant, orderNo));
    }

    /**
     * 按租户和订单号查询订单。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内业务订单号
     * @return 包含业务状态码和 JSON 正文的 HTTP 响应
     */
    @Get("/orders/{code}")
    public HttpResponse<String> order(@Header("X-Tenant-Id") String tenant,
                                      @PathVariable("code") String code) {
        return respond(catalog.order(tenant, code));
    }

    /**
     * 按名称筛选当前租户的商品并分页。
     *
     * @param tenant 请求头提供的租户标识
     * @param name   商品名称
     * @param page   页码，从一开始
     * @param size   每页记录数
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Get("/goods")
    public HttpResponse<String> pageGoods(@Header("X-Tenant-Id") String tenant,
                                          @Nullable @QueryValue("name") String name,
                                          @Nullable @QueryValue("page") String page,
                                          @Nullable @QueryValue("size") String size) {
        return respond(catalog.pageGoods(tenant, name, page, size));
    }

    /**
     * 按交易状态筛选当前租户的订单并分页。
     *
     * @param tenant 请求头提供的租户标识
     * @param state  订单状态
     * @param page   页码，从一开始
     * @param size   每页记录数
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Get("/orders")
    public HttpResponse<String> pageOrders(@Header("X-Tenant-Id") String tenant,
                                           @Nullable @QueryValue("state") String state,
                                           @Nullable @QueryValue("page") String page,
                                           @Nullable @QueryValue("size") String size) {
        return respond(catalog.pageOrders(tenant, state, page, size));
    }

    /**
     * 按商品编码列表加载商品及规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param body   商品编码数组
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Post("/goods/query/batch")
    public HttpResponse<String> batchGoods(@Header("X-Tenant-Id") String tenant,
                                           @Body String body) {
        return respond(catalog.batchGoods(tenant, body));
    }

    /**
     * 修改商品名称。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   含新名称的商品变更请求
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Put("/goods/{code}")
    public HttpResponse<String> rename(@Header("X-Tenant-Id") String tenant,
                                       @PathVariable("code") String code,
                                       @Body String body) {
        return respond(catalog.rename(tenant, code, body));
    }

    /**
     * 调整商品的上下架状态。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   商品上下架请求
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Put("/goods/{code}/sale")
    public HttpResponse<String> changeSale(@Header("X-Tenant-Id") String tenant,
                                           @PathVariable("code") String code,
                                           @Body String body) {
        return respond(catalog.changeSale(tenant, code, body));
    }

    /**
     * 向商品批量添加规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   新增规格列表
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Post("/goods/{code}/skus")
    public HttpResponse<String> addSkus(@Header("X-Tenant-Id") String tenant,
                                        @PathVariable("code") String code,
                                        @Body String body) {
        return respond(catalog.addSkus(tenant, code, body));
    }

    /**
     * 批量修改同一商品的规格价格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   规格编码与新价格的映射
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Put("/goods/{code}/skus/prices")
    public HttpResponse<String> changePrices(@Header("X-Tenant-Id") String tenant,
                                             @PathVariable("code") String code,
                                             @Body String body) {
        return respond(catalog.changePrices(tenant, code, body));
    }

    /**
     * 移除商品中的指定规格。
     *
     * @param tenant  请求头提供的租户标识
     * @param code    租户内商品编码
     * @param skuCode 待移除的规格编码
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Delete("/goods/{code}/skus/{skuCode}")
    public HttpResponse<String> removeSku(@Header("X-Tenant-Id") String tenant,
                                          @PathVariable("code") String code,
                                          @PathVariable("skuCode") String skuCode) {
        return respond(catalog.removeSku(tenant, code, skuCode));
    }

    /**
     * 按商品编码逻辑删除商品。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @Delete("/goods/{code}")
    public HttpResponse<String> deleteGoods(@Header("X-Tenant-Id") String tenant,
                                            @PathVariable("code") String code) {
        return respond(catalog.deleteGoods(tenant, code));
    }
}
