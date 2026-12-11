package io.ddd4j.ddd.clean.fixture.domain;

/**
 * 测试用正例：不依赖服务定位器或消息基础设施的领域值对象。
 */
public final class PortDomain {
    public String value() {
        return "domain-only";
    }
}
