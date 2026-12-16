package io.ddd4j.sample.adapter.http.jaxrs;

import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.response.Reply;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * Jakarta REST 框架共用的商品建档、下单与查询入口。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public abstract class CatalogResource {
    /**
     * 负责执行商品交易用例的 HTTP 端口。
     */
    private final CatalogEndpoints api;

    /**
     * 绑定商品交易 HTTP 路由。
     *
     * @param api 商品交易入口
     */
    protected CatalogResource(CatalogEndpoints api) {
        this.api = api;
    }

    /**
     * 统一保留交易入口的状态码与响应正文，避免对 JSON 字符串再次编码。
     *
     * @param reply 交易入口返回的响应
     * @return 宿主原生的 HTTP 响应
     */
    protected static Response respond(Reply reply) {
        return Response.status(reply.getStatus()).type(MediaType.APPLICATION_JSON)
                .entity(reply.getBody()).build();
    }

    /**
     * 由持有此入口的宿主负责关闭。
     */
    protected void closeCatalog() {
        api.close();
    }

    /**
     * 执行当前框架的请求鉴权。
     *
     * @param method 待鉴权的业务操作
     */
    protected void authorize(String method) {
    }

    /**
     * 创建商品和初始规格。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 业务操作响应
     */
    @POST
    @Path("/goods/{code}")
    public Response createGoods(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("code") String code, String body) {
        authorize("POST");
        return respond(api.createGoods(tenant, code, body));
    }

    /**
     * 查询指定商品。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 业务操作响应
     */
    @GET
    @Path("/goods/{code}")
    public Response goods(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("code") String code) {
        authorize("GET");
        return respond(api.goods(tenant, code));
    }

    /**
     * 创建交易订单。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @param body   请求 JSON 正文
     * @return 业务操作响应
     */
    @POST
    @Path("/orders/{code}")
    public Response placeOrder(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("code") String code, String body) {
        authorize("POST");
        return respond(api.placeOrder(tenant, code, body));
    }

    /**
     * 确认订单支付。
     *
     * @param idempotencyKey 支付请求幂等键
     * @param tenant         租户编号
     * @param orderNo        租户内订单编号
     * @param body           请求 JSON 正文
     * @return 业务操作响应
     */
    @POST
    @Path("/orders/{orderNo}/payment")
    public Response confirmPayment(@HeaderParam("Idempotency-Key") String idempotencyKey,
                                   @HeaderParam("X-Tenant-Id") String tenant,
                                   @PathParam("orderNo") String orderNo, String body) {
        authorize("POST");
        return respond(api.confirmPayment(idempotencyKey, tenant, orderNo, body));
    }

    /**
     * 取消指定订单。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 业务操作响应
     */
    @POST
    @Path("/orders/{orderNo}/cancel")
    public Response cancelOrder(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("orderNo") String orderNo) {
        authorize("CANCEL");
        return respond(api.cancelOrder(tenant, orderNo));
    }

    /**
     * 完成指定订单的履约。
     *
     * @param tenant  租户编号
     * @param orderNo 租户内订单编号
     * @return 业务操作响应
     */
    @POST
    @Path("/orders/{orderNo}/fulfill")
    public Response fulfillOrder(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("orderNo") String orderNo) {
        authorize("POST");
        return respond(api.fulfillOrder(tenant, orderNo));
    }

    /**
     * 查询指定订单。
     *
     * @param tenant 租户编号
     * @param code   租户内业务编号
     * @return 业务操作响应
     */
    @GET
    @Path("/orders/{code}")
    public Response order(@HeaderParam("X-Tenant-Id") String tenant, @PathParam("code") String code) {
        authorize("GET");
        return respond(api.order(tenant, code));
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
    @GET
    @Path("/goods")
    public Response pageGoods(@HeaderParam("X-Tenant-Id") String tenant,
                              @QueryParam("name") String name,
                              @QueryParam("page") String page,
                              @QueryParam("size") String size) {
        authorize("GET");
        return respond(api.pageGoods(tenant, name, page, size));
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
    @GET
    @Path("/orders")
    public Response pageOrders(@HeaderParam("X-Tenant-Id") String tenant,
                               @QueryParam("state") String state,
                               @QueryParam("page") String page,
                               @QueryParam("size") String size) {
        authorize("GET");
        return respond(api.pageOrders(tenant, state, page, size));
    }

    /**
     * 按商品编码列表加载商品及规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param body   商品编码数组
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @POST
    @Path("/goods/query/batch")
    public Response batchGoods(@HeaderParam("X-Tenant-Id") String tenant,
                               String body) {
        authorize("GET");
        return respond(api.batchGoods(tenant, body));
    }

    /**
     * 修改商品名称。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   含新名称的商品变更请求
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @PUT
    @Path("/goods/{code}")
    public Response rename(@HeaderParam("X-Tenant-Id") String tenant,
                           @PathParam("code") String code,
                           String body) {
        authorize("PUT");
        return respond(api.rename(tenant, code, body));
    }

    /**
     * 调整商品的上下架状态。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   商品上下架请求
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @PUT
    @Path("/goods/{code}/sale")
    public Response changeSale(@HeaderParam("X-Tenant-Id") String tenant,
                               @PathParam("code") String code,
                               String body) {
        authorize("PUT");
        return respond(api.changeSale(tenant, code, body));
    }

    /**
     * 向商品批量添加规格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   新增规格列表
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @POST
    @Path("/goods/{code}/skus")
    public Response addSkus(@HeaderParam("X-Tenant-Id") String tenant,
                            @PathParam("code") String code,
                            String body) {
        authorize("POST");
        return respond(api.addSkus(tenant, code, body));
    }

    /**
     * 批量修改同一商品的规格价格。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @param body   规格编码与新价格的映射
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @PUT
    @Path("/goods/{code}/skus/prices")
    public Response changePrices(@HeaderParam("X-Tenant-Id") String tenant,
                                 @PathParam("code") String code,
                                 String body) {
        authorize("PUT");
        return respond(api.changePrices(tenant, code, body));
    }

    /**
     * 移除商品中的指定规格。
     *
     * @param tenant  请求头提供的租户标识
     * @param code    租户内商品编码
     * @param skuCode 待移除的规格编码
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @DELETE
    @Path("/goods/{code}/skus/{skuCode}")
    public Response removeSku(@HeaderParam("X-Tenant-Id") String tenant,
                              @PathParam("code") String code,
                              @PathParam("skuCode") String skuCode) {
        authorize("DELETE");
        return respond(api.removeSku(tenant, code, skuCode));
    }

    /**
     * 按商品编码逻辑删除商品。
     *
     * @param tenant 请求头提供的租户标识
     * @param code   租户内商品编码
     * @return 保留业务状态码和 JSON 正文的响应
     */
    @DELETE
    @Path("/goods/{code}")
    public Response deleteGoods(@HeaderParam("X-Tenant-Id") String tenant,
                                @PathParam("code") String code) {
        authorize("DELETE");
        return respond(api.deleteGoods(tenant, code));
    }
}
