package io.ddd4j.ddd.clean.fixture.domain;

/**
 * 测试用正例：不依赖服务定位器或消息基础设施的领域值对象。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class PortDomain {
    /**
     * 提供不依赖全局服务的领域操作作为对照。
     *
     * @return 领域自身产生的固定值
     */
    public String value() {
        return "domain-only";
    }
}
