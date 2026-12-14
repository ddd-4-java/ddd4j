package io.ddd4j.data.mybatisplus.repository;

import lombok.val;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableList;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.EqualsAndHashCode;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.annotation.orm.OrderBy;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.mybatisplus.config.Ddd4jMybatisConfigurer;
import io.ddd4j.data.mybatisplus.context.Ddd4jTenantContext;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;
import io.ddd4j.kit.lang.MappingKit;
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
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.enhance.typehandler.JsonListTypeHandler;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 Plus 配置仓储按编码更新、技师分页补预约及多个列表字段的独立映射。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Testcontainers(disabledWithoutDocker = true)
class WorkorderQueryContractTest {
    /**
     * 运行数据库契约用例的 MySQL 容器。
     */
    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withInitScript("workorder/query-contract.sql");

    /**
     * 创建工单查询使用的 MyBatis-Plus 映射配置。
     *
     * @return 加载工单映射的配置
     */
    private MybatisConfiguration configuration() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.setEnvironment(new Environment("work", new JdbcTransactionFactory(),
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())));
        configuration.addInterceptor(new Ddd4jMybatisConfigurer().tenant("tenant_id", table -> false).build());
        configuration.addMapper(ConfigMapper.class);
        configuration.addMapper(TechnicianMapper.class);
        return configuration;
    }

    /**
     * 增强类型处理器独立映射两个列表字段。
     */
    @Test
    void mapsTwoListFieldsWithTheEnhanceHandler() {
        val configuration = configuration();
        configuration.addMapper(PricesMapper.class);
        Ddd4jTenantContext tenants = new Ddd4jTenantContext();
        try (org.apache.ibatis.session.SqlSession session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession(false);
             val current = tenants.open("a")) {
            val mapper = session.getMapper(PricesMapper.class);
            Prices row = new Prices();
            row.setId(3L);
            row.setProviders(ImmutableList.of(new Provider(16)));
            row.setRegions(ImmutableList.of(new Region("HZ")));
            assertThat(mapper.updateById(row)).isOne();
            val reloaded = mapper.selectById(3L);
            assertThat(reloaded.getProviders()).containsExactly(new Provider(16));
            assertThat(reloaded.getRegions()).containsExactly(new Region("HZ"));
            session.rollback();
        }
    }

    /**
     * 价格配置中的服务提供方，验证列表元素的价格字段映射。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @EqualsAndHashCode
    static final class Provider {
        /**
         * 在 JSON 列表往返中核对的报价。
         */
        private final int price;

        /**
         * 保存需要通过 JSON 列往返的报价。
         *
         * @param price 往返映射的报价
         */
        @JsonCreator
        Provider(@JsonProperty("price") int price) {
            this.price = price;
        }

        /**
         * 读取 JSON 列表中供应方的报价。
         *
         * @return 供序列化往返断言的价格
         */
        @JsonProperty("price")
        public int price() {
            return price;
        }

        /**
         * 展示供应方报价。
         *
         * @return 报价的文本表示
         */
        @Override
        public String toString() {
            return "Provider[price=" + price + "]";
        }
    }

    /**
     * 价格配置中的服务区域，验证城市字段的反序列化。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @EqualsAndHashCode
    static final class Region {
        /**
         * 在 JSON 列表往返中核对的城市。
         */
        private final String city;

        /**
         * 保存需要通过 JSON 列往返的城市。
         *
         * @param city 往返映射的城市名
         */
        @JsonCreator
        Region(@JsonProperty("city") String city) {
            this.city = city;
        }

        /**
         * 读取 JSON 列表中的区域名称。
         *
         * @return 供序列化往返断言的城市
         */
        @JsonProperty("city")
        public String city() {
            return city;
        }

        /**
         * 展示区域所在城市。
         *
         * @return 城市的文本表示
         */
        @Override
        public String toString() {
            return "Region[city=" + city + "]";
        }
    }

    /**
     * 将服务提供方和区域两个独立列表映射到同一配置行。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    @TableName(value = "work_config", autoResultMap = true)
    static class Prices {
        /**
         * 当前测试记录的标识。
         */
        @TableId private Long id;
        /**
         * 使用独立类型映射的供应方报价列表。
         */
        @TableField(value = "config_code", typeHandler = JsonListTypeHandler.class)
        private List<Provider> providers;
        /**
         * 与供应方列表分开映射的区域列表。
         */
        @TableField(value = "config_value", typeHandler = JsonListTypeHandler.class)
        private List<Region> regions;
    }

    /**
     * 使用 Plus 结果映射读取含有两个列表的价格配置。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface PricesMapper extends BaseMapper<Prices> {}

    /**
     * 空仓储能按编码定位配置，并为技师分页补充预约。
     */
    @Test
    void emptyConfigRepositoryAndPagedTechnicianAppointments() {
        val configuration = configuration();
        Ddd4jTenantContext tenants = new Ddd4jTenantContext();
        try (org.apache.ibatis.session.SqlSession session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession(false); val current = tenants.open("a")) {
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

            ConfigQuery projected = new ConfigQuery();
            projected.setConfigCode("dispatch");
            projected.select(Config::getConfigCode, Config::getConfigValue);
            assertThat(projected.maps()).singleElement().satisfies(row ->
                    assertThat(row.values()).containsExactlyInAnyOrder("dispatch", "changed"));

            assertThat(projected.count()).isEqualTo(1L);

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

            RestrictedConfigurations restricted = new RestrictedConfigurations();
            restricted.setBaseMapper(session.getMapper(ConfigMapper.class));
            assertThat(restricted.count(projected)).isZero();
            Config forbidden = new Config();
            forbidden.setConfigValue("hidden");
            assertThat(restricted.update(forbidden, projected)).isFalse();
            assertThat(restricted.deleteByQuery(projected)).isFalse();
            RepositoryRegistry.register(Config.class, ConfigQuery.class, configs);

            session.rollback();
            assertThat(q.first().getConfigValue()).isEqualTo("initial");
        } finally {
            RepositoryRegistry.unregister(Config.class);
            RepositoryRegistry.unregister(Technician.class);
            RepositoryRegistry.unregisterQuery(ConfigQuery.class);
            RepositoryRegistry.unregisterQuery(TechnicianQuery.class);
        }
    }

    /**
     * 通过配置编码定位并更新的工单配置聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    static class Config extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
        /**
         * 按配置编码命中后需要更新的值。
         */
        private String configValue;
        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override public Long id() { return id; }
    }

    /**
     * 可按需附带预约记录的技师聚合。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    static class Technician extends AggregateRoot<Long> {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 用于隔离门店数据的标识。
         */
        private Long shopId;
        /**
         * 当前业务行关联的预约标识。
         */
        private Long appointmentId;
        /**
         * 通过关联填充载入的预约。
         */
        private transient String appointment;
        /**
         * 读取该聚合的业务标识。
         *
         * @return 用于仓储定位的聚合键
         */
        @Override public Long id() { return id; }
    }

    /**
     * 根据配置编码筛选工单配置。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    static final class ConfigQuery extends Query<Config> {
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
    }

    /**
     * 控制技师列表的筛选、分页及预约关联加载。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    static final class TechnicianQuery extends Query<Technician> {
        /**
         * 用于隔离门店数据的标识。
         */
        private Long shopId;
        /**
         * 是否为本页技师加载关联预约。
         */
        private boolean includeAppointments;

        /**
         * 判断当前查询是否需要加载关联数据。
         *
         * @return 需要执行关联填充时为 {@code true}
         */
        @Override
        public boolean shouldFill() {
            return includeAppointments || super.shouldFill();
        }
    }

    /**
     * 映射工单配置表的配置编码和值。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    @TableName("work_config")
    static class ConfigRow {
        /**
         * 当前测试记录的标识。
         */
        @TableId private Long id;
        /**
         * 工单配置的业务编码。
         */
        private String configCode;
        /**
         * 按配置编码命中后需要更新的值。
         */
        private String configValue;
        /**
         * 控制业务查询可见性的逻辑删除标记。
         */
        @TableLogic private Integer deleted;
    }

    /**
     * 供技师分页与预约关联使用的持久化行。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    @TableName("work_technician")
    @OrderBy("appointment_id_desc")
    static class TechnicianRow {
        /**
         * 当前测试记录的标识。
         */
        @TableId private Long id;
        /**
         * 用于隔离门店数据的标识。
         */
        private Long shopId;
        /**
         * 当前业务行关联的预约标识。
         */
        private Long appointmentId;
        /**
         * 控制业务查询可见性的逻辑删除标记。
         */
        @TableLogic private Integer deleted;
    }

    /**
     * 用于验证技师与预约按标识批量关联的预约记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Getter @Setter
    static class Appointment {
        /**
         * 当前测试记录的标识。
         */
        private Long id;
        /**
         * 预约列表展示的标题。
         */
        private String title;
    }

    /**
     * 负责工单配置表的行级读写。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface ConfigMapper extends BaseMapper<ConfigRow> {

    }

    /**
     * 读取技师分页和预约关联所需的持久化记录。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    interface TechnicianMapper extends BaseMapper<TechnicianRow> {

        /**
         * 按本页需要的标识一次读取预约。
         *
         * @param ids 待操作的主键集合
         * @return 对应的预约列表
         */
        @Select("<script>\nSELECT id,title FROM work_appointment WHERE id IN\n<foreach collection=\"ids\" item=\"id\" open=\"(\" separator=\",\" close=\")\">#{id}</foreach>\n</script>\n")
        List<Appointment> appointments(@Param("ids") List<Long> ids);
    }

    /**
     * 使用声明式查询按编码访问配置的测试仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Configurations extends BaseRepositoryImpl<ConfigMapper, Config, ConfigRow, ConfigQuery, Long> {
    }

    /**
     * 用附加条件限制可见配置的仓储，验证默认筛选不会被覆盖。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class RestrictedConfigurations extends BaseRepositoryImpl<ConfigMapper, Config, ConfigRow, ConfigQuery, Long> {
        /**
         * 在父类可见性条件上追加固定的配置编码限制。
         *
         * @param query 当前操作的查询条件
         * @return 带附加业务约束的查询包装器
         */
        @Override
        protected QueryWrapper<ConfigRow> getBaseWrapper(Query<Config> query) {
            return super.getBaseWrapper(query).eq("config_code", "decoy");
        }
    }

    /**
     * 分页查询技师并按请求批量补充预约信息的仓储。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    static final class Technicians extends BaseRepositoryImpl<TechnicianMapper, Technician, TechnicianRow, TechnicianQuery, Long> {
        /**
         * 关联填充回调的执行次数。
         */
        int fillCalls;
        /**
         * 读取关联预约的批次数。
         */
        int appointmentReads;
        /**
         * 本次批量读取使用的预约主键。
         */
        List<Long> appointmentKeys;

        /**
         * 按查询要求为当前页的技师批量补充预约。
         *
         * @param query 当前操作的查询条件
         * @param rows  当前页的技师记录
         */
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
