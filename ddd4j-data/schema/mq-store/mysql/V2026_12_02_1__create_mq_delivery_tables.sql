-- DDD4J 可靠投递表。仅新增框架消息表，不修改既有业务表字段。
CREATE TABLE IF NOT EXISTS ddd4j_mq_outbox (
    message_id VARCHAR(128) NOT NULL COMMENT '稳定消息标识，与 IntegrationEvent eventId 一致',
    destination VARCHAR(512) NOT NULL COMMENT 'Broker 目标主题或地址',
    payload TEXT NOT NULL COMMENT '版本化 IntegrationEvent JSON 载荷',
    headers TEXT NULL COMMENT '消息头 JSON，包含租户与因果元数据',
    status VARCHAR(16) NOT NULL COMMENT 'PENDING/LEASED/PUBLISHED/DEAD',
    available_at TIMESTAMP(6) NOT NULL COMMENT '下一次允许领取投递的时间',
    lease_owner VARCHAR(128) NULL COMMENT '当前领取实例标识',
    lease_until TIMESTAMP(6) NULL COMMENT '当前租约过期时间',
    attempts INT NOT NULL DEFAULT 0 COMMENT '累计领取投递次数',
    last_error TEXT NULL COMMENT '最近一次投递失败诊断',
    published_at TIMESTAMP(6) NULL COMMENT 'Broker 确认发布时间',
    PRIMARY KEY (message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='DDD4J Outbox 可靠投递记录';

CREATE INDEX idx_ddd4j_mq_outbox_dispatch
    ON ddd4j_mq_outbox (status, available_at, message_id);

CREATE TABLE IF NOT EXISTS ddd4j_mq_inbox (
    consumer_id VARCHAR(128) NOT NULL COMMENT '稳定消费者标识',
    message_id VARCHAR(128) NOT NULL COMMENT '生产端稳定消息标识',
    processed_at TIMESTAMP(6) NOT NULL COMMENT '首次消费处理时间',
    PRIMARY KEY (consumer_id, message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='DDD4J Inbox 消费去重记录';
