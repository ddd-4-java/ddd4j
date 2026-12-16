package io.ddd4j.sample.infrastructure.mybatis;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.data.mybatis.config.Ddd4jMybatisConfigurer;
import io.ddd4j.sample.domain.trade.repository.TradeSession;
import io.ddd4j.sample.infrastructure.CatalogDatabase;
import io.ddd4j.sample.infrastructure.mybatis.mapper.GoodsSkuMapper;
import io.ddd4j.sample.infrastructure.mybatis.mapper.GoodsSpuMapper;
import io.ddd4j.sample.infrastructure.mybatis.mapper.TradeOrderItemMapper;
import io.ddd4j.sample.infrastructure.mybatis.mapper.TradeOrderMapper;
import io.ddd4j.sample.infrastructure.mybatis.repository.impl.MybatisGoodsSpuRepositoryImpl;
import io.ddd4j.sample.infrastructure.mybatis.repository.impl.MybatisTradeOrderRepositoryImpl;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.util.Objects;
import java.util.function.Function;

/**
 * MyBatis 每笔交易只创建一个非自动提交的会话。发生异常时关闭未提交会话并恢复租户。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MybatisTradeSession implements CatalogDatabase.Adapter {
    /**
     * 普通主表 CRUD 与条件查询共同使用的租户参数。
     */
    public static final String TENANT = "<bind name='scopeTenant' value='@io.ddd4j.sample.infrastructure.mybatis.MybatisTradeSession@tenant()'/>";

    /**
     * 动态 SQL 从当前事务绑定租户，锁定语句直接作用于物理表。
     *
     * @return 本次事务对应的租户编号
     */
    public static String tenant() {
        return Objects.requireNonNull(ThreadContext.get(ContextConstants.TENANT_ID)).toString();
    }

    @Override
    public TradeSession.Transactions transactions(DataSource source) {
        Configuration config = new Configuration();
        config.setEnvironment(new Environment("catalog", new JdbcTransactionFactory(), source));
        config.setMapUnderscoreToCamelCase(true);
        config.addInterceptor(new Ddd4jMybatisConfigurer().build());
        config.addMapper(GoodsSpuMapper.class);
        config.addMapper(GoodsSkuMapper.class);
        config.addMapper(TradeOrderMapper.class);
        config.addMapper(TradeOrderItemMapper.class);
        SqlSessionFactory factory = new SqlSessionFactoryBuilder().build(config);
        return new TradeSession.Transactions() {
            @Override
            public <T> T execute(String tenant, Function<TradeSession, T> work) {
                return CatalogDatabase.execute(tenant, () -> {
                    try (SqlSession session = factory.openSession(false)) {
                        T result = CatalogDatabase.inSession(
                                new MybatisGoodsSpuRepositoryImpl(session.getMapper(GoodsSpuMapper.class),
                                        session.getMapper(GoodsSkuMapper.class), tenant),
                                new MybatisTradeOrderRepositoryImpl(session.getMapper(TradeOrderMapper.class),
                                        session.getMapper(TradeOrderItemMapper.class), tenant), work);
                        session.commit();
                        return result;
                    }
                });
            }
        };
    }
}
