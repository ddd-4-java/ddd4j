-- 仅供独立的 H2 内存测试，生产环境由宿主管理迁移。
CREATE TABLE work_config (
    id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '配置主键',
    tenant_id VARCHAR(32) NOT NULL COMMENT '租户标识',
    config_code VARCHAR(64) NOT NULL COMMENT '租户内唯一的配置编码',
    config_value VARCHAR(256) NOT NULL COMMENT '生效配置值',
    parent_id BIGINT DEFAULT NULL COMMENT '可选的父配置主键',
    created_by BIGINT NOT NULL DEFAULT 0 COMMENT '创建者ID',
    created_time TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    updated_by BIGINT NOT NULL DEFAULT 0 COMMENT '最近更新者ID',
    updated_time TIMESTAMP(3) DEFAULT NULL COMMENT '最后更新时间',
    deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记，0未删除，1已删除',
    CONSTRAINT uk_config_tenant_code UNIQUE (tenant_id, config_code)
) COMMENT '租户业务配置';
