package io.ddd4j.core.ddd.repository;

import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.DomainObjectMapper;
import org.apache.commons.lang3.reflect.TypeUtils;
import org.jspecify.annotations.NonNull;

import java.io.Serializable;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.Map;
import java.util.Objects;

/**
 * 关系仓储共用的类型与注册逻辑。构造时只解析类型，资源绑定完成后由适配器发起注册。
 *
 * @param <M> 领域聚合
 * @param <P> 持久化对象
 * @param <Q> 默认查询
 * @param <ID> 聚合标识
 */
public abstract class AbstractAggregateRepository<M extends AggregateRoot<?>, P, Q extends Query<M>,
        ID extends Serializable> implements DomainObjectMapper<M, P> {

    /** 只有宿主管理的同步仓储允许作为全局实例。 */
    protected enum Scope {
        /** 由宿主管理，可通过全局注册表查找仓储实例。 */
        GLOBAL,
        /** 只登记类型，实例由当前事务或响应式订阅提供。 */
        SCOPED
    }

    // 只缓存类型，不能让缓存持有某次请求的租户、连接或 Mapper。
    private static final ClassValue<Class<?>[]> TYPES = new ClassValue<Class<?>[]>() {
        @Override
        protected Class<?>[] computeValue(@NonNull Class<?> repositoryType) {
            Class<?> base = AbstractAggregateRepository.class;
            Map<TypeVariable<?>, Type> arguments = TypeUtils.getTypeArguments(repositoryType, base);
            TypeVariable<?>[] parameters = base.getTypeParameters();
            Class<?>[] types = new Class<?>[parameters.length];
            for (int i = 0; i < parameters.length; i++) {
                Type type = TypeUtils.unrollVariables(arguments, parameters[i]);
                if (Objects.nonNull(type) && !(type instanceof TypeVariable<?>)) {
                    types[i] = TypeUtils.getRawType(type, repositoryType);
                }
            }
            return types;
        }
    };

    /** 领域聚合类型。 */
    protected final Class<M> modelClass;
    /** 持久化对象类型。 */
    protected final Class<P> persistenceObjectClass;
    /** 默认查询类型。 */
    protected final Class<Q> queryClass;
    /** 主键类型。 */
    protected final Class<ID> idClass;
    private final Scope scope;

    /** 事务或订阅内使用的仓储默认只登记类型。 */
    protected AbstractAggregateRepository() {
        this(Scope.SCOPED);
    }

    /** @param scope 仓储的实例作用域 */
    protected AbstractAggregateRepository(Scope scope) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.modelClass = resolveType(0);
        this.persistenceObjectClass = resolveType(1);
        this.queryClass = resolveType(2);
        this.idClass = resolveType(3);
    }

    /**
     * @param scope 仓储的实例作用域
     * @param modelClass 显式指定的聚合类型
     * @param persistenceObjectClass 显式指定的持久化类型
     */
    protected AbstractAggregateRepository(Scope scope, Class<M> modelClass, Class<P> persistenceObjectClass) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.modelClass = Objects.requireNonNull(modelClass, "modelClass");
        this.persistenceObjectClass = Objects.requireNonNull(persistenceObjectClass, "persistenceObjectClass");
        this.queryClass = resolveType(2);
        this.idClass = resolveType(3);
    }

    @SuppressWarnings("unchecked")
    private <T> Class<T> resolveType(int index) {
        Class<?> type = TYPES.get(getClass())[index];
        if (Objects.isNull(type)) {
            throw new IllegalArgumentException("Declare concrete "
                    + AbstractAggregateRepository.class.getTypeParameters()[index].getName()
                    + " on " + getClass().getName());
        }
        return (Class<T>) type;
    }

    /** @return 当前仓储的聚合类型 */
    public final Class<M> resolveModelClass() {
        return modelClass;
    }

    /** @return 当前仓储的持久化类型 */
    protected final Class<P> resolvePersistenceObjectClass() {
        return persistenceObjectClass;
    }

    /** @return 当前仓储的默认查询类型 */
    protected final Class<Q> resolveQueryClass() {
        return queryClass;
    }

    /** @return 当前仓储的主键类型 */
    protected final Class<ID> resolveIdClass() {
        return idClass;
    }

    /** 登记双向类型映射。事务和响应式仓储实例由各自的作用域管理。 */
    @SuppressWarnings("unchecked")
    public final void registerToRegistry() {
        if (scope == Scope.GLOBAL) {
            if (!(this instanceof AggregateCrudRepository<?, ?>)) {
                throw new IllegalStateException("Global registration requires a synchronous repository");
            }
            RepositoryRegistry.register(modelClass, persistenceObjectClass, queryClass, (Repository<M, ID>) this);
        } else {
            RepositoryRegistry.registerMappings(modelClass, persistenceObjectClass, queryClass);
        }
    }
}
