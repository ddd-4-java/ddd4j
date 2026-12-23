package @@package@@;

import @@package@@.domain.model.Config;
import @@package@@.domain.query.ConfigQuery;
import @@package@@.infrastructure.entity.ConfigRow;
import @@package@@.infrastructure.repository.ConfigRepository;
import @@package@@.infrastructure.repository.impl.ConfigRepositoryImpl;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.data.mybatisplus.entity.TenantAwareEntity;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;
import io.ddd4j.data.mybatisplus.repository.impl.BaseRepositoryImpl;
import io.ddd4j.ddd.clean.rules.CleanDDDLayerRules;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对当前项目所有生产类执行领域边界检查，防止误扫测试包或空包。
 *
 * @author PartMe.AI
 */
class ArchitectureTest {
    @Test
    void domainStaysIndependentOfHostAndData() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages("@@package@@");
        assertTrue(classes.contain(Config.class));
        assertTrue(classes.contain(ConfigQuery.class));
        assertTrue(classes.contain(ConfigRepositoryImpl.class));
        assertTrue(AggregateRoot.class.isAssignableFrom(Config.class));
        assertTrue(Query.class.isAssignableFrom(ConfigQuery.class));
        assertTrue(TenantAwareEntity.class.isAssignableFrom(ConfigRow.class));
        assertTrue(MybatisAggregateRepository.class.isAssignableFrom(ConfigRepository.class));
        assertTrue(ConfigRepository.class.isAssignableFrom(ConfigRepositoryImpl.class));
        assertTrue(BaseRepositoryImpl.class.isAssignableFrom(ConfigRepositoryImpl.class));
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_WEB.check(classes);
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_INFRASTRUCTURE.check(classes);
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_FRAMEWORK.check(classes);
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_REPOSITORY_REGISTRY.check(classes);
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_CONTEXTS.check(classes);
        CleanDDDLayerRules.DOMAIN_NOT_DEPEND_ON_INTEGRATION_EVENT.check(classes);
        noClasses().that().resideInAPackage("..domain..").should().dependOnClassesThat()
                .resideInAnyPackage("io.ddd4j.data..", "io.ddd4j.spring..", "io.ddd4j.quarkus..",
                        "io.ddd4j.guice..", "io.ddd4j.vertx..", "io.ddd4j.micronaut..", "io.ddd4j.helidon..",
                        "io.ddd4j.dropwizard..", "jakarta.persistence..", "io.r2dbc..", "java.sql..",
                        "javax.sql..", "@@package@@.application..", "@@package@@.app..",
                        "@@package@@.adapter..", "@@package@@.start..", "@@package@@.bootstrap..")
                .check(classes);
    }
}
