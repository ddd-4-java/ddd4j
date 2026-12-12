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
package io.ddd4j.web.webmvc.api;

import lombok.val;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.core.ddd.repository.Repository;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import org.springframework.core.ResolvableType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * Legacy typed CRUD controller backed by the new aggregate repository SPI.
 *
 * @param <M> aggregate root type
 * @param <Q> query type
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @deprecated prefer business-specific aggregate controllers.
 */
@Deprecated
@SuppressWarnings({"unchecked", "rawtypes"})
public class CRUDController<M extends AggregateRoot<?>, Q extends Query<M>> {

    /**
     * 子类显式注入的仓储。按请求解析出的仓储只在当前调用中使用。
     */
    protected Repository<M, Serializable> repository;

    /**
     * 按泛型模型类型查找当前请求或事务绑定的仓储。
     *
     * @return 当前聚合仓储
     */
    private Repository<M, Serializable> getRepository() {
        if (Objects.nonNull(repository)) {
            return repository;
        }
        Class<M> modelClass = (Class<M>) ResolvableType.forClass(CRUDController.class, getClass()).resolveGeneric(0);
        return RepositoryRegistry.repository(Objects.requireNonNull(modelClass, "Missing aggregate type"));
    }

    /**
     * \u5206\u9875\u67e5\u8be2\u805a\u5408\u6839\u3002
     * @param query \u67e5\u8be2\u6761\u4ef6
     * @return \u805a\u5408\u6839\u5206\u9875\u7ed3\u679c
     */
    @PostMapping("/page")
    public Page<M> page(@RequestBody Q query) {
        return query.page();
    }

    /**
     * \u6309\u67e5\u8be2\u53c2\u6570\u5206\u9875\u67e5\u8be2\u805a\u5408\u6839\u3002
     * @param query \u67e5\u8be2\u6761\u4ef6
     * @return \u805a\u5408\u6839\u5206\u9875\u7ed3\u679c
     */
    @GetMapping("/page")
    public Page<M> getPage(Q query) {
        return query.page();
    }

    /**
     * \u67e5\u8be2\u805a\u5408\u6839\u5217\u8868\u3002
     * @param query \u67e5\u8be2\u6761\u4ef6
     * @return \u805a\u5408\u6839\u5217\u8868
     */
    @PostMapping("/list")
    public List<M> list(@RequestBody Q query) {
        return query.list();
    }

    /**
     * \u6309\u67e5\u8be2\u53c2\u6570\u67e5\u8be2\u805a\u5408\u6839\u5217\u8868\u3002
     * @param query \u67e5\u8be2\u6761\u4ef6
     * @return \u805a\u5408\u6839\u5217\u8868
     */
    @GetMapping("/list")
    public List<M> getList(Q query) {
        return query.list();
    }

    /**
     * \u67e5\u8be2\u805a\u5408\u6839\u8be6\u60c5\u3002
     * @param query \u67e5\u8be2\u6761\u4ef6
     * @return \u805a\u5408\u6839\u8be6\u60c5
     */
    @GetMapping("/detail")
    public M detail(Q query) {
        return (M) query.first();
    }

    /**
     * \u67e5\u8be2\u805a\u5408\u6839\u8be6\u60c5\u3002
     * @param id \u805a\u5408\u6839\u6807\u8bc6
     * @return \u805a\u5408\u6839\u8be6\u60c5
     */
    @GetMapping("/detail/{id}")
    public M detail(@PathVariable("id") String id) {
        return getRepository().findById(id).orElse(null);
    }

    /**
     * \u4fdd\u5b58\u805a\u5408\u6839\u3002
     * @param model \u805a\u5408\u6839\u540d\u79f0\u6216\u6a21\u578b
     * @return \u4fdd\u5b58\u540e\u7684\u805a\u5408\u6839
     */
    @PostMapping({"/save", "/create"})
    public M save(@RequestBody M model) {
        return getRepository().save(model);
    }

    /**
     * \u6279\u91cf\u4fdd\u5b58\u805a\u5408\u6839\u3002
     * @param models \u805a\u5408\u6839\u5217\u8868
     */
    @PostMapping("/saveBatch")
    public void saveBatch(@RequestBody List<M> models) {
        if (Objects.isNull(models) || models.isEmpty()) {
            return;
        }
        val current = getRepository();
        if (current instanceof AggregateCrudRepository<?, ?>) {
            current.saveBatch(models);
        } else {
            models.forEach(current::save);
        }
    }

    /**
     * \u66f4\u65b0\u805a\u5408\u6839\u3002
     * @param model \u805a\u5408\u6839\u540d\u79f0\u6216\u6a21\u578b
     */
    @PostMapping({"/update", "/modify"})
    public void update(@RequestBody M model) {
        getRepository().updateById(model);
    }

    /**
     * \u5220\u9664\u805a\u5408\u6839\u3002
     * @param id \u805a\u5408\u6839\u6807\u8bc6
     */
    @PostMapping({"/delete/{id}", "/remove/{id}"})
    public void delete(@PathVariable("id") String id) {
        getRepository().deleteById(id);
    }
}
