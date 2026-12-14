package io.ddd4j.data.jpa.entity;

/**
 * 含租户与逻辑删除标记的持久化行。表的主键和租户是否可空由具体映射决定。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TenantAuditedRow {

    /**
     * 读取租户标识，消息表允许没有租户的系统消息。
     *
     * @return 租户标识
     */
    String getTenantId();

    /**
     * 读取逻辑删除标记。
     *
     * @return 0 表示有效，1 表示已删除
     */
    byte getDeleted();
}
