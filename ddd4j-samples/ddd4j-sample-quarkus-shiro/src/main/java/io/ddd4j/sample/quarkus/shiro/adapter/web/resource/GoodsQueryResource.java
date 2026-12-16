/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.sample.quarkus.shiro.adapter.web.resource;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.api.R;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.adapter.http.goods.GoodsResponse;
import io.ddd4j.sample.app.goods.GoodsApplicationService;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;

import javax.enterprise.context.ApplicationScoped;
import javax.inject.Inject;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.MediaType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 商品充血查询逻辑（由 GoodsResource 暴露 HTTP 读侧路由）。
 *
 * <p>接收查询参数并构造 {@link GoodsSpuQuery}，调用充血查询方法。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@ApplicationScoped
@Produces(MediaType.APPLICATION_JSON)
@io.quarkus.arc.properties.IfBuildProperty(name = "sample.goods.standalone", stringValue = "true")
public class GoodsQueryResource {

    /**
     * 处理商品创建、维护和查询操作的应用服务。
     */
    private final GoodsApplicationService applicationService;

    /**
     * 创建商品查询资源。
     *
     * @param applicationService 商品应用服务
     */
    @Inject
    public GoodsQueryResource(GoodsApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    /**
     * 充血分页查询。
     *
     * @param current  当前页码
     * @param size     每页数量
     * @param code     商品编码
     * @param nameLike 名称模糊匹配条件
     * @param status   商品状态
     * @param priceMin 最低价格
     * @param priceMax 最高价格
     * @param orderBys 排序字段
     * @return 商品分页响应
     */
    @GET

    @Path("/page")
    public R<Page<GoodsResponse>> page(
            @QueryParam("current") Long current,
            @QueryParam("size") Long size,
            @QueryParam("code") String code,
            @QueryParam("nameLike") String nameLike,
            @QueryParam("status") String status,
            @QueryParam("priceMin") BigDecimal priceMin,
            @QueryParam("priceMax") BigDecimal priceMax,
            @QueryParam("orderBys") String orderBys) {
        return R.ok(applicationService.pageQuery(buildQuery(current, size, code, nameLike, status, priceMin, priceMax, orderBys))
                .convert(GoodsResponse::from));
    }

    /**
     * 充血列表查询。
     *
     * @param code     商品编码
     * @param nameLike 名称模糊匹配条件
     * @param status   商品状态
     * @param priceMin 最低价格
     * @param priceMax 最高价格
     * @param orderBys 排序字段
     * @return 商品列表响应
     */
    @GET
    @Path("/list")
    public R<List<GoodsResponse>> list(
            @QueryParam("code") String code,
            @QueryParam("nameLike") String nameLike,
            @QueryParam("status") String status,
            @QueryParam("priceMin") BigDecimal priceMin,
            @QueryParam("priceMax") BigDecimal priceMax,
            @QueryParam("orderBys") String orderBys) {
        return R.ok(applicationService.listQuery(buildQuery(1L, 0L, code, nameLike, status, priceMin, priceMax, orderBys))
                .stream().map(GoodsResponse::from).collect(Collectors.toList()));
    }

    /**
     * 充血计数。
     *
     * @param code     商品编码
     * @param nameLike 名称模糊匹配条件
     * @param status   商品状态
     * @param priceMin 最低价格
     * @param priceMax 最高价格
     * @return 商品数量响应
     */
    @GET
    @Path("/count")
    public R<Long> count(
            @QueryParam("code") String code,
            @QueryParam("nameLike") String nameLike,
            @QueryParam("status") String status,
            @QueryParam("priceMin") BigDecimal priceMin,
            @QueryParam("priceMax") BigDecimal priceMax) {
        return R.ok(applicationService.countQuery(buildQuery(1L, 0L, code, nameLike, status, priceMin, priceMax, null)));
    }

    /**
     * 将分页和筛选请求属性绑定到领域商品查询。
     *
     * @param current  请求页码
     * @param size     每页最多返回的商品记录数
     * @param code     请求传入的商品编码
     * @param nameLike 商品名称模糊匹配条件
     * @param status   商品状态条件文本
     * @param priceMin 请求价格区间的最小值
     * @param priceMax 请求价格区间的最大值
     * @param orderBys 请求给出的排序表达式
     * @return 可由仓储执行的商品查询
     */
    private GoodsSpuQuery buildQuery(Long current, Long size, String code, String nameLike, String status,
                                     BigDecimal priceMin, BigDecimal priceMax, String orderBys) {
        GoodsSpuQuery query = new GoodsSpuQuery();
        if (Objects.nonNull(current)) {
            query.setCurrent(current);
        }
        if (Objects.nonNull(size)) {
            query.setSize(size);
        }
        query.setSpuCode(code);
        query.setNameLike(nameLike);
        query.setStatus(parseStatus(status));
        query.setPriceMin(priceMin);
        query.setPriceMax(priceMax);
        query.setOrderBys(orderBys);
        return query;
    }

    /**
     * 把提供的查询状态转换为商品状态枚举，空白值不限制状态。
     *
     * @param status 商品状态条件文本
     * @return 解析到的商品状态，没有值时为空
     */
    private GoodsStatus parseStatus(String status) {
        if (StrKit.isBlank(status)) {
            return null;
        }
        return GoodsStatus.valueOf(status.toUpperCase());
    }
}
