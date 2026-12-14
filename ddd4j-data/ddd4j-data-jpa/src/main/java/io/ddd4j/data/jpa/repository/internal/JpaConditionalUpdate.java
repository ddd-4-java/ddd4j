package io.ddd4j.data.jpa.repository.internal;

import com.google.common.collect.ImmutableSet;
import cn.hutool.core.bean.BeanDesc;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.bean.PropDesc;
import cn.hutool.core.util.ClassUtil;
import io.ddd4j.annotation.orm.OnCreate;
import io.ddd4j.annotation.orm.OnUpdate;
import io.ddd4j.annotation.orm.SystemId;
import io.ddd4j.annotation.orm.TenantId;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.metadata.DomainFieldInfo;
import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.core.ddd.model.metadata.DomainModelInfo;
import io.ddd4j.kit.lang.ReflectKit;
import io.ddd4j.kit.lang.StrKit;
import javax.persistence.Column;
import javax.persistence.EntityManager;
import javax.persistence.LockModeType;
import javax.persistence.TransactionRequiredException;
import javax.persistence.criteria.CriteriaBuilder;
import javax.persistence.criteria.CriteriaQuery;
import javax.persistence.criteria.Predicate;
import javax.persistence.criteria.Root;
import javax.persistence.metamodel.Attribute;
import javax.persistence.metamodel.SingularAttribute;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 在当前事务内锁定可见行，借助 JPA 脏检查保留版本和审计回调。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaConditionalUpdate {
    /**
     * 作用域、审计和逻辑删除字段由宿主或实体回调管理。
     */
    private static final Set<String> MANAGED_COLUMNS = ImmutableSet.of(
            "tenant_id", "system_id", "created_by", "created_time", "updated_by", "updated_time", "deleted");

    /**
     * 条件更新直接使用调用方的持久化上下文。
     */
    private JpaConditionalUpdate() {
    }

    /**
     * 将满足筛选条件的业务行按提供的字段更新。
     *
     * @param <P>     持久化实体类型
     * @param manager 宿主事务的实体管理器
     * @param entity  持久化类型
     * @param changes 提供新值的部分聚合
     * @param query   只使用条件，不使用分页和关联回填选项
     * @param where   仓储读取时使用的业务条件与可见范围
     * @return 至少命中一个可见实体时为 true
     */
    public static <P> boolean apply(EntityManager manager, Class<P> entity, AggregateRoot<?> changes,
                                    Query<?> query, BiFunction<CriteriaBuilder, Root<P>, List<Predicate>> where) {
        if (!manager.isJoinedToTransaction()) {
            throw new TransactionRequiredException("Conditional update requires a caller-managed transaction");
        }
        if (!query.hasConditions() || query.hasSet()) {
            throw new IllegalArgumentException("A patch requires query predicates and supplies its own assignments");
        }
        CriteriaBuilder cb = manager.getCriteriaBuilder();
        CriteriaQuery<P> select = cb.createQuery(entity);
        Root<P> root = select.from(entity);
        Map<String, SingularAttribute<? super P, ?>> writable = root.getModel().getSingularAttributes().stream()
                .filter(JpaConditionalUpdate::writable)
                .collect(Collectors.toMap(SingularAttribute::getName, Function.identity()));
        Map<SingularAttribute<?, ?>, Object> assignments = new LinkedHashMap<>();
        // 从聚合取值，避免新建 PO 时的默认值覆盖原行属性。
        DomainModelInfo<?> fields = DomainModelHelper.getModelInfo(changes.getClass(), JpaConditionalUpdate.class, Function.identity());
        for (DomainFieldInfo field : fields.getFieldList()) {
            Object value = ReflectKit.getFieldValue(changes, field.getField());
            if (Objects.isNull(value) || (field.getField().getType().isPrimitive()
                    && Objects.equals(value, ClassUtil.getPrimitiveDefaultValue(field.getField().getType())))) {
                continue;
            }
            String name = JpaCriteriaQueries.property(manager, changes.getClass(), entity, field.getProperty());
            SingularAttribute<?, ?> attribute = writable.get(name);
            if (Objects.isNull(attribute)) {
                continue;
            }
            if (Objects.nonNull(assignments.putIfAbsent(attribute, value))) {
                throw new IllegalArgumentException("Multiple changes target the same property: " + name);
            }
        }
        if (assignments.isEmpty()) {
            throw new IllegalArgumentException("Conditional update requires a writable business field");
        }
        select.where(where.apply(cb, root).toArray(new Predicate[0]));
        List<P> rows = manager.createQuery(select).setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        BeanDesc bean = BeanUtil.getBeanDesc(entity);
        assignments.forEach((attribute, value) -> {
            // Panache 增强实体通过 setter 记录脏属性，反射直接赋值会跳过该回调。
            PropDesc property = bean.getProp(attribute.getName());
            if (Objects.nonNull(property) && Objects.nonNull(property.getSetter())) {
                rows.forEach(row -> property.setValue(row, value));
            } else if (attribute.getJavaMember() instanceof Field) {
                Field field = (Field) attribute.getJavaMember();
                rows.forEach(row -> ReflectKit.setFieldValue(row, field, value));
            } else {
                throw new IllegalArgumentException("Missing property setter: " + attribute.getName());
            }
        });
        return !rows.isEmpty();
    }

    /**
     * 检查属性是否可以出现在条件更新的赋值列表中。
     *
     * @param attribute 持久化元模型属性
     * @return 允许更新该属性时为 {@code true}
     */
    private static boolean writable(SingularAttribute<?, ?> attribute) {
        if (attribute.isId() || attribute.isVersion()
                || attribute.getPersistentAttributeType() != Attribute.PersistentAttributeType.BASIC) {
            return false;
        }
        AnnotatedElement member = (AnnotatedElement) attribute.getJavaMember();
        Column column = member.getAnnotation(Column.class);
        return (Objects.isNull(column) || column.updatable())
                && !member.isAnnotationPresent(TenantId.class) && !member.isAnnotationPresent(SystemId.class)
                && !member.isAnnotationPresent(OnCreate.class) && !member.isAnnotationPresent(OnUpdate.class)
                && !MANAGED_COLUMNS.contains(JpaCriteriaQueries.columnName(attribute).toLowerCase(Locale.ROOT))
                && !MANAGED_COLUMNS.contains(StrKit.toUnderlineCase(attribute.getName()));
    }
}
