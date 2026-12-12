package io.ddd4j.data.mybatis.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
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

@Testcontainers(disabledWithoutDocker = true)
class WorkorderQueryContractTest {
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("workorder/query-contract.sql");

    @Test
    void emptyConfigRepositoryAndPagedTechnicianAppointments() {
        var configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment("work", new JdbcTransactionFactory(),
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())));
        configuration.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());
        configuration.addMapper(ConfigMapper.class);
        configuration.addMapper(TechnicianMapper.class);
        var tenants = new Ddd4jTenantContext();
        try (var session = new SqlSessionFactoryBuilder().build(configuration).openSession(false); var current = tenants.open("a")) {
            var configs = new Configurations();
            configs.setBaseMapper(session.getMapper(ConfigMapper.class));
            var technicians = new Technicians();
            technicians.setBaseMapper(session.getMapper(TechnicianMapper.class));

            var q = new ConfigQuery();
            q.setConfigCode("dispatch");
            var config = q.first();
            assertThat(config.id()).isEqualTo(3L);
            config.setConfigValue("changed");
            config.update();
            assertThat(q.first().getConfigValue()).isEqualTo("changed");
            try (var other = tenants.open("b")) {
                assertThat(q.first().getConfigValue()).isEqualTo("foreign");
            }
            q.setConfigCode("retired");
            assertThat(q.first()).isNull();

            var pageQuery = new TechnicianQuery();
            pageQuery.setShopId(8L);
            pageQuery.setSize(2);
            pageQuery.setCurrent(2);
            pageQuery.orderByAsc(Technician::getId);
            var plainPage = pageQuery.page();
            assertThat(plainPage.getTotal()).isEqualTo(4);
            assertThat(plainPage.getRecords()).extracting(Technician::getId).containsExactly(4L, 6L);
            assertThat(technicians.fillCalls).isZero();
            assertThat(technicians.appointmentReads).isZero();

            pageQuery.fills("appointment");
            var page = pageQuery.page();
            assertThat(page.getRecords()).extracting(Technician::getAppointment).containsExactly("four", "six");
            assertThat(technicians.fillCalls).isOne();
            assertThat(technicians.appointmentReads).isOne();
            assertThat(technicians.appointmentKeys).containsExactly(44L, 66L);
            session.rollback();
            q.setConfigCode("dispatch");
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
    static final class TechnicianQuery extends Query<Technician> { private Long shopId; }

    @Getter @Setter

    static class ConfigRow {
        private Long id;
        private String configCode;
        private String configValue;
        private Integer deleted;
    }

    @Getter @Setter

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

        @Select("""
                <script>
                SELECT id,title FROM work_appointment WHERE id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
                </script>
                """)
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
            if (query.fill("appointment") && !rows.isEmpty()) {
                appointmentReads++;
                appointmentKeys = rows.stream().map(Technician::getAppointmentId).distinct().toList();
                Map<Long, Appointment> byId = getBaseMapper().appointments(appointmentKeys).stream()
                        .collect(Collectors.toMap(Appointment::getId, Function.identity()));
                rows.forEach(row -> row.setAppointment(byId.get(row.getAppointmentId()).getTitle()));
            }
        }
    }
}
