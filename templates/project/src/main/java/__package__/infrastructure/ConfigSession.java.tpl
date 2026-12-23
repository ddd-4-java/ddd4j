package @@package@@.infrastructure;

import @@package@@.infrastructure.mapper.ConfigMapper;
import @@package@@.infrastructure.repository.ConfigRepository;
import @@package@@.infrastructure.repository.impl.ConfigRepositoryImpl;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import io.ddd4j.data.mybatisplus.config.Ddd4jMybatisConfigurer;
import io.ddd4j.data.mybatisplus.context.Ddd4jTenantContext;
import io.ddd4j.data.mybatisplus.plugins.handler.AuditMetaObjectHandler;
import io.ddd4j.kit.lang.StrKit;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.util.function.Function;

/**
 * 独立 Java 宿主的事务入口。每次调用独占一个会话，失败时关闭未提交的会话并恢复外层租户。
 *
 * @author PartMe.AI
 */
@RequiredArgsConstructor
public final class ConfigSession {
    private final SqlSessionFactory factory;

    /**
     * 为租户业务表配置映射、租户过滤与时间填充，应用启动时执行一次。
     *
     * @param source 宿主数据源
     * @return 可跨请求复用的工厂
     */
    public static SqlSessionFactory configure(DataSource source) {
        MybatisConfiguration config = new MybatisConfiguration();
        config.setEnvironment(new Environment("work", new JdbcTransactionFactory(), source));
        config.setMapUnderscoreToCamelCase(true);
        config.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());
        GlobalConfigUtils.getGlobalConfig(config).setMetaObjectHandler(new AuditMetaObjectHandler());
        config.addMapper(ConfigMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(config);
    }

    /**
     * 在租户、仓储和数据库会话均已就绪的作用域中执行业务。
     *
     * @param tenant 经宿主认证的租户标识
     * @param work 同步业务操作
     * @param <T> 业务返回类型
     * @return 提交成功后的业务结果
     * @throws IllegalArgumentException 未提供有效的租户标识
     */
    public <T> T execute(String tenant, Function<ConfigRepository, T> work) {
        if (StrKit.isBlank(tenant)) {
            throw new IllegalArgumentException("缺少租户");
        }
        try (Ddd4jTenantContext.Scope ignored = new Ddd4jTenantContext().open(tenant);
             SqlSession session = factory.openSession(false)) {
            ConfigRepository repository = new ConfigRepositoryImpl(session.getMapper(ConfigMapper.class));
            T result = repository.withRepository(() -> work.apply(repository));
            session.commit();
            return result;
        }
    }
}
