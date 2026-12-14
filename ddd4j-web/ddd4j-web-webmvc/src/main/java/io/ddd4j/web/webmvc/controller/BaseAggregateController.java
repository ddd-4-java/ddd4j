/*
 * Copyright 2017-2026 the original author redacted-legacy-family.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.web.webmvc.controller;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.api.R;
import io.ddd4j.core.ddd.model.AggregateRoot;
import org.springframework.web.bind.annotation.*;

import java.io.Serializable;

/**
 * P1-5: 聚合根 CRUD Controller 模板
 * <p>
 * 业务项目的聚合根 Controller 应继承此类，类型参数：
 * </p>
 * <ul>
 *   <li>{@code M}：聚合根领域模型（{@link AggregateRoot} 子类）</li>
 *   <li>{@code Q}：查询参数对象</li>
 *   <li>{@code ID}：主键类型</li>
 * </ul>
 * <p>
 * 标准路由：
 * <pre>
 *   GET    /                  - 分页列表
 *   GET    /{id}              - 详情
 *   POST   /                  - 新增
 *   PUT    /{id}              - 修改
 *   DELETE /{id}              - 删除
 *   POST   /{id}:disable      - 禁用（业务行为）
 *   POST   /{id}:enable       - 启用（业务行为）
 * </pre>
 *
 * @param <M>  聚合根模型
 * @param <Q>  查询参数
 * @param <ID> 主键
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public abstract class BaseAggregateController<M extends AggregateRoot<?>, Q, ID extends Serializable> {

    /**
     * 分页查询
     *
     * @param query    查询条件
     * @param pageSize 每页数量
     * @param pageNum  页码
     * @return 分页查询响应
     */
    @GetMapping
    public R<Page<M>> page(@RequestParam(defaultValue = "1") int pageNum,
                           @RequestParam(defaultValue = "20") int pageSize,
                           Q query) {
        return R.ok(listPage(pageNum, pageSize, query));
    }

    /**
     * 详情
     *
     * @param id 聚合根标识
     * @return 聚合根详情响应
     */
    @GetMapping("/{id}")
    public R<M> getById(@PathVariable ID id) {
        return R.ok(detail(id));
    }

    /**
     * 新增
     *
     * @param model 聚合根模型
     * @return 创建后的聚合根响应
     */
    @PostMapping
    public R<M> create(@RequestBody M model) {
        return R.ok(save(model));
    }

    /**
     * 修改
     *
     * @param model 聚合根模型
     * @param id    聚合根标识
     * @return 更新后的聚合根响应
     */
    @PutMapping("/{id}")
    public R<M> update(@PathVariable("id") ID id, @RequestBody M model) {
        return R.ok(modify(id, model));
    }

    /**
     * 删除
     *
     * @param id 聚合根标识
     * @return 删除操作响应
     */
    @DeleteMapping("/{id}")
    public R<Void> delete(@PathVariable("id") ID id) {
        remove(id);
        return R.ok();
    }

    /**
     * 业务行为：禁用（聚合根业务行为）
     *
     * @param id 聚合根标识
     * @return 禁用后的聚合根响应
     */
    @PostMapping("/{id}:disable")
    public R<M> disable(@PathVariable("id") ID id) {
        return R.ok(doDisable(id));
    }

    /**
     * 业务行为：启用
     *
     * @param id 聚合根标识
     * @return 启用后的聚合根响应
     */
    @PostMapping("/{id}:enable")
    public R<M> enable(@PathVariable("id") ID id) {
        return R.ok(doEnable(id));
    }

    // ------- 业务项目实现以下方法 -------

    /**
     * 分页查询聚合根。
     *
     * @param pageNum  页码
     * @param pageSize 每页数量
     * @param query    查询条件
     * @return 聚合根分页结果
     */
    protected abstract Page<M> listPage(int pageNum, int pageSize, Q query);

    /**
     * 查询聚合根详情。
     *
     * @param id 聚合根标识
     * @return 聚合根详情
     */
    protected abstract M detail(ID id);

    /**
     * 保存聚合根。
     *
     * @param model 聚合根名称或模型
     * @return 保存后的聚合根
     */
    protected abstract M save(M model);

    /**
     * 修改聚合根。
     *
     * @param id    聚合根标识
     * @param model 聚合根名称或模型
     * @return 修改后的聚合根
     */
    protected abstract M modify(ID id, M model);

    /**
     * 删除聚合根。
     *
     * @param id 聚合根标识
     */
    protected abstract void remove(ID id);

    /**
     * 禁用聚合根。
     *
     * @param id 聚合根标识
     * @return 禁用后的聚合根
     */
    protected abstract M doDisable(ID id);

    /**
     * 启用聚合根。
     *
     * @param id 聚合根标识
     * @return 启用后的聚合根
     */
    protected abstract M doEnable(ID id);

}
