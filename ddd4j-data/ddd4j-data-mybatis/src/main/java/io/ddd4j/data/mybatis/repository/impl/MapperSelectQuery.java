package io.ddd4j.data.mybatis.repository.impl;

import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.jdbc.SQL;
import org.apache.ibatis.mapping.*;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;

import java.sql.SQLException;
import java.util.*;
import java.util.function.Function;

/**
 * 在原生 selectList 的可见行和 ResultMap 上追加条件与数据库分页，沿用同一个 SqlSession。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class MapperSelectQuery {
    /**
     * 本次执行使用的参数化 SQL。
     */
    private final SQL sql;
    /**
     * 是否按照投影别名读取结果。
     */
    private final boolean projected;
    /**
     * 原 Mapper 语句的 SQL 和参数映射。
     */
    private final BoundSql original;
    /**
     * 派生查询新增的绑定值。
     */
    private final List<Object> values = new ArrayList<>();

    /**
     * 在原查询基础上构造筛选、排序和分页所需的派生语句。
     *
     * @param session      调用方提供的 MyBatis 会话
     * @param original     原映射语句生成的 SQL 及参数
     * @param query        业务查询对象
     * @param column       按查询条件解析列名的函数
     * @param domainColumn 将领域属性转换为数据库列的函数
     * @param offset       跳过的记录数
     * @param limit        本次最多读取的记录数
     * @param count        是否仅统计匹配行数
     * @param orders       已解析的排序声明
     * @param defaultOrder 未指定排序时使用的排序项
     */
    MapperSelectQuery(SqlSession session, BoundSql original, Query<?> query, Function<LambdaCondition, String> column,
                      Function<String, String> domainColumn, long offset, long limit, boolean count,
                      List<LambdaCondition> orders, String defaultOrder) {
        this.original = original;
        String visibleRows = original.getSql().strip();
        if (visibleRows.endsWith(";")) {
            visibleRows = visibleRows.substring(0, visibleRows.length() - 1);
        }
        sql = new SQL().FROM("(" + visibleRows + ") visible_rows");
        projected = Objects.nonNull(query) && query.hasProjections();
        if (projected) {
            int index = 0;
            for (var item : query.getProjections()) {
                String name = Objects.isNull(item.property()) ? "*" : domainColumn.apply(item.property());
                String expression = switch (item.kind()) {
                    case COLUMN -> name;
                    case COUNT -> "COUNT(" + name + ")";
                    case SUM -> "SUM(" + name + ")";
                };
                sql.SELECT(expression + " AS p" + index++);
            }
            query.getGroupByColumns().forEach(field -> sql.GROUP_BY(domainColumn.apply(field)));
        } else {
            if (Objects.nonNull(query) && (query.hasGroupBy() || query.hasSelect() || Objects.nonNull(query.getHaving()))) {
                throw new UnsupportedOperationException("Bind grouped or projected queries through the business Mapper");
            }
            sql.SELECT(count ? "COUNT(*)" : "visible_rows.*");
        }
        if (Objects.nonNull(query)) {
            for (LambdaCondition condition : query.getWhereConditions()) {
                sql.WHERE(predicate(column.apply(condition), condition));
            }
            var alternatives = query.getOrConditions();
            if (!alternatives.isEmpty()) {
                var group = new StringJoiner(" OR ", "(", ")");
                for (var condition : alternatives) {
                    group.add(predicate(column.apply(condition), condition));
                }
                sql.WHERE(group.toString());
            }
        }
        boolean keyOrdered = false;
        for (LambdaCondition order : orders) {
            if (!order.isOrderBy()) {
                throw new IllegalArgumentException("Invalid sort direction: " + order.operator());
            }
            String name = column.apply(order);
            keyOrdered |= name.equals(defaultOrder);
            sql.ORDER_BY(name + " " + order.operator());
        }
        if (!count && limit >= 0) {
            if (!keyOrdered) {
                sql.ORDER_BY(defaultOrder);
            }
            try {
                String vendor = session.getConnection().getMetaData().getDatabaseProductName();
                if ("MySQL".equalsIgnoreCase(vendor) || "MariaDB".equalsIgnoreCase(vendor) || "SQLite".equalsIgnoreCase(vendor)) {
                    sql.LIMIT(Long.toString(limit)).OFFSET(offset);
                } else {
                    sql.OFFSET_ROWS(offset).FETCH_FIRST_ROWS_ONLY(Long.toString(limit));
                }
            } catch (SQLException ex) {
                throw new PersistenceException("Cannot resolve pagination syntax for the current connection", ex);
            }
        }
    }

    /**
     * 按运算符生成谓词，并按占位符出现的顺序记录绑定值。
     *
     * @param name      映射后的数据库列名
     * @param condition 待转换的领域查询条件
     * @return 可拼入查询的条件片段
     */
    private String predicate(String name, LambdaCondition condition) {
        Object value = condition.value();
        return switch (condition.operator()) {
            case "=", "<>", "<", "<=", ">", ">=" -> name + " " + condition.operator() + " " + bind(value);
            case "LIKE", "NOT_LIKE" -> name + ("LIKE".equals(condition.operator()) ? " LIKE " : " NOT LIKE ")
                    + bind("%" + value + "%");
            case "LIKE_LEFT" -> name + " LIKE " + bind("%" + value);
            case "LIKE_RIGHT" -> name + " LIKE " + bind(value + "%");
            case "IS_NULL" -> name + " IS NULL";
            case "IS_NOT_NULL" -> name + " IS NOT NULL";
            case "IN", "NOT_IN" -> {
                Collection<?> items = (Collection<?>) value;
                boolean in = "IN".equals(condition.operator());
                if (items.isEmpty()) {
                    yield in ? "1 = 0" : "1 = 1";
                }
                values.addAll(items);
                yield name + (in ? " IN (" : " NOT IN (") + String.join(", ", Collections.nCopies(items.size(), "?")) + ")";
            }
            default -> throw new IllegalArgumentException("Unsupported query operator: " + condition.operator());
        };
    }

    /**
     * 记录本次查询的参数值并生成 MyBatis 占位符。
     *
     * @param value 待处理的字段值
     * @return 指向当前参数的占位符
     */
    private String bind(Object value) {
        values.add(value);
        return "?";
    }

    /**
     * 复用原 Mapper 的会话执行派生查询。
     *
     * @param <T>     操作结果类型
     * @param session 调用方提供的 MyBatis 会话
     * @param base    作为派生查询基础的映射语句
     * @param count   是否仅统计匹配行数
     * @return 按派生结果映射读取的行列表
     */
    <T> List<T> execute(SqlSession session, MappedStatement base, boolean count) {
        Configuration configuration = session.getConfiguration();
        String id = base.getId() + (projected ? "!aggregateMaps" : count ? "!aggregateCount" : "!aggregateRows");
        if (!configuration.hasStatement(id, false)) {
            register(base, count, configuration, id);
        }
        return session.selectList(id, this);
    }

    /**
     * 基于原映射在当前配置中注册派生查询。
     *
     * @param base          作为派生查询基础的映射语句
     * @param count         是否仅统计匹配行数
     * @param configuration 当前会话的 MyBatis 配置
     * @param id            派生语句在当前配置中的唯一标识
     */
    private void register(MappedStatement base, boolean count, Configuration configuration, String id) {
        synchronized (configuration) {
            if (!configuration.hasStatement(id, false)) {
                var maps = base.getResultMaps();
                if (projected || count) {
                    Class<?> type = projected ? Map.class : Long.class;
                    maps = List.of(new ResultMap.Builder(configuration, id, type, List.of()).build());
                }
                configuration.addMappedStatement(new MappedStatement.Builder(configuration, id,
                        args -> ((MapperSelectQuery) args).boundSql(base), SqlCommandType.SELECT)
                        .resultMaps(maps).resultOrdered(!count && !projected && base.isResultOrdered()).timeout(base.getTimeout())
                        .fetchSize(base.getFetchSize()).cache(base.getCache()).useCache(base.isUseCache())
                        .flushCacheRequired(base.isFlushCacheRequired()).build());
            }
        }
    }

    /**
     * 将派生查询和绑定值组织为 MyBatis 可执行的 SQL。
     *
     * @param base 作为派生查询基础的映射语句
     * @return 包含参数映射的查询语句
     */
    private BoundSql boundSql(MappedStatement base) {
        Configuration configuration = base.getConfiguration();
        var parameters = new ArrayList<>(original.getParameterMappings());
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            parameters.add(new ParameterMapping.Builder(configuration, "_ddd4j_" + i,
                    Objects.isNull(value) ? Object.class : value.getClass()).build());
        }
        BoundSql result = new BoundSql(configuration, sql.toString(), parameters, this);
        original.getAdditionalParameters().forEach(result::setAdditionalParameter);
        for (int i = 0; i < values.size(); i++) {
            result.setAdditionalParameter("_ddd4j_" + i, values.get(i));
        }
        return result;
    }
}
