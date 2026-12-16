package io.ddd4j.sample.infrastructure.mybatisplus;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import io.ddd4j.data.mybatisplus.config.Ddd4jMybatisConfigurer;
import io.ddd4j.data.mybatisplus.plugins.handler.AuditMetaObjectHandler;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.GoodsSkuMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.GoodsSpuMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.TradeOrderItemMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.mapper.TradeOrderMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.repository.impl.MybatisPlusGoodsSpuRepositoryImpl;
import io.ddd4j.sample.infrastructure.mybatisplus.repository.impl.MybatisPlusTradeOrderRepositoryImpl;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.util.function.Function;

/**
 * MyBatis-Plus 每笔交易只创建一个非自动提交的会话。发生异常时关闭未提交会话并恢复租户。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisPlusTradeSession implements CatalogDatabase.Adapter {
    @Override
    public TradeSession.Transactions transactions(DataSource source) {
        MybatisConfiguration config = new MybatisConfiguration();
        config.setEnvironment(new Environment("catalog", new JdbcTransactionFactory(), source));
        config.setMapUnderscoreToCamelCase(true);
        config.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());
        GlobalConfigUtils.getGlobalConfig(config).setMetaObjectHandler(new AuditMetaObjectHandler());
        config.addMapper(GoodsSpuMapper.class);
        config.addMapper(GoodsSkuMapper.class);
        config.addMapper(TradeOrderMapper.class);
        config.addMapper(TradeOrderItemMapper.class);
        SqlSessionFactory factory = new MybatisSqlSessionFactoryBuilder().build(config);
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return CatalogDatabase.execute(tenant, () -> {
                    try (SqlSession session = factory.openSession(false)) {
                        T result = CatalogDatabase.inSession(
                                new MybatisPlusGoodsSpuRepositoryImpl(session.getMapper(GoodsSpuMapper.class),
                                        session.getMapper(GoodsSkuMapper.class), tenant),
                                new MybatisPlusTradeOrderRepositoryImpl(session.getMapper(TradeOrderMapper.class),
                                        session.getMapper(TradeOrderItemMapper.class), tenant), work);
                        session.commit();
                        return result;
                    }
                });
            }
        };
    }
}
