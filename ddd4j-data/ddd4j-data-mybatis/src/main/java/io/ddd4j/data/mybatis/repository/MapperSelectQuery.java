package io.ddd4j.data.mybatis.repository;

import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import org.apache.ibatis.jdbc.SQL;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.mapping.ResultMap;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;

import org.apache.ibatis.exceptions.PersistenceException;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;

/** 在原生 selectList 的可见行和 ResultMap 上追加条件与数据库分页，沿用同一个 SqlSession。 */
final class MapperSelectQuery {
    private final SQL sql;
    private final BoundSql original;
    private final List<Object> values = new ArrayList<>();

    MapperSelectQuery(SqlSession session, BoundSql original, Query<?> query, Function<LambdaCondition, String> column, long offset, long limit,
                      boolean count, List<LambdaCondition> orders, String defaultOrder) {
        this.original = original;
        String visibleRows = original.getSql().strip();
        if (visibleRows.endsWith(";")) {
            visibleRows = visibleRows.substring(0, visibleRows.length() - 1);
        }
        sql = new SQL().SELECT(count ? "COUNT(*)" : "visible_rows.*").FROM("(" + visibleRows + ") visible_rows");
        if (Objects.nonNull(query)) {
            if (query.hasGroupBy() || query.hasSelect() || Objects.nonNull(query.getHaving())) {
                throw new UnsupportedOperationException("Bind grouped or projected queries through the business Mapper");
            }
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

    private String bind(Object value) {
        values.add(value);
        return "?";
    }

    <T> List<T> execute(SqlSession session, MappedStatement base, boolean count) {
        Configuration configuration = session.getConfiguration();
        String id = base.getId() + (count ? "!aggregateCount" : "!aggregateRows");
        if (!configuration.hasStatement(id, false)) {
            register(base, count, configuration, id);
        }
        return session.selectList(id, this);
    }

    private static void register(MappedStatement base, boolean count, Configuration configuration, String id) {
        synchronized (configuration) {
            if (!configuration.hasStatement(id, false)) {
                var maps = count ? List.of(new ResultMap.Builder(configuration, id, Long.class, List.of()).build())
                        : base.getResultMaps();
                configuration.addMappedStatement(new MappedStatement.Builder(configuration, id,
                        args -> ((MapperSelectQuery) args).boundSql(base), SqlCommandType.SELECT)
                        .resultMaps(maps).resultOrdered(!count && base.isResultOrdered()).timeout(base.getTimeout())
                        .fetchSize(base.getFetchSize()).cache(base.getCache()).useCache(base.isUseCache())
                        .flushCacheRequired(base.isFlushCacheRequired()).build());
            }
        }
    }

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
