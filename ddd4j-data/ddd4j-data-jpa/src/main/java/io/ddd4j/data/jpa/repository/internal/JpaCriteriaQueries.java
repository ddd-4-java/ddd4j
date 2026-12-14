package io.ddd4j.data.jpa.repository.internal;

import com.google.common.collect.ImmutableList;
import io.ddd4j.annotation.orm.DomainField;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.cqrs.query.QueryOrder;
import io.ddd4j.core.cqrs.query.QueryProjection;
import io.ddd4j.kit.lang.ReflectKit;
import io.ddd4j.kit.lang.StrKit;
import javax.persistence.Column;
import javax.persistence.EntityManager;
import javax.persistence.Tuple;
import javax.persistence.TypedQuery;
import javax.persistence.criteria.CriteriaBuilder;
import javax.persistence.criteria.CriteriaQuery;
import javax.persistence.criteria.Expression;
import javax.persistence.criteria.Order;
import javax.persistence.criteria.Predicate;
import javax.persistence.criteria.Root;
import javax.persistence.criteria.Selection;
import javax.persistence.metamodel.SingularAttribute;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 两种 Jakarta ORM 适配器共用的 Criteria 条件与分页。查询在传入的实体管理器上执行。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class JpaCriteriaQueries {
    /**
     * 查询构造只依赖调用方传入的元模型和条件。
     */
    private JpaCriteriaQueries() {
    }

    /**
     * 通过领域字段已有的映射声明取得 Criteria 需要的实体属性。
     *
     * @param manager  当前实体管理器
     * @param model    领域模型
     * @param entity   实体类型
     * @param property 领域属性
     * @return 映射后的实体属性名
     */
    public static String property(EntityManager manager, Class<?> model, Class<?> entity, String property) {
        Field field = ReflectKit.getField(model, property);
        DomainField mapping = Objects.isNull(field) ? null : field.getAnnotation(DomainField.class);
        if (Objects.isNull(mapping)) {
            return property;
        }
        if (StrKit.hasText(mapping.column())) {
            return manager.getMetamodel().entity(entity).getSingularAttributes().stream()
                    .filter(attribute -> mapping.column().equalsIgnoreCase(columnName(attribute))).map(SingularAttribute::getName).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Unknown mapped column: " + mapping.column()));
        }
        return StrKit.hasText(mapping.poField()) ? mapping.poField() : property;
    }

    /**
     * 从持久化属性的映射中解析列名。
     *
     * @param attribute JPA 元模型属性
     * @return 单表属性的显式列名或默认下划线列名
     */
    public static String columnName(SingularAttribute<?, ?> attribute) {
        Column column = ((AnnotatedElement) attribute.getJavaMember()).getAnnotation(Column.class);
        return Objects.nonNull(column) && StrKit.hasText(column.name())
                ? column.name() : StrKit.toUnderlineCase(attribute.getName());
    }

    /**
     * 按查询条件和分页参数加载实体。
     *
     * @param <P>      实体类型
     * @param manager  事务中的实体管理器
     * @param entity   实体类
     * @param query    业务查询
     * @param property 领域属性到实体属性的转换
     * @param where    含租户隔离的条件
     * @param offset   起始位置
     * @param limit    读取条数，负值读取全部
     * @param paged    有界分页需追加主键作为稳定排序条件
     * @return 当前页的实体
     */
    public static <P> List<P> rows(EntityManager manager, Class<P> entity, Query<?> query,
                                   Function<LambdaCondition, String> property,
                                   BiFunction<CriteriaBuilder, Root<P>, List<Predicate>> where,
                                   long offset, long limit, boolean paged) {
        query.requireEntityQuery();
        CriteriaBuilder cb = manager.getCriteriaBuilder();
        CriteriaQuery<P> criteria = cb.createQuery(entity);
        Root<P> root = criteria.from(entity);
        List<Predicate> predicates = where.apply(cb, root);
        if (!predicates.isEmpty()) {
            criteria.where(predicates.toArray(new Predicate[0]));
        }
        applyOrder(criteria, cb, root, query, property, paged);
        TypedQuery<P> typed = manager.createQuery(criteria);
        if (offset > 0) {
            typed.setFirstResult(Math.toIntExact(offset));
        }
        if (limit >= 0) {
            typed.setMaxResults(Math.toIntExact(limit));
        }
        return typed.getResultList();
    }

    /**
     * 在数据库中按领域属性分组和汇总。输入范围由调用方的可见性和业务条件决定，
     * 不套用实体分页大小，避免当前页的部分订单缺少统计数据。
     *
     * @param <P>           持久化类型
     * @param manager       当前事务的实体管理器
     * @param entity        实体类型
     * @param query         带别名或汇总字段的查询
     * @param property      领域字段到实体属性的转换
     * @param orderProperty 显式排序的属性映射
     * @param where         与读取实体相同的过滤条件
     * @return 按业务别名取值的结果行
     */
    public static <P> List<Map<String, Object>> project(EntityManager manager, Class<P> entity, Query<?> query,
                                                         Function<String, String> property,
                                                         Function<LambdaCondition, String> orderProperty,
                                                         BiFunction<CriteriaBuilder, Root<P>, List<Predicate>> where) {
        List<QueryProjection> projections = query.getProjections();
        CriteriaBuilder cb = manager.getCriteriaBuilder();
        CriteriaQuery<Tuple> criteria = cb.createTupleQuery();
        Root<P> root = criteria.from(entity);
        List<Selection<?>> selections = new ArrayList<Selection<?>>();
        for (QueryProjection projection : projections) {
            String field = projection.property();
            Selection<?> item;
            switch (projection.kind()) {
                case COLUMN:
                    item = root.get(property.apply(field));
                    break;
                case COUNT:
                    item = cb.count(Objects.isNull(field) ? root : root.get(property.apply(field)));
                    break;
                case SUM:
                    item = cb.sum(root.<Number>get(property.apply(field)));
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported projection: " + projection.kind());
            }
            selections.add(item);
        }
        criteria.multiselect(selections);
        criteria.where(where.apply(cb, root).toArray(new Predicate[0]));
        if (query.hasGroupBy()) {
            List<Expression<?>> groups = new ArrayList<Expression<?>>();
            for (String field : query.getGroupByColumns()) {
                groups.add(root.get(property.apply(field)));
            }
            criteria.groupBy(groups);
        }
        order(criteria, cb, root, query, orderProperty);
        // 同一属性可在不同统计项中多次出现，按位置读取避免在共享的 Path 上覆盖别名。
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Tuple tuple : manager.createQuery(criteria).getResultList()) {
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            for (int i = 0; i < projections.size(); i++) {
                row.put(projections.get(i).alias(), tuple.get(i));
            }
            result.add(row);
        }
        return result;
    }

    /**
     * 统计满足当前查询条件的记录数。
     *
     * @param <P>     实体类型
     * @param manager 事务中的实体管理器
     * @param entity  实体类
     * @param where   与数据查询相同的过滤条件
     * @return 匹配的总数
     */
    public static <P> long count(EntityManager manager, Class<P> entity,
                                 BiFunction<CriteriaBuilder, Root<P>, List<Predicate>> where) {
        CriteriaBuilder cb = manager.getCriteriaBuilder();
        CriteriaQuery<Long> criteria = cb.createQuery(Long.class);
        Root<P> root = criteria.from(entity);
        criteria.select(cb.count(root));
        criteria.where(where.apply(cb, root).toArray(new Predicate[0]));
        return java.util.Optional.ofNullable(manager.createQuery(criteria).getSingleResult()).orElse(0L);
    }

    /**
     * 应用声明的排序规则并为分页选择稳定的顺序。
     *
     * @param criteria 查询或投影
     * @param cb       Criteria 构建器
     * @param root     实体根
     * @param query    业务查询
     * @param property 领域属性到实体属性的转换
     */
    public static void order(CriteriaQuery<?> criteria, CriteriaBuilder cb, Root<?> root,
                             Query<?> query, Function<LambdaCondition, String> property) {
        applyOrder(criteria, cb, root, query, property, false);
    }

    /**
     * 将查询中的排序声明应用到 Criteria 查询。
     *
     * @param criteria 待追加排序的 Criteria 查询
     * @param cb       用于构造查询谓词的 Criteria 构建器
     * @param root     当前查询的实体根节点
     * @param query    业务查询对象
     * @param property 从查询属性到实体属性的解析函数
     * @param paged    是否应用分页边界
     */
    private static void applyOrder(CriteriaQuery<?> criteria, CriteriaBuilder cb, Root<?> root, Query<?> query,
                                   Function<LambdaCondition, String> property, boolean paged) {
        List<Order> orders = new ArrayList<Order>();
        HashSet<String> orderedProperties = new HashSet<String>();
        List<LambdaCondition> ordering = QueryOrder.resolve(query, root.getJavaType(), token ->
                root.getModel().getSingularAttributes().stream()
                        .filter(attr -> token.equals(attr.getName()) || token.equalsIgnoreCase(columnName(attr)))
                        .map(SingularAttribute::getName).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Unknown default sort field: " + token)));
        for (LambdaCondition condition : ordering) {
            String name = property.apply(condition);
            orderedProperties.add(name);
            orders.add("ASC".equals(condition.operator()) ? cb.asc(root.get(name)) : cb.desc(root.get(name)));
        }
        if (paged) {
            root.getModel().getSingularAttributes().stream().filter(SingularAttribute::isId)
                    .map(SingularAttribute::getName).sorted().filter(name -> !orderedProperties.contains(name))
                    .forEach(name -> orders.add(cb.asc(root.get(name))));
        }
        if (!orders.isEmpty()) {
            criteria.orderBy(orders);
        }
    }

    /**
     * 将查询条件合入已有的行可见性约束。
     *
     * @param cb         Criteria 构建器
     * @param root       当前实体
     * @param predicates 当前查询已有的可见性约束
     * @param query      业务筛选条件
     * @param property   经过校验的实体属性映射
     */
    public static void filter(CriteriaBuilder cb, Root<?> root, List<Predicate> predicates,
                              Query<?> query, Function<LambdaCondition, String> property) {
        for (LambdaCondition condition : query.getWhereConditions()) {
            add(cb, root, predicates, condition, property.apply(condition));
        }
        List<LambdaCondition> alternatives = query.getOrConditions();
        if (!alternatives.isEmpty()) {
            List<Predicate> group = new ArrayList<Predicate>();
            for (LambdaCondition condition : alternatives) {
                add(cb, root, group, condition, property.apply(condition));
            }
            predicates.add(cb.or(group.toArray(new Predicate[0])));
        }
    }

    /**
     * 按领域条件的运算符构造 Criteria 谓词。
     *
     * @param criteriaBuilder Criteria 构建器
     * @param root            当前实体
     * @param predicates      已有隔离条件
     * @param condition       领域查询条件
     * @param property        已校验的实体属性名
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void add(CriteriaBuilder criteriaBuilder, Root<?> root, List<Predicate> predicates,
                           LambdaCondition condition, String property) {
        switch (condition.operator()) {
            case "=":
                predicates.add(criteriaBuilder.equal(root.get(property), condition.value()));
                break;
            case "<>":
                predicates.add(criteriaBuilder.notEqual(root.get(property), condition.value()));
                break;
            case ">":
                predicates.add(criteriaBuilder.greaterThan(root.get(property), (Comparable) condition.value()));
                break;
            case ">=":
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get(property), (Comparable) condition.value()));
                break;
            case "<":
                predicates.add(criteriaBuilder.lessThan(root.get(property), (Comparable) condition.value()));
                break;
            case "<=":
                predicates.add(criteriaBuilder.lessThanOrEqualTo(root.get(property), (Comparable) condition.value()));
                break;
            case "LIKE":
                predicates.add(criteriaBuilder.like(root.get(property), "%" + condition.value() + "%"));
                break;
            case "LIKE_LEFT":
                predicates.add(criteriaBuilder.like(root.get(property), "%" + condition.value()));
                break;
            case "LIKE_RIGHT":
                predicates.add(criteriaBuilder.like(root.get(property), condition.value() + "%"));
                break;
            case "NOT_LIKE":
                predicates.add(criteriaBuilder.notLike(root.get(property), "%" + condition.value() + "%"));
                break;
            case "IN":
                predicates.add(root.get(property).in(toCollection(condition.value())));
                break;
            case "NOT_IN":
                predicates.add(root.get(property).in(toCollection(condition.value())).not());
                break;
            case "IS_NULL":
                predicates.add(criteriaBuilder.isNull(root.get(property)));
                break;
            case "IS_NOT_NULL":
                predicates.add(criteriaBuilder.isNotNull(root.get(property)));
                break;
            default:
                throw new IllegalArgumentException("Unsupported query operator: " + condition.operator());
        }
    }

    /**
     * 将集合谓词的操作数转换为可遍历的值集合。
     *
     * @param value 待处理的字段值
     * @return 用于构建集合条件的各项取值
     */
    private static Collection<?> toCollection(Object value) {
        if (value instanceof Collection<?>) {
            Collection<?> collection = (Collection<?>) value;
            return collection;
        }
        if (value instanceof String && StrKit.isNotEmpty(((String) value))) {
            return Arrays.asList(((String) value).split(","));
        }
        return ImmutableList.of();
    }
}
