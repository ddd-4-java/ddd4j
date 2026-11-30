package io.ddd4j.dropwizard;

import org.junit.jupiter.api.Test;

import javax.el.ExpressionFactory;
import javax.el.StandardELContext;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证 Java 8 下运行时仍能加载 javax.el 表达式实现。 */
class GlassfishElRuntimeTest {

    /** 验证修复版 GlassFish EL 生效，并且旧实现已退出运行类路径。 */
    @Test
    void loadsPatchedProviderWithoutLegacyJar() {
        ExpressionFactory factory = ExpressionFactory.newInstance();
        assertThat(factory.getClass().getProtectionDomain().getCodeSource().getLocation().getPath())
                .contains("/jakarta.el-");
        assertThat(factory.getClass().getClassLoader()
                .getResource("META-INF/maven/org.glassfish/javax.el/pom.properties")).isNull();
        StandardELContext context = new StandardELContext(factory);
        Object result = factory.createValueExpression(context, "${1 + 1}", Long.class).getValue(context);
        assertThat(result).isEqualTo(2L);
    }
}
