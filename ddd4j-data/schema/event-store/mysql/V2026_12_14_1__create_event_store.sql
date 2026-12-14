CREATE TABLE IF NOT EXISTS DDD4J_EVENT_STORE
(
    `tenant_id`
    VARCHAR
(
    32
) NOT NULL COMMENT '租户标识，无租户历史使用保留分区',
    `id` BIGINT NOT NULL COMMENT '事件行雪花标识',
    `aggregate_type` VARCHAR
(
    255
) NOT NULL COMMENT '聚合类型',
    `aggregate_id` VARCHAR
(
    255
) NOT NULL COMMENT '带有类型前缀的聚合标识',
    `version` BIGINT NOT NULL COMMENT '租户内聚合流版本，从 1 递增',
    `position` BIGINT NOT NULL COMMENT '跨租户唯一的全局读取位置',
    `event_type` VARCHAR
(
    512
) NOT NULL COMMENT '领域事件类型全名',
    `event_id` VARCHAR
(
    64
) COMMENT '事件标识',
    `correlation_id` VARCHAR
(
    64
) COMMENT '关联事件标识',
    `causation_id` VARCHAR
(
    64
) COMMENT '因果事件标识',
    `payload` TEXT NOT NULL COMMENT '序列化的事件载荷',
    `timestamp` TIMESTAMP
(
    6
) NOT NULL COMMENT '事件发生时间，UTC',
    `created_by` BIGINT DEFAULT 0 NOT NULL COMMENT '创建者 ID',
    `created_time` DATETIME
(
    3
) NOT NULL COMMENT '创建时间，UTC',
    `updated_by` BIGINT DEFAULT 0 NOT NULL COMMENT '更新者 ID，历史只追加',
    `updated_time` DATETIME
(
    3
) NULL COMMENT '更新时间，历史只追加',
    `deleted` TINYINT DEFAULT 0 NOT NULL COMMENT '保留审计标记，事件不可逻辑删除',
    PRIMARY KEY
(
    tenant_id,
    id
),
    CONSTRAINT uk_event_store_stream_version UNIQUE
(
    tenant_id,
    aggregate_type,
    aggregate_id,
    version
),
    CONSTRAINT uk_position UNIQUE
(
    position
)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE =utf8mb4_bin COMMENT='领域事件历史';
