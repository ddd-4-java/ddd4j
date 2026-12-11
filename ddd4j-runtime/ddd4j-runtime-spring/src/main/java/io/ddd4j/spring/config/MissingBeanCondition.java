package io.ddd4j.spring.config;

import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.ConfigurationCondition;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 命令与投影配置共用的缺省 Bean 条件。在注册阶段识别应用提供的 Bean，
 * 包含非单例且不提前初始化 FactoryBean，避免为了判断条件触发用户组件创建。
 */
abstract class MissingBeanCondition implements ConfigurationCondition {

    private final Class<?> beanType;

    MissingBeanCondition(Class<?> beanType) {
        this.beanType = beanType;
    }

    @Override
    public ConfigurationPhase getConfigurationPhase() {
        return ConfigurationPhase.REGISTER_BEAN;
    }

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        return context.getBeanFactory().getBeanNamesForType(beanType, true, false).length == 0;
    }
}
