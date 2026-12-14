package io.ddd4j.data.r2dbc.repository;

import io.ddd4j.core.api.Page;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.data.r2dbc.repository.impl.BaseRepositoryImpl;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

import java.io.Serializable;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;

/**
 * R2DBC 业务聚合和专用存储的类型契约。通用实现由 {@link BaseRepositoryImpl} 提供。
 *
 * @param <M>  聚合或持久化记录模型
 * @param <P>  持久化行
 * @param <Q>  行查询类型
 * @param <ID> 行标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface R2dbcAggregateRepository<M extends AggregateRoot<ID>, P,
        Q extends Query<M>, ID extends Serializable>
        extends DomainObjectMapper<M, P> {

    /**
     * 按查询所属模型在订阅时查找仓储，不跨连接缓存实例。
     *
     * @param queryType      业务查询类型
     * @param repositoryType 期望的响应式仓储类型
     * @param <R>            响应式仓储
     * @return 当前订阅的仓储，缺少绑定时发出错误信号
     */
    public static <R extends R2dbcAggregateRepository<?, ?, ?, ?>> Mono<R> repositoryForQuery(
            Class<? extends Query<?>> queryType, Class<R> repositoryType) {
        return Mono.deferContextual(context -> {
            Class<?> model = Query.modelType(queryType);
            if (Objects.nonNull(model)) {
                Object repository = context.getOrDefault(RepositoryRegistry.key(model), null);
                if (repositoryType.isInstance(repository)) {
                    return Mono.just(repositoryType.cast(repository));
                }
            }
            return Mono.error(new BizRuntimeException("Reactive repository not found for query {}", queryType.getName()));
        });
    }

    /**
     * 通过 {@code publisher.contextWrite(repository::withRepository)} 绑定当前订阅。
     *
     * @param context 外层订阅上下文
     * @return 仅当前上游可见的仓储作用域
     */
    Context withRepository(Context context);

    /**
     * 按标识加载当前租户可见的聚合。
     *
     * @param id 聚合标识
     * @return 当前租户可见的聚合，未找到返回空信号
     */
    Mono<M> findById(ID id);

    /**
     * 查询可见聚合，未命中时完成而不发出元素。
     *
     * @param id 主键
     * @return 可见的聚合，未命中时为空
     */
    Mono<M> getById(ID id);

    /**
     * 按调用方事务保存带生成标识的聚合。
     *
     * @param aggregate 待持久化的聚合
     * @return 持久化后的聚合
     */
    Mono<M> saveOrUpdate(M aggregate);

    /**
     * 顺序写入同一事务连接并返回处理数。
     *
     * @param aggregates 待处理的聚合集合
     * @return 实际处理的聚合数量
     */
    Mono<Integer> saveOrUpdateBatch(Collection<M> aggregates);

    /**
     * 按标识集合查询当前租户的可见聚合。
     *
     * @param ids 待处理的主键集合
     * @return 指定主键中可见的聚合
     */
    Flux<M> listByIds(Collection<ID> ids);

    /**
     * 查询当前租户的全部可见聚合。
     *
     * @return 当前租户可见的聚合
     */
    Flux<M> list();

    /**
     * 删除实际命中时发出 true。
     *
     * @param id 主键
     * @return 命中并删除时为 true
     */
    Mono<Boolean> removeById(ID id);

    /**
     * 批量删除中至少一条命中时发出 true。
     *
     * @param ids 待处理的主键集合
     * @return 至少删除一条记录时为 true
     */
    Mono<Boolean> removeByIds(Collection<ID> ids);

    /**
     * 新增聚合。默认由数据库生成主键，业务主键模式要求聚合提供标识。
     *
     * @param aggregate 待保存聚合
     * @return 保存后的聚合
     */
    Mono<M> save(M aggregate);

    /**
     * 根据标识更新已存在的聚合。
     *
     * @param aggregate 待更新聚合
     * @return 更新后的聚合，未命中返回空信号
     */
    Mono<M> updateById(M aggregate);

    /**
     * 按输入顺序批量保存聚合。
     *
     * @param aggregates 待保存聚合
     * @return 按输入顺序返回保存结果
     */
    Flux<M> saveBatch(Collection<M> aggregates);

    /**
     * 对每个聚合按主键更新并累加命中行数。
     *
     * @param aggregates 待更新聚合
     * @return 受影响行数，缺失与其他租户的记录计 0
     */
    Mono<Integer> updateBatchById(Collection<M> aggregates);

    /**
     * 批量读取当前租户可见的聚合并恢复请求顺序。
     *
     * @param ids 数据对象主键集合，重复主键只查询一次
     * @return 按输入顺序返回当前租户可见的聚合
     */
    Flux<M> findByIds(Collection<ID> ids);

    /**
     * 对当前租户可见的记录执行批量逻辑删除。
     *
     * @param ids 数据对象主键集合
     * @return 逻辑删除命中的行数
     */
    Mono<Integer> deleteByIds(Collection<ID> ids);

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象，未命中返回空信号
     */
    Mono<P> findDataById(ID id);

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待新增的数据对象，租户及初始删除标记在订阅时由仓储设置
     * @return 根据生成主键重新读取的数据对象
     */
    Mono<P> insertData(P row);

    /**
     * 按主键更新数据对象的可写业务字段。
     *
     * @param id  数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空信号
     */
    Mono<P> updateDataById(ID id, P row);

    /**
     * 按主键删除记录。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    Mono<Integer> deleteById(ID id);

    /**
     * 按主键删除仓储可见的数据行。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    Mono<Integer> deleteDataById(ID id);

    /**
     * 读取当前查询的首条可见聚合。
     *
     * @param query 业务查询条件
     * @return 首条可见记录，未命中则为空
     */
    Mono<M> findFirst(Query<M> query);

    /**
     * 读取符合业务条件的聚合集合。
     *
     * @param query 业务查询条件
     * @return 当前租户可见的匹配聚合
     */
    Flux<M> findList(Query<M> query);

    /**
     * 统计满足当前查询条件的记录数。
     *
     * @param query 业务查询条件
     * @return 当前租户匹配的行数
     */
    Mono<Long> count(Query<M> query);

    /**
     * 先计数再读取当前页，只在有填充请求时等待业务关联查询。
     *
     * @param query 业务查询及页码
     * @return 填充完成的当前页
     */
    Mono<Page<M>> page(Query<M> query);

    /**
     * 按查询声明的业务别名读取投影结果。
     *
     * @param query 业务筛选及投影
     * @return 在当前连接上读取的投影行，按业务别名返回
     */
    Flux<Map<String, Object>> maps(Query<M> query);

    /**
     * 读取投影查询的首行结果。
     *
     * @param query 业务筛选及投影
     * @return 首条投影结果，未命中时返回空 Map
     */
    Mono<Map<String, Object>> map(Query<M> query);

    /**
     * 在订阅时按业务条件局部更新本租户的活动行。
     *
     * @param aggregate 载有待修改业务值的聚合
     * @param query     至少包含一个筛选条件
     * @return 实际命中至少一行时为 true
     */
    Mono<Boolean> update(M aggregate, Query<M> query);

    /**
     * 登记类型映射，实例仍由当前订阅持有。
     */
    void registerToRegistry();

    /**
     * 获取本仓储的记录类型。
     *
     * @return 模型类型
     */
    Class<M> resolveModelClass();
}
