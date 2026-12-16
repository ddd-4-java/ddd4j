package io.ddd4j.sample.adapter.http.spring;

import com.google.common.collect.ImmutableList;
import io.ddd4j.annotation.BusinessType;
import io.ddd4j.annotation.api.ApiModule;
import io.ddd4j.annotation.api.ApiOperationLog;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.api.R;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.app.rbac.TradeAction;
import io.ddd4j.sample.app.rbac.TradePermission;
import io.ddd4j.sample.client.command.UpdateGoodsCmd;
import io.ddd4j.sample.client.query.CatalogPageQuery;
import io.ddd4j.sample.client.vo.GoodsSpuVO;
import io.ddd4j.sample.client.vo.TradeOrderVO;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/**
 * 四种 Spring MVC 宿主共用的后台管理操作。分页展示已提交事实，订单快照由 CQRS 单独维护。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@ApiModule(module = "catalog", business = "商品管理")
public class CatalogManagementController {
    private final CatalogService service;
    private final CatalogCache cache;

    /**
     * 按名称筛选商品并批量恢复规格。
     *
     * @param tenant 请求所属租户
     * @param query  分页条件
     * @return 带规格的商品分页结果
     */
    @GetMapping("/goods")
    @TradePermission(TradeAction.GOODS_QUERY)
    public R<Page<GoodsSpuVO>> goods(@RequestHeader("X-Tenant-Id") String tenant, CatalogPageQuery query) {
        return R.success(service.pageGoods(tenant, query).convert(row -> TradeResponses.view(row, GoodsSpuVO.class)));
    }

    /**
     * 按业务编码批量查询，不暴露跨租户主键。
     *
     * @param tenant 请求所属租户
     * @param codes  批量查询的商品编码
     * @return 当前租户可见的商品列表
     */
    @PostMapping("/goods/query/batch")
    @TradePermission(TradeAction.GOODS_QUERY)
    public R<List<GoodsSpuVO>> batch(@RequestHeader("X-Tenant-Id") String tenant, @RequestBody List<String> codes) {
        return R.success(service.batchGoods(tenant, codes).stream()
                .map(row -> TradeResponses.view(row, GoodsSpuVO.class)).collect(ImmutableList.toImmutableList()));
    }

    /**
     * 改名不改业务编码。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param input  商品变更请求
     * @return 改名后的商品
     */
    @PutMapping("/goods/{code}")
    @TradePermission(TradeAction.GOODS_UPDATE)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "商品改名")
    public R<GoodsSpuVO> rename(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code,
                                @RequestBody UpdateGoodsCmd input) {
        return updated(service.rename(tenant, code, input.getSpuName()));
    }

    /**
     * 应用层对上下架和资料修改执行独立的授权。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param input  商品变更请求
     * @return 切换销售状态后的商品
     */
    @PutMapping("/goods/{code}/sale")
    @TradePermission(TradeAction.GOODS_SALE)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "商品上下架")
    public R<GoodsSpuVO> sale(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code,
                              @RequestBody UpdateGoodsCmd input) {
        if (Objects.isNull(input.getOnSale())) {
            throw new IllegalArgumentException("缺少上下架状态");
        }
        return updated(service.changeSale(tenant, code, input.getOnSale()));
    }

    /**
     * 批量增加规格，父键取自锁定的商品。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param input  商品变更请求
     * @return 包含新增规格的商品
     */
    @PostMapping("/goods/{code}/skus")
    @TradePermission(TradeAction.GOODS_UPDATE)
    @ApiOperationLog(opt = BusinessType.INSERT, business = "增加规格")
    public R<GoodsSpuVO> addSkus(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code,
                                 @RequestBody UpdateGoodsCmd input) {
        return updated(service.addSkus(tenant, code, input.getSkus()));
    }

    /**
     * 一个调价命令内的所有分值一起提交。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @param input  商品变更请求
     * @return 调价后的商品及规格
     */
    @PutMapping("/goods/{code}/skus/prices")
    @TradePermission(TradeAction.SKU_PRICE)
    @ApiOperationLog(opt = BusinessType.UPDATE, business = "规格调价")
    public R<GoodsSpuVO> prices(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code,
                                @RequestBody UpdateGoodsCmd input) {
        return updated(service.changePrices(tenant, code, input.getPrices()));
    }

    /**
     * 移除商品下的指定规格。
     *
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @param skuCode 待移除的规格编码
     * @return 移除指定规格后的商品
     */
    @DeleteMapping("/goods/{code}/skus/{skuCode}")
    @TradePermission(TradeAction.GOODS_UPDATE)
    @ApiOperationLog(opt = BusinessType.DELETE, business = "移除规格")
    public R<GoodsSpuVO> removeSku(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code,
                                   @PathVariable("skuCode") String skuCode) {
        return updated(service.removeSku(tenant, code, skuCode));
    }

    /**
     * 删除目录商品，订单历史仍保留。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     * @return 删除成功的空数据响应
     */
    @DeleteMapping("/goods/{code}")
    @TradePermission(TradeAction.GOODS_DELETE)
    @ApiOperationLog(opt = BusinessType.DELETE, business = "逻辑删除商品")
    public R<Void> delete(@RequestHeader("X-Tenant-Id") String tenant, @PathVariable("code") String code) {
        service.deleteGoods(tenant, code);
        cache.invalidate(tenant, code);
        return R.success();
    }

    /**
     * 按状态查询已提交的订单和明细。
     *
     * @param tenant 请求所属租户
     * @param query  分页条件
     * @return 包含成交明细的订单分页结果
     */
    @GetMapping("/orders")
    @TradePermission(TradeAction.ORDER_QUERY)
    public R<Page<TradeOrderVO>> orders(@RequestHeader("X-Tenant-Id") String tenant, CatalogPageQuery query) {
        return R.success(service.pageOrders(tenant, query).convert(row -> TradeResponses.view(row, TradeOrderVO.class)));
    }

    /**
     * 应用服务仅在提交成功后返回新聚合。
     *
     * @param saved 事务提交后用于失效缓存和生成响应的商品聚合
     */
    private R<GoodsSpuVO> updated(GoodsSpu saved) {
        cache.invalidate(saved.getTenantId(), saved.getSpuCode());
        return R.success(TradeResponses.view(saved, GoodsSpuVO.class));
    }
}
