package io.ddd4j.sample.infrastructure.panache;

import io.ddd4j.data.panache.repository.impl.BaseRepositoryImpl;
import io.ddd4j.data.panache.transaction.PanacheTransactions;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.panache.repository.GoodsSpuRows;
import io.ddd4j.sample.infrastructure.panache.repository.TradeOrderRows;
import io.ddd4j.sample.infrastructure.panache.repository.impl.PanacheGoodsSpuRepositoryImpl;
import io.ddd4j.sample.infrastructure.panache.repository.impl.PanacheTradeOrderRepositoryImpl;
import io.quarkus.arc.Arc;

import javax.sql.DataSource;
import java.util.function.Function;

/**
 * 使用 Quarkus 事务管理器完成交易，返回时 JTA 已提交，应用随后发布事件。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PanacheTradeSession implements CatalogDatabase.Adapter {
    @Override
    public TradeSession.Transactions transactions(DataSource source) {
        GoodsSpuRows goods = Arc.container().instance(GoodsSpuRows.class).get();
        TradeOrderRows orders = Arc.container().instance(TradeOrderRows.class).get();
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return CatalogDatabase.execute(tenant, () -> PanacheTransactions.requiringNew(() ->
                        CatalogDatabase.inSession(
                                BaseRepositoryImpl.bind(PanacheGoodsSpuRepositoryImpl.class, goods, tenant),
                                BaseRepositoryImpl.bind(PanacheTradeOrderRepositoryImpl.class, orders, tenant), work)));
            }
        };
    }
}
