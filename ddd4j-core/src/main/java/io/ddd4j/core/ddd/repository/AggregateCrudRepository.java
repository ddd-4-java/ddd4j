package io.ddd4j.core.ddd.repository;

import java.util.Collections;
import java.util.stream.Collectors;
import com.google.common.collect.ImmutableList;
import io.ddd4j.core.ddd.model.AggregateRoot;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * 关系型聚合仓储的日常 CRUD。写入结果保留领域类型及生成的标识。事务由业务宿主管理。
 *
 * @param <M>  业务聚合类型
 * @param <ID> 主键类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface AggregateCrudRepository<M extends AggregateRoot<?>, ID extends Serializable> extends Repository<M, ID> {

    /**
     * 登记模型、持久化类型及可选的默认查询。充血查询通过
     * {@link RepositoryRegistry#repositoryForQuery(Class)} 查找当前仓储。
     * 绑定具体事务或租户的实例只在宿主的仓储作用域内可见。
     */
    void registerToRegistry();

    /**
     * 解析仓储负责的聚合类型。
     *
     * @return 仓储负责的聚合类型
     */
    Class<M> resolveModelClass();

    /**
     * 在当前调用内使用本仓储，退出时恢复外层模型与查询的绑定。
     *
     * @param action 同步领域操作
     * @param <T>    返回类型
     * @return 操作结果
     */
    default <T> T withRepository(Supplier<T> action) {
        return RepositoryRegistry.withRepository(resolveModelClass(), this, action);
    }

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
     * 仅实现单条新增的仓储按输入顺序保存。提供原生批处理的适配器覆盖本方法。
     *
     * @param aggregates 待新增的聚合
     * @return 顺序对应的保存结果
     */
    @Override
    default List<M> saveBatch(Collection<M> aggregates) {
        return ImmutableList.copyOf(aggregates).stream().map(this::save).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 单条更新实现的批量入口。未命中的行返回 null，计数时跳过。
     *
     * @param aggregates 待更新的聚合
     * @return 实际命中的数量
     */
    @Override
    default int updateBatchById(Collection<M> aggregates) {
        return (int) ImmutableList.copyOf(aggregates).stream().map(this::updateById).filter(Objects::nonNull).count();
    }

    /**
     * 按单条保存或更新的主键规则处理，适配器可以直接委托底层批处理。
     *
     * @param aggregates 待保存或更新的聚合
     * @return 实际写入的数量
     */
    @Override
    default int insertOrUpdateBatch(Collection<M> aggregates) {
        return (int) ImmutableList.copyOf(aggregates).stream().map(this::saveOrUpdate).filter(Objects::nonNull).count();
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
