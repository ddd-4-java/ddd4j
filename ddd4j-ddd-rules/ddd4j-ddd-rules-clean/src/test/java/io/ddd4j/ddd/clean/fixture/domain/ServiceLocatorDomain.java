package io.ddd4j.ddd.clean.fixture.domain;

import io.ddd4j.core.context.Contexts;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;

/**
 * 测试用反例：领域对象主动查找全局服务。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ServiceLocatorDomain {
    /**
     * 构造领域对象访问全局仓储注册表的违规依赖。
     *
     * @return 从注册表取得的仓储
     */
    public Object repository() {
        return RepositoryRegistry.repositoryForQuery(Query.class);
    }

    /**
     * 构造领域对象直接访问全局上下文的违规依赖。
     *
     * @return 从全局上下文取得的对象
     */
    public Object context() {
        return Contexts.get("example", String.class);
    }
}
