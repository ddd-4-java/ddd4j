package io.ddd4j.core.ddd.repository;

import io.ddd4j.core.ddd.model.AggregateRoot;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 关系型聚合仓储的日常 CRUD。写入结果保留领域类型及生成的标识。事务由业务宿主管理。
 *
 * @param <M> 业务聚合类型
 * @param <ID> 主键类型
 */
public interface AggregateCrudRepository<M extends AggregateRoot<?>, ID extends Serializable> extends Repository<M, ID> {

    /**
     * 按主键获取可见聚合，未命中返回 null。
     *
     * @param id 主键
     * @return 可见的聚合，未命中时为空
     */
    default M getById(ID id) {
        return getOptById(id).orElse(null);
    }

    /**
     * 按主键获取可见聚合，未命中返回空。
     *
     * @param id 主键
     * @return 可见聚合的 Optional
     */
    default Optional<M> getOptById(ID id) {
        return findById(id);
    }

    /**
     * 获取当前仓储可见的聚合。
     *
     * @return 当前租户可见的聚合
     */
    default List<M> list() {
        return findAll();
    }

    /**
     * 按主键集合获取可见聚合。
     *
     * @param ids 待处理的主键集合
     * @return 指定主键中可见的聚合
     */
    default List<M> listByIds(Collection<ID> ids) {
        return findByIds(ids);
    }

    /**
     * 沿用具体仓储的主键生成策略，返回保存后的聚合。
     *
     * @param aggregate 待持久化的聚合
     * @return 持久化后的聚合
     */
    default M saveOrUpdate(M aggregate) {
        return insertOrUpdate(aggregate);
    }

    /**
     * 保存或更新一批聚合，返回实际处理数。
     *
     * @param aggregates 待处理的聚合集合
     * @return 实际处理的聚合数量
     */
    default int saveOrUpdateBatch(Collection<M> aggregates) {
        return insertOrUpdateBatch(aggregates);
    }

    /**
     * 删除当前作用域内的可见聚合；只有实际命中才返回 true。
     *
     * @param id 主键
     * @return 命中并删除时为 true
     */
    boolean removeById(ID id);

    /**
     * 批量删除可见聚合，只要命中一条即返回 true；精确计数可用 deleteByIds。
     *
     * @param ids 待处理的主键集合
     * @return 至少删除一条记录时为 true
     */
    default boolean removeByIds(Collection<ID> ids) {
        return deleteByIds(ids) > 0;
    }
}
