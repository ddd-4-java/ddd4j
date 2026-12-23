package @@package@@;

import @@package@@.application.ConfigService;
import @@package@@.domain.model.Config;
import @@package@@.domain.query.ConfigQuery;
import @@package@@.infrastructure.ConfigSession;
import @@package@@.infrastructure.entity.ConfigRow;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.data.mybatisplus.context.Ddd4jTenantContext;
import org.apache.ibatis.jdbc.ScriptRunner;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 用真实会话验证当前租户下的配置维护。每个场景使用独立的内存库。
 *
 * @author PartMe.AI
 */
class ConfigContractTest {
    private final JdbcDataSource source = new JdbcDataSource();
    private final Ddd4jTenantContext context = new Ddd4jTenantContext();
    private final SqlCounter reads = new SqlCounter();
    private ConfigSession sessions;

    @BeforeEach
    void createSchema() throws Exception {
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        try (Connection connection = source.getConnection();
             InputStreamReader schema = new InputStreamReader(
                     Objects.requireNonNull(getClass().getResourceAsStream("/config.sql")), StandardCharsets.UTF_8)) {
            ScriptRunner runner = new ScriptRunner(connection);
            runner.setStopOnError(true);
            runner.setLogWriter(null);
            runner.runScript(schema);
        }
        SqlSessionFactory factory = ConfigSession.configure(source);
        factory.getConfiguration().addInterceptor(reads);
        sessions = new ConfigSession(factory);
    }

    private Config create(String tenant, String code, Long parentId) {
        Config config = new Config();
        config.setConfigCode(code);
        config.setParentId(parentId);
        config.changeValue("initial");
        return sessions.execute(tenant, repository -> repository.save(config));
    }

    @Test
    void inheritedCrudAndAudit() throws Exception {
        Config saved = create("a", "dispatch", null);
        assertNotNull(saved.id());
        ConfigRow before = sessions.execute("a", repo -> repo.getBaseMapper().selectById(saved.id()));
        assertEquals("a", before.getTenantId());
        assertNotNull(before.getCreatedTime());
        assertNull(before.getUpdatedTime());
        sessions.execute("a", repo -> ConfigService.changeValue("dispatch", "initial"));
        sessions.execute("a", repo -> {
            assertNull(repo.getBaseMapper().selectById(saved.id()).getUpdatedTime());
            return null;
        });
        sessions.execute("a", repo -> ConfigService.changeValue("dispatch", "changed"));
        sessions.execute("a", repo -> {
            ConfigRow after = repo.getBaseMapper().selectById(saved.id());
            assertEquals(before.getCreatedTime(), after.getCreatedTime());
            assertEquals(before.getCreatedBy(), after.getCreatedBy());
            assertEquals(0L, after.getUpdatedBy());
            assertEquals("a", after.getTenantId());
            assertNotNull(after.getUpdatedTime());
            assertEquals("changed", repo.getById(saved.id()).getConfigValue());
            assertTrue(repo.removeById(saved.id()));
            return null;
        });
        sessions.execute("a", repo -> {
            assertFalse(repo.getOptById(saved.id()).isPresent());
            assertNull(repo.updateById(saved));
            assertThrows(NoSuchElementException.class, () -> ConfigService.changeValue("dispatch", "lost"));
            assertEquals(0L, new ConfigQuery().count());
            return null;
        });
        // 直接核实物理行，防止把物理删除误判为逻辑删除。
        try (Connection connection = source.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT deleted, config_value FROM work_config WHERE tenant_id = ? AND id = ?")) {
            statement.setString(1, "a");
            statement.setLong(2, saved.id());
            try (ResultSet rows = statement.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(1, rows.getInt("deleted"));
                assertEquals("changed", rows.getString("config_value"));
            }
        }
    }

    @Test
    void declaredFilterAndStrictCardinality() {
        create("a", "dispatch", null);
        create("a", "other", null);
        sessions.execute("a", repo -> {
            ConfigQuery query = new ConfigQuery();
            assertThrows(IllegalStateException.class, query::findExactlyOne);
            query.setConfigCode("dispatch");
            assertEquals("dispatch", query.findExactlyOne().orElseThrow(() -> new NoSuchElementException()).getConfigCode());
            query.setConfigCode("absent");
            assertFalse(query.findExactlyOne().isPresent());
            assertThrows(NoSuchElementException.class, () -> ConfigService.changeValue("absent", "x"));
            assertThrows(IllegalArgumentException.class, () -> ConfigService.changeValue(" ", "x"));
            assertEquals(2L, new ConfigQuery().count());
            return null;
        });
    }

    @Test
    void aggregateRejectsBlankValueAndIgnoresRetry() {
        Config config = new Config();
        assertTrue(config.changeValue("active"));
        assertFalse(config.changeValue("active"));
        assertThrows(IllegalArgumentException.class, () -> config.changeValue("  "));
        assertEquals("active", config.getConfigValue());
    }

    @Test
    void scopedRegistryRestoresOuterSession() {
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repository(Config.class));
        sessions.execute("a", outer -> {
            assertSame(outer, RepositoryRegistry.repositoryForQuery(ConfigQuery.class));
            assertThrows(IllegalStateException.class, () -> sessions.execute("b", inner -> {
                assertSame(inner, RepositoryRegistry.repository(Config.class));
                assertSame(inner, RepositoryRegistry.repositoryForQuery(ConfigQuery.class));
                throw new IllegalStateException("abort");
            }));
            assertEquals("a", context.getCurrentTenantId());
            assertSame(outer, RepositoryRegistry.repository(Config.class));
            assertSame(outer, RepositoryRegistry.repositoryForQuery(ConfigQuery.class));
            return null;
        });
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repositoryForQuery(ConfigQuery.class));
        assertThrows(BizRuntimeException.class, () -> RepositoryRegistry.repository(Config.class));
        assertNull(context.getCurrentTenantId());
    }

    @Test
    void rollbackAndTenantIsolation() {
        Config own = create("a", "dispatch", null);
        Config other = create("b", "dispatch", null);
        assertThrows(IllegalArgumentException.class, () -> sessions.execute(" ", repo -> repo.list()));
        assertThrows(IllegalStateException.class, () -> sessions.execute("a", repo -> {
            assertFalse(repo.getOptById(other.id()).isPresent());
            assertNull(repo.updateById(other));
            assertFalse(repo.removeById(other.id()));
            ConfigService.changeValue("dispatch", "pending");
            assertEquals("pending", repo.getById(own.id()).getConfigValue());
            throw new IllegalStateException("abort before commit");
        }));
        assertNull(context.getCurrentTenantId());
        assertEquals("initial", sessions.execute("a", repo -> repo.getById(own.id()).getConfigValue()));
        sessions.execute("a", repo -> ConfigService.changeValue("dispatch", "changed"));
        assertEquals("initial", sessions.execute("b", repo -> repo.getById(other.id()).getConfigValue()));
    }

    @Test
    void fillsOnlyRequestedPageInOneBatch() {
        Config parent = create("a", "group", null);
        create("a", "one", parent.id());
        create("a", "two", parent.id());
        create("a", "three", parent.id());
        sessions.execute("a", repo -> {
            ConfigQuery query = new ConfigQuery();
            query.setParentId(parent.id());
            query.setSize(2);
            query.setCurrent(1);
            query.orderByAsc(Config::getId);
            Page<Config> plain = query.page();
            assertEquals(3L, plain.getTotal());
            assertEquals(2, plain.getRecords().size());
            assertNull(plain.getRecords().get(0).getParentCode());
            assertEquals(0, reads.parentQueries);
            query.fills("parent");
            Page<Config> filled = query.page();
            assertEquals(plain.getTotal(), filled.getTotal());
            assertEquals(2, filled.getRecords().size());
            assertEquals("one", filled.getRecords().get(0).getConfigCode());
            assertEquals("two", filled.getRecords().get(1).getConfigCode());
            for (Config child : filled.getRecords()) {
                assertEquals("group", child.getParentCode());
            }
            assertEquals(1, reads.parentQueries);
            assertEquals(1, reads.parentKeys);
            return null;
        });
    }
}
