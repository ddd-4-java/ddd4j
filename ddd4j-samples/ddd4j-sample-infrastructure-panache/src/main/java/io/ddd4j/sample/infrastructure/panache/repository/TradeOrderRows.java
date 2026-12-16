package io.ddd4j.sample.infrastructure.panache.repository;

import io.ddd4j.sample.infrastructure.panache.entity.TradeOrderEntity;
import io.quarkus.arc.Unremovable;
import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * 为当前事务提供 Panache 行仓储，业务模型仍由聚合仓储管理。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Unremovable
@ApplicationScoped
public class TradeOrderRows implements PanacheRepositoryBase<TradeOrderEntity, Long> {
}
