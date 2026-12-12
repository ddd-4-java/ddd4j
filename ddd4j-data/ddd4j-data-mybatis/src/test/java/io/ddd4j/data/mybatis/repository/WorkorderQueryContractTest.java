package io.ddd4j.data.mybatis.repository;

import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import io.ddd4j.kit.lang.MappingKit;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.data.mybatis.config.Ddd4jMybatisConfigurer;
import io.ddd4j.data.mybatis.context.Ddd4jTenantContext;
import io.ddd4j.data.mybatis.repository.impl.BaseRepositoryImpl;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class WorkorderQueryContractTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("workorder/query-contract.sql");

    @Test
    void emptyConfigRepositoryAndPagedTechnicianAppointments() {
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment("work", new JdbcTransactionFactory(),
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())));
        configuration.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());
        configuration.addMapper(ConfigMapper.class);
        configuration.addMapper(TechnicianMapper.class);
        Ddd4jTenantContext tenants = new Ddd4jTenantContext();
        try (org.apache.ibatis.session.SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(false); val current = tenants.open("a")) {
            Configurations configs = new Configurations();
            assertThatThrownBy(() -> RepositoryRegistry.repository(Config.class)).isInstanceOf(BizRuntimeException.class);
            assertThatThrownBy(() -> RepositoryRegistry.repositoryForQuery(ConfigQuery.class))
                    .isInstanceOf(BizRuntimeException.class);
            configs.setBaseMapper(session.getMapper(ConfigMapper.class));
            Technicians technicians = new Technicians();
            technicians.setBaseMapper(session.getMapper(TechnicianMapper.class));

            assertThat(MappingKit.<String, Class<?>>get("MODEL_NAME", "config")).isEqualTo(Config.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", Config.class)).isEqualTo(ConfigQuery.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_QUERY", ConfigQuery.class)).isEqualTo(Config.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", Config.class)).isEqualTo(ConfigRow.class);
            assertThat(MappingKit.<Class<?>, Class<?>>get("MODEL_PO", ConfigRow.class)).isEqualTo(Config.class);
            assertThat(RepositoryRegistry.repository(Config.class)).isSameAs(configs);
            assertThat(RepositoryRegistry.repositoryForQuery(ConfigQuery.class)).isSameAs(configs);
            ConfigQuery q = new ConfigQuery();
            q.setConfigCode("dispatch");
            val config = q.first();
            assertThat(config.id()).isEqualTo(3L);
            config.setConfigValue("changed");
            config.update();
            assertThat(q.first().getConfigValue()).isEqualTo("changed");
            try (val other = tenants.open("b")) {
                assertThat(q.first().getConfigValue()).isEqualTo("foreign");
            }
            q.setConfigCode("retired");
            assertThat(q.first()).isNull();

            TechnicianQuery newest = new TechnicianQuery();
            newest.setShopId(8L);
            assertThat(newest.first().id()).isEqualTo(6L);
            assertThat(newest.hasOrderBy()).isFalse();
            assertThat(newest.orderBy("appointment_id_asc").first().id()).isEqualTo(1L);
            newest.orderBy("appointmentId_desc");
            newest.setOrs(ImmutableMap.of("id", 1L, "appointmentIdIn", ImmutableList.of(22L, 33L, 55L, 77L)));
            assertThat(newest.page().getTotal()).isEqualTo(2);
            assertThat(newest.list()).extracting(Technician::getId).containsExactly(3L, 1L);
            assertThat(new ConfigQuery().keyword("configCode,configValue", "changed").first().id()).isEqualTo(3L);

            TechnicianQuery pageQuery = new TechnicianQuery();
            pageQuery.setShopId(8L);
            pageQuery.setSize(2);
            pageQuery.setCurrent(2);
            pageQuery.orderByAsc(Technician::getId);
            val plainPage = pageQuery.page();
            assertThat(plainPage.getTotal()).isEqualTo(4);
            assertThat(plainPage.getRecords()).extracting(Technician::getId).containsExactly(4L, 6L);
            assertThat(technicians.fillCalls).isZero();
            assertThat(technicians.appointmentReads).isZero();

            pageQuery.fills("appointment");
            val page = pageQuery.page();
            assertThat(page.getRecords()).extracting(Technician::getAppointment).containsExactly("four", "six");
            assertThat(technicians.fillCalls).isOne();
            assertThat(technicians.appointmentReads).isOne();
            assertThat(technicians.appointmentKeys).containsExactly(44L, 66L);

            TechnicianQuery requested = new TechnicianQuery();
            requested.setIncludeAppointments(true);
            requested.setShopId(8L);
            assertThat(requested.first().getAppointment()).isEqualTo("six");
            requested.setShopId(99L);
            assertThat(requested.list()).isEmpty();
            assertThat(technicians.appointmentReads).isEqualTo(2);

            TechnicianQuery totals = new TechnicianQuery();
            totals.size(1).fills("appointment").in(Technician::getShopId, ImmutableList.of(7L, 8L))
                    .selectAs(Technician::getShopId, "shopId")
                    .selectCount("quantity").selectCount(Technician::getAppointmentId, "assigned")
                    .selectSum(Technician::getAppointmentId, "total")
                    .groupBy(Technician::getShopId).orderByAsc(Technician::getShopId);
            val groups = totals.maps();
            assertThat(groups).hasSize(2);
            assertThat(groups.get(1)).containsEntry("shopId", 8L).containsEntry("quantity", 4L)
                    .containsEntry("assigned", 4L);
            assertThat(((Number) groups.get(1).get("total")).longValue()).isEqualTo(154L);
            assertThat(technicians.fillCalls).isEqualTo(2);
            TechnicianQuery summary = new TechnicianQuery();
            summary.setShopId(8L);
            assertThat(summary.selectCount("quantity").map()).containsEntry("quantity", 4L);
            TechnicianQuery noRows = new TechnicianQuery();
            noRows.setShopId(99L);
            assertThat(noRows.selectSum(Technician::getAppointmentId, "total").map()).containsEntry("total", null);

            // 只提交变更字段，按编码筛选后仍可读到原编码，其他租户不受影响。
            q.setConfigCode("dispatch");
            Config patch = new Config();
            patch.setConfigValue("patched");
            assertThat(patch.update(q)).isTrue();
            assertThat(q.first().getConfigValue()).isEqualTo("patched");
            try (val other = tenants.open("b")) {
                assertThat(q.first().getConfigValue()).isEqualTo("foreign");
            }
            session.rollback();
            assertThat(q.first().getConfigValue()).isEqualTo("initial");
        } finally {
            RepositoryRegistry.unregister(Config.class);
            RepositoryRegistry.unregister(Technician.class);
            RepositoryRegistry.unregisterQuery(ConfigQuery.class);
            RepositoryRegistry.unregisterQuery(TechnicianQuery.class);
        }
    }

    @Getter @Setter
    static class Config extends AggregateRoot<Long> {
        private Long id;
        private String configCode;
        private String configValue;
        @Override public Long id() { return id; }
    }

    @Getter @Setter
    static class Technician extends AggregateRoot<Long> {
        private Long id;
        private Long shopId;
        private Long appointmentId;
        private transient String appointment;
        @Override public Long id() { return id; }
    }

    @Getter @Setter
    static final class ConfigQuery extends Query<Config> { private String configCode; }

    @Getter @Setter
    static final class TechnicianQuery extends Query<Technician> {
        private Long shopId;
        private boolean includeAppointments;

        @Override
        public boolean shouldFill() {
            return includeAppointments || super.shouldFill();
        }
    }

    @Getter @Setter

    static class ConfigRow {
        private Long id;
        private String configCode;
        private String configValue;
        private Integer deleted;
    }

    @Getter @Setter

    @OrderBy("appointment_id_desc")
    static class TechnicianRow {
        private Long id;
        private Long shopId;
        private Long appointmentId;
        private Integer deleted;
    }

    @Getter @Setter
    static class Appointment {
        private Long id;
        private String title;
    }

    interface ConfigMapper extends MybatisCrudMapper<ConfigRow> {
        @Override @Select("SELECT * FROM work_config WHERE deleted=0")
        List<ConfigRow> selectList();
        @Override @Select("SELECT * FROM work_config WHERE id=#{id} AND deleted=0")
        ConfigRow selectById(java.io.Serializable id);
        @Override @Update("UPDATE work_config SET config_value=#{configValue} WHERE id=#{id} AND deleted=0")
        int updateById(ConfigRow row);
    }

    interface TechnicianMapper extends MybatisCrudMapper<TechnicianRow> {
        @Override @Select("SELECT * FROM work_technician WHERE deleted=0")
        List<TechnicianRow> selectList();

        @Select("<script>\nSELECT id,title FROM work_appointment WHERE id IN\n<foreach collection=\"ids\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>\n</script>\n")
        List<Appointment> appointments(@Param("ids") List<Long> ids);
    }

    static final class Configurations extends BaseRepositoryImpl<ConfigMapper, Config, ConfigRow, ConfigQuery, Long> {
    }

    static final class Technicians extends BaseRepositoryImpl<TechnicianMapper, Technician, TechnicianRow, TechnicianQuery, Long> {
        int fillCalls;
        int appointmentReads;
        List<Long> appointmentKeys;

        @Override
        public void fill(Query<Technician> query, List<Technician> rows) {
            fillCalls++;
            if ((query.fill("appointment") || query instanceof TechnicianQuery && ((TechnicianQuery) query).isIncludeAppointments())
                    && !rows.isEmpty()) {
                appointmentReads++;
                appointmentKeys = rows.stream().map(Technician::getAppointmentId).distinct().collect(Collectors.toList());
                Map<Long, Appointment> byId = getBaseMapper().appointments(appointmentKeys).stream()
                        .collect(Collectors.toMap(Appointment::getId, Function.identity()));
                rows.forEach(row -> row.setAppointment(byId.get(row.getAppointmentId()).getTitle()));
            }
        }
    }
}
