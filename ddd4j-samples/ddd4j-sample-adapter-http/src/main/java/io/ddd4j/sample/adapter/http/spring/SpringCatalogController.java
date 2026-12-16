package io.ddd4j.sample.adapter.http.spring;

import io.ddd4j.annotation.BusinessType;
import io.ddd4j.annotation.api.ApiModule;
import io.ddd4j.annotation.api.ApiOperationLog;
import io.ddd4j.core.api.R;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.app.rbac.TradeAction;
import io.ddd4j.sample.app.rbac.TradePermission;
import io.ddd4j.sample.client.command.*;
import io.ddd4j.sample.client.vo.GoodsSpuVO;
import io.ddd4j.sample.client.vo.TradeOrderVO;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.trade.query.TradeOrderQuery;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 普通版和鉴权版共用的交易接口。租户、业务编码和订单号从受控请求位置赋值。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApiModule(module = "trade", business = "商品交易")
public abstract class SpringCatalogController {
    private final CatalogService service;
    private final CatalogCache cache;

    /**
     * 从 XML 根容器取得相同的事务用例和应用缓存。
     *
     * @param service 当前应用的交易服务
     * @param cache   当前应用的商品缓存
     */
    protected SpringCatalogController(CatalogService service, CatalogCache cache) {
        this.service = service;
        this.cache = cache;
    }

    /**
     * 商品及规格同事务建档。
     *
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @param command 路径参数绑定前的业务命令
     * @return 新建商品和规格，HTTP 状态为 201
     */
    @TradePermission(TradeAction.GOODS_CREATE)
    @ApiOperationLog(opt = BusinessType.INSERT, business = "商品建档")
    @PostMapping("/goods/{code}")
    public ResponseEntity<R<GoodsSpuVO>> createGoods(@RequestHeader("X-Tenant-Id") String tenant,
                                                     @PathVariable("code") String code, @RequestBody CreateGoodsSpuCmd command) {
        command.setTenantId(tenant);
        command.setSpuCode(code);
        GoodsSpu result = service.create(command);
        cache.invalidate(tenant, code);
        return ResponseEntity.status(201).body(R.success(TradeResponses.view(result, GoodsSpuVO.class)));
    }

    /**
     * 详情按租户和商品编码缓存。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @return 商品及其规格
     */
    @TradePermission(TradeAction.GOODS_QUERY)
    @GetMapping("/goods/{code}")
    public R<GoodsSpuVO> goods(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code) {
        return R.success(TradeResponses.view(cache.detail(service, tenant, code), GoodsSpuVO.class));
    }

    /**
     * 成交价由事务中的有效报价确定。
     *
     * @param tenant  请求所属租户
     * @param code    订单号
     * @param command 路径参数绑定前的业务命令
     * @return 新建订单及成交明细，HTTP 状态为 201
     */
    @TradePermission(TradeAction.ORDER_CREATE)
    @ApiOperationLog(opt = BusinessType.INSERT, business = "下单")
    @PostMapping("/orders/{code}")
    public ResponseEntity<R<TradeOrderVO>> placeOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                                      @PathVariable("code") String code, @RequestBody PlaceTradeOrderCmd command) {
        command.setTenantId(tenant);
        command.setOrderNo(code);
        return ResponseEntity.status(201).body(R.success(TradeResponses.view(service.place(command), TradeOrderVO.class)));
    }

    /**
     * 同额重试和金额冲突在订单锁内判断。
     *
     * @param key     支付请求幂等键
     * @param tenant  请求所属租户
     * @param orderNo 当前租户的订单号
     * @param body    支付金额输入
     * @return 已确认支付的订单
     */
    @TradePermission(TradeAction.ORDER_PAY)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "支付确认")
    @PostMapping("/orders/{orderNo}/payment")
    public R<TradeOrderVO> confirmPayment(@RequestHeader("Idempotency-Key") String key,
                                          @RequestHeader("X-Tenant-Id") String tenant, @PathVariable("orderNo") String orderNo,
                                          @RequestBody PaymentInput body) {
        if (StrKit.isBlank(key)) {
            throw new IllegalArgumentException("幂等键不能为空");
        }
        ConfirmTradePaymentCmd command = new ConfirmTradePaymentCmd(tenant, orderNo, body.getPaidAmountCent(), key);
        return R.success(TradeResponses.view(service.confirmPayment(command), TradeOrderVO.class));
    }

    /**
     * 取消订单由聚合决定是否允许以及是否需要退款。
     *
     * @param tenant  请求所属租户
     * @param orderNo 当前租户的订单号
     * @return 已取消的订单
     */
    @TradePermission(TradeAction.ORDER_CANCEL)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "取消订单")
    @PostMapping("/orders/{orderNo}/cancel")
    public R<TradeOrderVO> cancelOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                       @PathVariable("orderNo") String orderNo) {
        ChangeTradeOrderCmd command = new ChangeTradeOrderCmd(tenant, orderNo, ChangeTradeOrderCmd.Action.CANCEL);
        return R.success(TradeResponses.view(service.change(command), TradeOrderVO.class));
    }

    /**
     * 确认已支付订单的履约结果。
     *
     * @param tenant  请求所属租户
     * @param orderNo 当前租户的订单号
     * @return 履约后的订单
     */
    @TradePermission(TradeAction.ORDER_FULFILL)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "确认履约")
    @PostMapping("/orders/{orderNo}/fulfill")
    public R<TradeOrderVO> fulfillOrder(@RequestHeader("X-Tenant-Id") String tenant,
                                        @PathVariable("orderNo") String orderNo) {
        ChangeTradeOrderCmd command = new ChangeTradeOrderCmd(tenant, orderNo, ChangeTradeOrderCmd.Action.FULFILL);
        return R.success(TradeResponses.view(service.change(command), TradeOrderVO.class));
    }

    /**
     * 查看下单时的商品与价格快照。
     *
     * @param tenant 请求所属租户
     * @param code   订单号
     * @return 订单及其成交明细
     */
    @TradePermission(TradeAction.ORDER_QUERY)
    @GetMapping("/orders/{code}")
    public R<TradeOrderVO> order(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code) {
        return R.success(TradeResponses.view(service.order(new TradeOrderQuery(tenant, code)), TradeOrderVO.class));
    }
}
