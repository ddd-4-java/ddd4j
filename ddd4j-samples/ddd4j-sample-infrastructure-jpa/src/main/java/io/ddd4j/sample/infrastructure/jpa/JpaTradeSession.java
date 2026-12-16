package io.ddd4j.sample.infrastructure.jpa;

import io.ddd4j.data.jpa.repository.JpaAggregateRepository;
import io.ddd4j.data.jpa.repository.impl.BaseRepositoryImpl;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.jpa.entity.*;
import io.ddd4j.sample.infrastructure.jpa.repository.impl.*;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.sql.DataSource;

import java.util.function.Function;

/**
 * 资源本地 JPA 入口。每个应用持有自己的工厂，每次业务操作独占一个实体管理器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaTradeSession implements CatalogDatabase.Adapter {
    @Override
    public TradeSession.Transactions transactions(DataSource source) {
        Configuration configuration = new Configuration();
        configuration.getProperties().put(AvailableSettings.DATASOURCE, source);
        configuration.addAnnotatedClass(GoodsSpuEntity.class).addAnnotatedClass(GoodsSkuEntity.class)
                .addAnnotatedClass(TradeOrderEntity.class).addAnnotatedClass(TradeOrderItemEntity.class);
        EntityManagerFactory factory = configuration.buildSessionFactory();
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return CatalogDatabase.execute(tenant, () -> {
                    EntityManager manager = factory.createEntityManager();
                    try {
                        return JpaAggregateRepository.executeIndependent(manager, "订单需要独立的提交边界",
                                () -> CatalogDatabase.inSession(
                                        BaseRepositoryImpl.bind(JpaGoodsSpuRepositoryImpl.class, manager, tenant),
                                        BaseRepositoryImpl.bind(JpaTradeOrderRepositoryImpl.class, manager, tenant), work));
                    } finally {
                        manager.close();
                    }
                });
            }

            @Override
            public void close() {
                factory.close();
            }
        };
    }
}
