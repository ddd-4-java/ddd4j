package io.ddd4j.ddd.clean.fixture.domain;

import io.ddd4j.core.context.Contexts;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.repository.RepositoryRegistry;

/**
 * 测试用反例：领域对象主动查找全局服务。
 */
public final class ServiceLocatorDomain {
    public Object repository() {
        return RepositoryRegistry.repositoryForQuery(Query.class);
    }

    public Object context() {
        return Contexts.get("example", String.class);
    }
}
