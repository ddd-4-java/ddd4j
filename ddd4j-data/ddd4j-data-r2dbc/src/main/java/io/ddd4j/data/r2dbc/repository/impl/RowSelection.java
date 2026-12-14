package io.ddd4j.data.r2dbc.repository.impl;

import com.google.common.collect.ImmutableList;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.PropertyRef;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.kit.lang.StrKit;
import lombok.Value;
import lombok.experimental.Accessors;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * 单表主记录查询。计数与分页使用同一份租户、活动行及业务条件快照。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class RowSelection {
    /**
     * 分组结果按列位置读取，保留业务别名的大小写和数据库返回的空值。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Value
    @Accessors(fluent = true)
    static class Projection {
        /**
         * 本次执行使用的参数化 SQL。
         */
        String sql;
        /**
         * 按占位符出现顺序收集的绑定参数。
         */
        List<Object> parameters;
        /**
         * 按投影列顺序排列的结果别名。
         */
        List<String> aliases;

        /**
         * 按投影查询的占位符顺序写入参数。
         *
         * @param bind 驱动的参数绑定函数，位置从零开始
         */
        public void bind(BiConsumer<Integer, Object> bind) {
            RowSelection.bind(parameters, bind);
        }

        /**
         * 将驱动返回的行映射为持久化对象。
         *
         * @param column 按零起始位置读取结果列
         * @return 以业务别名为键的结果
         */
        public Map<String, Object> read(IntFunction<Object> column) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (int i = 0; i < aliases.size(); i++) {
                result.put(aliases.get(i), column.apply(i));
            }
            return result;
        }
    }

    /**
     * 追加分页条件前的列表查询。
     */
    private final String select;
    /**
     * 与列表查询共用筛选条件的计数语句。
     */
    private final String count;
    /**
     * 按占位符出现顺序收集的绑定参数。
     */
    private final List<Object> parameters;

    /**
     * 为列表与计数查询构造一致的可见性条件和参数。
     *
     * @param query      业务查询对象
     * @param tenantId   当前业务租户标识
     * @param selectFrom 读取数据行的基础查询
     * @param countFrom  统计数据行的基础查询
     * @param visibility 租户和逻辑删除可见性条件
     * @param idColumn   主键对应的列名
     * @param column     将属性引用解析为列名的函数
     * @param marker     按参数位置生成占位符的函数
     * @param orders     已解析的排序声明
     */
    RowSelection(Query<?> query, String tenantId, String selectFrom, String countFrom, String visibility,
                 String idColumn, Function<PropertyRef, String> column, IntFunction<String> marker,
                 List<LambdaCondition> orders) {
        if (query.hasSelect() || query.hasGroupBy() || StrKit.hasText(query.getHaving())) {
            throw new IllegalArgumentException("Aggregate row queries require complete rows without grouping");
        }
        List<Object> values = new ArrayList<>();
        String where = where(query, tenantId, visibility, column, marker, values);
        List<String> order = new ArrayList<String>();
        boolean ordersById = false;
        for (LambdaCondition condition : orders) {
            if (!condition.isOrderBy()) {
                throw new IllegalArgumentException("Unexpected sort direction: " + condition.operator());
            }
            String sortColumn = column.apply(condition.propertyRef());
            order.add(sortColumn + " " + condition.operator());
            ordersById |= idColumn.equals(sortColumn);
        }
        if (!ordersById) {
            order.add(idColumn);
        }
        this.select = selectFrom + where + " order by " + String.join(", ", order);
        this.count = countFrom + where;
        this.parameters = ImmutableList.copyOf(values);
    }

    /**
     * 将租户、逻辑删除和业务筛选条件组合为查询约束。
     *
     * @param query      业务查询对象
     * @param tenantId   当前业务租户标识
     * @param visibility 租户和逻辑删除可见性条件
     * @param column     将属性引用解析为列名的函数
     * @param marker     按参数位置生成占位符的函数
     * @param values     按占位符顺序保存的查询值
     * @return 与绑定值顺序一致的查询条件
     */
    static String where(Query<?> query, String tenantId, String visibility, Function<PropertyRef, String> column,
                        IntFunction<String> marker, List<Object> values) {
        values.add(tenantId);
        StringJoiner where = new StringJoiner(" and ").add(visibility);
        for (LambdaCondition condition : query.getWhereConditions()) {
            where.add(predicate(column.apply(condition.propertyRef()), condition, marker, values));
        }
        List<LambdaCondition> alternatives = query.getOrConditions();
        if (!alternatives.isEmpty()) {
            StringJoiner group = new StringJoiner(" or ", "(", ")");
            for (LambdaCondition condition : alternatives) {
                group.add(predicate(column.apply(condition.propertyRef()), condition, marker, values));
            }
            where.add(group.toString());
        }
        return where.toString();
    }

    /**
     * 按运算符生成谓词，并按占位符出现的顺序记录绑定值。
     *
     * @param column    持久化列名
     * @param condition 待转换的领域查询条件
     * @param marker    按参数位置生成占位符的函数
     * @param values    按占位符顺序保存的查询值
     * @return 可拼入查询的条件片段
     */
    private static String predicate(String column, LambdaCondition condition, IntFunction<String> marker,
                                    List<Object> values) {
        Object value = condition.value();
        switch (condition.operator()) {
            case "IS_NULL":
                return column + " is null";
            case "IS_NOT_NULL":
                return column + " is not null";
            case "=":
            case "<>":
            case ">":
            case ">=":
            case "<":
            case "<=":
                return column + " " + condition.operator() + " " + parameter(value, values, marker);
            case "LIKE":
            case "LIKE_LEFT":
            case "LIKE_RIGHT":
            case "NOT_LIKE": {
                String pattern;
                switch (condition.operator()) {
                    case "LIKE_LEFT":
                        pattern = "%" + value;
                        break;
                    case "LIKE_RIGHT":
                        pattern = value + "%";
                        break;
                    default:
                        pattern = "%" + value + "%";
                        break;
                }
                return column + ("NOT_LIKE".equals(condition.operator()) ? " not like " : " like ")
                        + parameter(pattern, values, marker);
            }
            case "IN":
            case "NOT_IN": {
                Collection<?> items = (Collection<?>) value;
                boolean include = "IN".equals(condition.operator());
                if (items.isEmpty()) {
                    return include ? "1 = 0" : "1 = 1";
                }
                StringJoiner placeholders = new StringJoiner(", ", "(", ")");
                for (Object item : items) {
                    placeholders.add(parameter(item, values, marker));
                }
                return column + (include ? " in " : " not in ") + placeholders;
            }
            default:
                throw new IllegalArgumentException("Unsupported query operator: " + condition.operator());
        }
    }

    /**
     * 为查询值分配下一个绑定位置。
     *
     * @param value  待处理的字段值
     * @param values 按占位符顺序保存的查询值
     * @param marker 按参数位置生成占位符的函数
     * @return 方言对应的参数占位符
     */
    private static String parameter(Object value, List<Object> values, IntFunction<String> marker) {
        String placeholder = marker.apply(values.size());
        values.add(value instanceof Enum<?> ? ((Enum<?>) value).name() : Objects.requireNonNull(value, "query parameter"));
        return placeholder;
    }

    /**
     * 构造带可见性约束的行查询语句。
     *
     * @param offset 初始偏移
     * @param limit  返回上限，负数表示不分页
     * @return 按确定顺序读取的语句
     */
    public String selectSql(long offset, long limit) {
        return limit < 0 ? select : select + " limit " + limit + " offset " + offset;
    }

    /**
     * 生成与列表查询共享筛选条件的计数语句。
     *
     * @return 相同条件的计数语句
     */
    public String countSql() {
        return count;
    }

    /**
     * 引用列名来自行映射，所有业务值按位置传递给驱动。
     *
     * @param bind 驱动的绑定函数，位置从零开始
     */
    public void bind(BiConsumer<Integer, Object> bind) {
        bind(parameters, bind);
    }

    /**
     * 按查询占位符顺序逐个绑定参数。
     *
     * @param parameters 按查询顺序收集的参数
     * @param bind       将参数绑定到查询语句的回调
     */
    private static void bind(List<Object> parameters, BiConsumer<Integer, Object> bind) {
        for (int i = 0; i < parameters.size(); i++) {
            bind.accept(i, parameters.get(i));
        }
    }
}
