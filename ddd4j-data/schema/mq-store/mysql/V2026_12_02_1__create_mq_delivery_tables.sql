CREATE TABLE `ddd4j_mq_outbox`
(
    `id`                BIGINT       NOT NULL AUTO_INCREMENT COMMENT '待投递记录ID',
    `tenant_id`         VARCHAR(32)           DEFAULT NULL COMMENT '消息所属租户ID，系统级消息为空',
    `msg_id`            VARCHAR(128) NOT NULL COMMENT '全局唯一的稳定消息标识',
    `destination`       VARCHAR(512) NOT NULL COMMENT 'Broker 目标主题或地址',
    `message_body`      MEDIUMTEXT   NOT NULL COMMENT '集成事件消息体',
    `message_headers`   MEDIUMTEXT COMMENT '消息头 JSON，包含租户及因果元数据',
    `status`            TINYINT      NOT NULL DEFAULT 0 COMMENT '投递状态：0 待投递，1 已领取，2 已发布，3 已终止',
    `attempt_count`     INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '累计领取次数，含首次领取',
    `next_retry_time`   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '首次可投递或下次重试时间',
    `lease_owner`       VARCHAR(128)          DEFAULT NULL COMMENT '当前租约持有者标识',
    `lease_expire_time` DATETIME(3) DEFAULT NULL COMMENT '当前租约到期时间',
    `error_msg`         TEXT COMMENT '最近一次投递失败原因',
    `published_time`    DATETIME(3) DEFAULT NULL COMMENT 'Broker 确认发布时间',
    `created_by`        BIGINT       NOT NULL DEFAULT 0 COMMENT '创建者ID',
    `created_time`      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间',
    `updated_by`        BIGINT       NOT NULL DEFAULT 0 COMMENT '最近更新者ID',
    `updated_time`      DATETIME(3) DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '记录最后更新时间',
    `deleted`           TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除标记（0:未删除,1:已删除）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_outbox_msg` (`msg_id`),
    KEY                 `idx_outbox_status_retry` (`status`, `deleted`, `next_retry_time`, `msg_id`),
    KEY                 `idx_outbox_status_lease` (`status`, `deleted`, `lease_expire_time`),
    KEY                 `idx_outbox_tenant_time` (`tenant_id`, `created_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='待投递集成消息';

CREATE TABLE `ddd4j_mq_inbox`
(
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '消费去重记录ID',
    `tenant_id`      VARCHAR(32)           DEFAULT NULL COMMENT '消费事务所属租户ID，系统级消费为空',
    `consumer_id`    VARCHAR(128) NOT NULL COMMENT '稳定消费者标识',
    `msg_id`         VARCHAR(128) NOT NULL COMMENT '生产端全局消息标识',
    `processed_time` DATETIME(3) NOT NULL COMMENT '首次消费处理时间',
    `created_by`     BIGINT       NOT NULL DEFAULT 0 COMMENT '创建者ID',
    `created_time`   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间',
    `updated_by`     BIGINT       NOT NULL DEFAULT 0 COMMENT '最近更新者ID',
    `updated_time`   DATETIME(3) DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '记录最后更新时间',
    `deleted`        TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除标记（0:未删除,1:已删除）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_inbox_consumer_msg` (`consumer_id`, `msg_id`),
    KEY              `idx_inbox_tenant_time` (`tenant_id`, `processed_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='已消费消息去重记录';
