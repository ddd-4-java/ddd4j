/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.data.mybatisplus.plugins.observation;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * MyBatis-Plus SQL 执行观测数据。
 *
 * <p>{@code statementId} — MappedStatement 标识
 * <p>{@code sql} — 已执行的 SQL
 * <p>{@code elapsedNanos} — 耗时，单位为纳秒
 * <p>{@code error} — 执行异常，可为空
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class SqlObservation {

    /**
     * 执行 SQL 对应的 MyBatis 映射语句标识。
     */
    private final String statementId;
    /**
     * 本次 SQL 执行的语句文本。
     */
    private final String sql;
    /**
     * SQL 执行耗时，单位为纳秒。
     */
    private final long elapsedNanos;
    /**
     * SQL 执行失败时记录的异常。
     */
    private final Throwable error;

    /**
     * MyBatis-Plus SQL 执行观测数据。
     *
     * @param statementId  MappedStatement 标识
     * @param sql          已执行的 SQL
     * @param elapsedNanos 耗时，单位为纳秒
     * @param error        执行异常，可为空
     */
    @JsonCreator
    public SqlObservation(@JsonProperty("statementId") String statementId,
                          @JsonProperty("sql") String sql,
                          @JsonProperty("elapsedNanos") long elapsedNanos,
                          @JsonProperty("error") Throwable error) {
        this.statementId = statementId;
        this.sql = sql;
        this.elapsedNanos = elapsedNanos;
        this.error = error;
    }

    /**
     * 获取 SQL 执行耗时。
     *
     * @return SQL 执行耗时，单位为毫秒
     */
    public long elapsedMillis() {
        return elapsedNanos / 1_000_000L;
    }

    /**
     * 获取 MyBatis 语句标识。
     *
     * @return MyBatis 语句标识
     */
    @JsonProperty("statementId")
    public String statementId() {
        return statementId;
    }

    /**
     * 获取已执行的 SQL。
     *
     * @return 已执行的 SQL
     */
    @JsonProperty("sql")
    public String sql() {
        return sql;
    }

    /**
     * 获取 SQL 执行耗时。
     *
     * @return SQL 执行耗时，单位为纳秒
     */
    @JsonProperty("elapsedNanos")
    public long elapsedNanos() {
        return elapsedNanos;
    }

    /**
     * 获取执行异常。
     *
     * @return 执行异常；成功时为空
     */
    @JsonProperty("error")
    public Throwable error() {
        return error;
    }

    /**
     * 获取 MyBatis 语句标识。
     *
     * @return MyBatis 语句标识
     */
    public String getStatementId() {
        return statementId;
    }

    /**
     * 获取已执行的 SQL。
     *
     * @return 已执行的 SQL
     */
    public String getSql() {
        return sql;
    }

    /**
     * 获取 SQL 执行耗时。
     *
     * @return SQL 执行耗时，单位为纳秒
     */
    public long getElapsedNanos() {
        return elapsedNanos;
    }

    /**
     * 获取执行异常。
     *
     * @return 执行异常；成功时为空
     */
    public Throwable getError() {
        return error;
    }

    /**
     * 根据<code>statementId</code>、<code>sql</code>、<code>error</code>、<code>elapsedNanos</code>比较对象的值是否相等。
     *
     * @param o 用来比较的另一个对象，允许为空
     * @return 对象满足此实现的相等条件时为真
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SqlObservation)) {
            return false;
        }
        SqlObservation that = (SqlObservation) o;
        return Objects.equals(statementId, that.statementId)
                && Objects.equals(sql, that.sql)
                && elapsedNanos == that.elapsedNanos
                && Objects.equals(error, that.error);
    }

    /**
     * 计算与对象相等条件一致的哈希值。
     *
     * @return 由参与相等比较的状态计算出的哈希值
     */
    @Override
    public int hashCode() {
        int result = 0;
        result = 31 * result + Objects.hashCode(statementId);
        result = 31 * result + Objects.hashCode(sql);
        result = 31 * result + Long.hashCode(elapsedNanos);
        result = 31 * result + Objects.hashCode(error);
        return result;
    }

    /**
     * 生成用于调试和日志的对象描述，包含<code>statementId</code>、<code>sql</code>、<code>elapsedNanos</code>、<code>error</code>。
     *
     * @return 表示当前对象状态的字符串
     */
    @Override
    public String toString() {
        return "SqlObservation[statementId=" + statementId + ", sql=" + sql + ", elapsedNanos=" + elapsedNanos + ", error=" + error + "]";
    }
}
