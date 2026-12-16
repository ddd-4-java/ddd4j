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
package io.ddd4j.sample.app.goods;

import com.google.common.collect.ImmutableMap;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.kit.lang.StrKit;
import io.ddd4j.sample.domain.goods.model.GoodsId;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.model.GoodsStatus;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.sample.domain.goods.repository.GoodsSpuRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * 单规格商品应用服务。在调用范围内绑定与交易目录相同的商品聚合，独立演示没有门店报价。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GoodsApplicationService {

    private static final String TENANT = "standalone";
    /**
     * 用于持久化及读取示例商品模型的仓储。
     */
    private final GoodsSpuRepository repository;
    private final String errorSubject;

    /**
     * 创建商品应用服务。
     *
     * @param repository 商品仓储
     */
    public GoodsApplicationService(GoodsSpuRepository repository) {
        this(repository, "goods");
    }

    private GoodsApplicationService(GoodsSpuRepository repository, String errorSubject) {
        this.errorSubject = errorSubject;
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
    }

    /**
     * 为普通商品接口保留原有的 product 错误码。
     *
     * @param repository 独立商品仓储
     * @return 使用商品错误码的应用服务
     */
    public static GoodsApplicationService products(GoodsSpuRepository repository) {
        return new GoodsApplicationService(repository, "product");
    }

    /**
     * 创建商品。
     *
     * @param code  商品编码
     * @param name  商品名称
     * @param price 商品价格
     * @param stock 库存数量
     * @return 创建后的商品
     */
    public GoodsSpu create(String code, String name, BigDecimal price, Integer stock) {
        validateCode(code);
        validateName(name);
        long cents = priceCent(price);
        if (Objects.isNull(stock) || stock < 0) {
            throw new BizRuntimeException(errorSubject + ".stock.invalid", "stock must be >= 0");
        }
        if (repository.exists(new GoodsSpuQuery(TENANT, code))) {
            throw new BizRuntimeException(errorSubject + ".code.duplicate", errorSubject + " code already exists: " + code);
        }
        GoodsSpu draft = GoodsSpu.draft(TENANT, code, name, cents, stock);
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, draft::save);
    }

    /**
     * 更新商品基本信息。
     *
     * @param id    商品标识
     * @param name  商品名称
     * @param price 商品价格
     * @return 更新后的商品
     */
    public GoodsSpu update(GoodsId id, String name, BigDecimal price) {
        GoodsSpu goods = getById(id);
        if (GoodsStatus.of(goods) == GoodsStatus.DELETED) {
            throw new BizRuntimeException(errorSubject + ".deleted", "deleted " + errorSubject + " cannot be updated");
        }
        validateName(name);
        long cents = priceCent(price);
        GoodsSpu changed = goods.rename(name).changePrices(ImmutableMap.of(goods.getSpuCode(), cents));
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, changed::update);
    }

    /**
     * 调整商品状态。
     *
     * @param id     商品标识
     * @param status 商品状态
     * @return 更新后的商品
     */
    public GoodsSpu changeStatus(GoodsId id, GoodsStatus status) {
        Objects.requireNonNull(status, "status must not be null");
        GoodsSpu goods = getById(id);
        if (GoodsStatus.of(goods) == GoodsStatus.DELETED) {
            throw new BizRuntimeException(errorSubject + ".deleted", "deleted " + errorSubject + " cannot change status");
        }
        GoodsSpu changed = goods.changeStatus(status);
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, changed::update);
    }

    /**
     * 软删除商品。
     *
     * @param id 商品标识
     */
    public void delete(GoodsId id) {
        GoodsSpu goods = getById(id);
        if (GoodsStatus.of(goods) != GoodsStatus.DELETED) {
            repository.delete(goods);
        }
    }

    /**
     * 按标识读取商品。
     *
     * @param id 商品标识
     * @return 商品
     */
    public GoodsSpu getById(GoodsId id) {
        return repository.findById(id.value())
                .orElseThrow(() -> new BizRuntimeException(errorSubject + ".not.found", errorSubject + " not found: " + id));
    }

    /**
     * 按编码读取商品。
     *
     * @param code 商品编码
     * @return 商品
     */
    public GoodsSpu getByCode(String code) {
        try {
            return repository.findByCode(code);
        } catch (NoSuchElementException missing) {
            throw new BizRuntimeException(errorSubject + ".not.found", "goods code not found: " + code);
        }
    }

    /**
     * 按查询条件分页读取商品。
     *
     * @param query 商品查询条件
     * @return 商品分页结果
     */
    public Page<GoodsSpu> pageQuery(GoodsSpuQuery query) {
        Objects.requireNonNull(query, "query must not be null");
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, query::page);
    }

    /**
     * 按查询条件列出商品。
     *
     * @param query 商品查询条件
     * @return 商品列表
     */
    public List<GoodsSpu> listQuery(GoodsSpuQuery query) {
        Objects.requireNonNull(query, "query must not be null");
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, query::list);
    }

    /**
     * 按查询条件统计商品。
     *
     * @param query 商品查询条件
     * @return 商品数量
     */
    public long countQuery(GoodsSpuQuery query) {
        Objects.requireNonNull(query, "query must not be null");
        return RepositoryRegistry.withRepository(GoodsSpu.class, repository, query::count);
    }

    /**
     * 检查商品编码是否满足创建或查询规则。
     *
     * @param code 待检查的商品属性
     */
    private void validateCode(String code) {
        if (Objects.isNull(code) || StrKit.isBlank(code)) {
            throw new BizRuntimeException(errorSubject + ".code.invalid", "code must not be blank");
        }
    }

    /**
     * 检查商品名称是否满足写入规则。
     *
     * @param name 待检查的商品属性
     */
    private void validateName(String name) {
        if (Objects.isNull(name) || StrKit.isBlank(name)) {
            throw new BizRuntimeException(errorSubject + ".name.invalid", "name must not be blank");
        }
    }

    /**
     * 交易商品以分计价，不允许静默取整。
     *
     * @param price 请求提供的元金额
     * @return 非负整数分
     */
    private long priceCent(BigDecimal price) {
        if (Objects.isNull(price) || price.signum() < 0) {
            throw new BizRuntimeException(errorSubject + ".price.invalid", "price must be >= 0");
        }
        try {
            return price.movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            throw new BizRuntimeException(errorSubject + ".price.invalid", "price must be representable in cents");
        }
    }
}
