package io.ddd4j.data.panache.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import io.ddd4j.core.ddd.repository.AggregateCrudRepository;
import io.ddd4j.data.jpa.entity.TenantAuditedRow;
import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;

import java.io.Serializable;
import java.util.Optional;

/**
 * Panache 业务聚合和专用存储的类型契约。通用实现由 {@link BaseRepositoryImpl} 提供。
 *
 * @param <M>  聚合或持久化记录模型
 * @param <P>  持久化行
 * @param <Q>  行查询类型
 * @param <ID> 行标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface PanacheAggregateRepository<M extends AggregateRoot<ID>, P extends TenantAuditedRow,
        Q extends Query<M>, ID extends Serializable>
        extends AggregateCrudRepository<M, ID>, DomainObjectMapper<M, P> {

    /**
     * 按主键查找仓储可见的数据对象。
     *
     * @param id 数据对象主键
     * @return 当前租户可见的数据对象
     */
    Optional<P> findDataById(ID id);

    /**
     * 将新数据对象写入当前事务。
     *
     * @param row 待新增的数据对象，租户及初始删除标记由仓储设置
     * @return 已写入的数据对象，主键由实体映射处理
     */
    P insertData(P row);

    /**
     * 更新已存在的数据对象，保留主键、租户和创建审计。
     *
     * @param id  数据对象主键
     * @param row 待写入的数据对象
     * @return 更新后的数据对象，未命中返回空
     */
    Optional<P> updateDataById(ID id, P row);

    /**
     * 按主键删除仓储可见的数据行。
     *
     * @param id 数据对象主键
     * @return 逻辑删除命中的行数
     */
    int deleteDataById(ID id);
}
