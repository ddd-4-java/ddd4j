package io.ddd4j.data.mybatisplus.plugins.observation;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 <code>SqlObservationJsonContract</code> 在 <code>jsonRoundTrip</code> 等场景中的行为。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
class SqlObservationJsonContractTest {

    /**
     * 验证<code>restored</code> 等于 <code>original</code>，<code>restored.elapsedMillis()</code> 等于 <code>3L</code>。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void jsonRoundTripPreservesObservationFields() throws Exception {
        SqlObservation original = new SqlObservation(
                "OrderMapper.select", "SELECT * FROM orders", 3_500_000L, null);
        ObjectMapper mapper = new ObjectMapper();

        SqlObservation restored = mapper.readValue(mapper.writeValueAsString(original), SqlObservation.class);

        assertThat(restored).isEqualTo(original);
        assertThat(restored.elapsedMillis()).isEqualTo(3L);
    }

    /**
     * 验证<code>restored</code> 等于 <code>original</code>，<code>mapper.readTree(json).has("error")</code>为真。
     *
     * @throws Exception 处理测试数据的序列化时失败
     */
    @Test
    void jsonRoundTripWithOnlyExplicitJsonProperties() throws Exception {
        SqlObservation original = new SqlObservation("OrderMapper.select", "SELECT * FROM orders", 3_500_000L, null);
        ObjectMapper mapper = JsonMapper.builder()
                .addMixIn(SqlObservation.class, ExplicitProperties.class)
                .build();

        String json = mapper.writeValueAsString(original);
        SqlObservation restored = mapper.readValue(json, SqlObservation.class);

        assertThat(restored).isEqualTo(original);
        assertThat(mapper.readTree(json).has("error")).isTrue();
    }

    /**
     * 验证应用自定义 MixIn 时可以隐藏或改名 SQL 字段。
     */
    @Test
    void beanGetterCustomizationStillHidesOrRenamesSql() {
        SqlObservation observation = new SqlObservation("id", "select 1", 1L, null);
        ObjectMapper hidden = JsonMapper.builder().addMixIn(SqlObservation.class, HiddenSql.class).build();
        ObjectMapper renamed = JsonMapper.builder().addMixIn(SqlObservation.class, RenamedSql.class).build();

        assertThat(hidden.valueToTree(observation).has("sql")).isFalse();
        assertThat(renamed.valueToTree(observation).path("statementSql").asText()).isEqualTo("select 1");
        assertThat(renamed.valueToTree(observation).has("sql")).isFalse();
    }

    /**
     * 模拟显式声明的框架配置，以检验自动装配回退边界。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @JsonAutoDetect(getterVisibility = JsonAutoDetect.Visibility.NONE)
    private abstract static class ExplicitProperties {
    }

    /**
     * 验证被忽略的 SQL 属性不会出现在观测数据的 JSON 中。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private abstract static class HiddenSql {
        /**
         * 为 SQL 属性访问测试提供 JavaBean 读取入口。
         *
         * @return 当前对象提供的 SQL 文本
         */
        @JsonIgnore
        abstract String getSql();

        /**
         * 为 SQL 属性访问测试提供简写读取入口。
         *
         * @return 当前对象提供的 SQL 文本
         */
        @JsonIgnore
        abstract String sql();
    }

    /**
     * 验证 SQL 属性重命名后的 JSON 输出。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private abstract static class RenamedSql {
        /**
         * 为 SQL 属性访问测试提供 JavaBean 读取入口。
         *
         * @return 当前对象提供的 SQL 文本
         */
        @JsonProperty("statementSql")
        abstract String getSql();

        /**
         * 为 SQL 属性访问测试提供简写读取入口。
         *
         * @return 当前对象提供的 SQL 文本
         */
        @JsonProperty("statementSql")
        abstract String sql();
    }
}
