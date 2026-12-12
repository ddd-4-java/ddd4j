package io.ddd4j.data.mybatis.repository;

import lombok.val;
import com.google.common.collect.ImmutableList;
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
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.function.Function;

/** 在原生 selectList 的可见行和 ResultMap 上追加条件与数据库分页，沿用同一个 SqlSession。 */
final class MapperSelectQuery {
    private final SQL sql;
    private final boolean projected;
    private final BoundSql original;
    private final List<Object> values = new ArrayList<>();

    MapperSelectQuery(SqlSession session, BoundSql original, Query<?> query, Function<LambdaCondition, String> column,
                      Function<String, String> domainColumn, long offset, long limit, boolean count,
                      List<LambdaCondition> orders, String defaultOrder) {
        this.original = original;
        String visibleRows = original.getSql().trim();
        if (visibleRows.endsWith(";")) {
            visibleRows = visibleRows.substring(0, visibleRows.length() - 1);
        }
        sql = new SQL().FROM("(" + visibleRows + ") visible_rows");
        projected = Objects.nonNull(query) && query.hasProjections();
        if (projected) {
            int index = 0;
            for (val item : query.getProjections()) {
                String name = Objects.isNull(item.property()) ? "*" : domainColumn.apply(item.property());
                String expression;
                switch (item.kind()) {
                    case COLUMN:
                        expression = name;
                        break;
                    case COUNT:
                        expression = "COUNT(" + name + ")";
                        break;
                    case SUM:
                        expression = "SUM(" + name + ")";
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported projection: " + item.kind());
                }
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
            val alternatives = query.getOrConditions();
            if (!alternatives.isEmpty()) {
                StringJoiner group = new StringJoiner(" OR ", "(", ")");
                for (val condition : alternatives) {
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
        switch (condition.operator()) {
            case "=":
            case "<>":
            case "<":
            case "<=":
            case ">":
            case ">=":
                return name + " " + condition.operator() + " " + bind(value);
            case "LIKE":
            case "NOT_LIKE":
                return name + ("LIKE".equals(condition.operator()) ? " LIKE " : " NOT LIKE ")
                    + bind("%" + value + "%");
            case "LIKE_LEFT":
                return name + " LIKE " + bind("%" + value);
            case "LIKE_RIGHT":
                return name + " LIKE " + bind(value + "%");
            case "IS_NULL":
                return name + " IS NULL";
            case "IS_NOT_NULL":
                return name + " IS NOT NULL";
            case "IN":
            case "NOT_IN": {
                Collection<?> items = (Collection<?>) value;
                boolean in = "IN".equals(condition.operator());
                if (items.isEmpty()) {
                    return in ? "1 = 0" : "1 = 1";
                }
                values.addAll(items);
                return name + (in ? " IN (" : " NOT IN (") + String.join(", ", Collections.nCopies(items.size(), "?")) + ")";
            }
            default:
                throw new IllegalArgumentException("Unsupported query operator: " + condition.operator());
        }
    }

    private String bind(Object value) {
        values.add(value);
        return "?";
    }

    <T> List<T> execute(SqlSession session, MappedStatement base, boolean count) {
        Configuration configuration = session.getConfiguration();
        String id = base.getId() + (projected ? "!aggregateMaps" : count ? "!aggregateCount" : "!aggregateRows");
        if (!configuration.hasStatement(id, false)) {
            register(base, count, configuration, id);
        }
        return session.selectList(id, this);
    }

    private void register(MappedStatement base, boolean count, Configuration configuration, String id) {
        synchronized (configuration) {
            if (!configuration.hasStatement(id, false)) {
                List<ResultMap> maps = base.getResultMaps();
                if (projected || count) {
                    Class<?> type = projected ? Map.class : Long.class;
                    maps = ImmutableList.of(new ResultMap.Builder(configuration, id, type, ImmutableList.of()).build());
                }
                configuration.addMappedStatement(new MappedStatement.Builder(configuration, id,
                        args -> ((MapperSelectQuery) args).boundSql(base), SqlCommandType.SELECT)
                        .resultMaps(maps).resultOrdered(!count && !projected && base.isResultOrdered()).timeout(base.getTimeout())
                        .fetchSize(base.getFetchSize()).cache(base.getCache()).useCache(base.isUseCache())
                        .flushCacheRequired(base.isFlushCacheRequired()).build());
            }
        }
    }

    private BoundSql boundSql(MappedStatement base) {
        Configuration configuration = base.getConfiguration();
        val parameters = new ArrayList<>(original.getParameterMappings());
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
