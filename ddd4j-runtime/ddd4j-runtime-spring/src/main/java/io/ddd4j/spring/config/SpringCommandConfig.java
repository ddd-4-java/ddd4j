package io.ddd4j.spring.config;

import io.ddd4j.core.cqrs.command.CommandBus;
import io.ddd4j.spring.command.SpringCommandBus;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.DeferredImportSelector;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.type.AnnotationMetadata;

/**
 * 显式命令启用入口。通过 {@code @Import(SpringCommandConfig.class)} 使用；
 * 在用户配置完成后复用已有总线，否则先于 Boot 的兜底自动配置注册 Spring 总线。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class SpringCommandConfig implements DeferredImportSelector {
    /**
     * 选择当前配置导入的 Spring 组件定义。
     *
     * @param metadata 框架传入的注解元数据
     * @return 需要由 Spring 导入的配置类名数组
     */
    @Override
    public String[] selectImports(AnnotationMetadata metadata) {
        return new String[]{CommandConfiguration.class.getName()};
    }

    /**
     * 延迟装配使既有扫描和用户的 Bean 定义优先。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static class CommandConfiguration {
        /**
         * 创建命令总线，保持既有 Bean 名。
         *
         * @param context 容器上下文
         * @return 延迟发现执行器的总线
         */
        @Bean
        @Conditional(MissingCommandBus.class)
        public SpringCommandBus springCommandBus(ApplicationContext context) {
            return new SpringCommandBus(context);
        }
    }

    /**
     * 只判断已声明的 Bean 类型，不实例化总线或执行器。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static final class MissingCommandBus extends MissingBeanCondition {

        /**
         * 在 Bean 注册阶段检查应用是否已提供 {@link CommandBus}。
         */
        public MissingCommandBus() {
            super(CommandBus.class);
        }
    }
}
