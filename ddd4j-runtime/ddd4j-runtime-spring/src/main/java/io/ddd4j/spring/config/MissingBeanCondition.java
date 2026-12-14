package io.ddd4j.spring.config;

import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 命令与投影配置共用的缺省 Bean 条件。在注册阶段识别应用提供的 Bean，
 * 包含非单例且不提前初始化 FactoryBean，避免为了判断条件触发用户组件创建。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
abstract class MissingBeanCondition implements ConfigurationCondition {

    /**
     * 判断宿主是否已提供对应实现的 Bean 类型。
     */
    private final Class<?> beanType;

    /**
     * 指定需要由宿主优先提供的 Bean 类型。
     *
     * @param beanType 仅在缺少该类型时启用默认配置
     */
    MissingBeanCondition(Class<?> beanType) {
        this.beanType = beanType;
    }

    /**
     * 在 Bean 注册阶段确定是否需要提供默认实现。
     *
     * @return Spring 的 Bean 注册阶段
     */
    @Override
    public ConfigurationPhase getConfigurationPhase() {
        return ConfigurationPhase.REGISTER_BEAN;
    }

    /**
     * 查找宿主是否已注册目标类型以避免重复装配。
     *
     * @param context  用于查找现有 Bean 的条件上下文
     * @param metadata 触发当前装配步骤的注解元数据
     * @return 缺少该类型的 Bean 时为 {@code true}
     */
    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return context.getBeanFactory().getBeanNamesForType(beanType, true, false).length == 0;
    }
}
