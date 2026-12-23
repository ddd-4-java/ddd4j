package @@package@@;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;

import java.sql.Connection;
import java.util.regex.Pattern;

/**
 * 统计实际发往数据库的父配置批量读取，避免用填充回调次数代替 SQL 次数。
 *
 * @author PartMe.AI
 */
@Intercepts(@Signature(type = StatementHandler.class, method = "prepare", args = {Connection.class, Integer.class}))
final class SqlCounter implements Interceptor {
    private static final Pattern PARENT_IDS = Pattern.compile("(?i)\\bid\\s+IN\\s*\\(");
    int parentQueries;
    int parentKeys;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        BoundSql sql = ((StatementHandler) invocation.getTarget()).getBoundSql();
        if (PARENT_IDS.matcher(sql.getSql()).find()) {
            parentQueries++;
            parentKeys += sql.getParameterMappings().size();
        }
        return invocation.proceed();
    }
}
