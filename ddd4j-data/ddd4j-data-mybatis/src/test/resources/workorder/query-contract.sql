CREATE TABLE work_config
(
    id           BIGINT PRIMARY KEY COMMENT '配置ID',
    tenant_id    VARCHAR(32) NOT NULL COMMENT '租户ID',
    config_code  VARCHAR(32) NOT NULL COMMENT '配置编码',
    config_value VARCHAR(32) NOT NULL COMMENT '配置值',
    deleted      TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除标记'
) COMMENT='工单配置回归夹具';
CREATE TABLE work_technician
(
    id             BIGINT PRIMARY KEY COMMENT '技师ID',
    tenant_id      VARCHAR(32) NOT NULL COMMENT '租户ID',
    shop_id        BIGINT      NOT NULL COMMENT '门店ID',
    appointment_id BIGINT      NOT NULL COMMENT '预约ID',
    deleted        TINYINT     NOT NULL DEFAULT 0 COMMENT '逻辑删除标记'
) COMMENT='工单技师回归夹具';
CREATE TABLE work_appointment
(
    id        BIGINT PRIMARY KEY COMMENT '预约ID',
    tenant_id VARCHAR(32) NOT NULL COMMENT '租户ID',
    title     VARCHAR(32) NOT NULL COMMENT '预约名称'
) COMMENT='工单预约回归夹具';
INSERT INTO work_config
VALUES (1, 'a', 'decoy', 'unused', 0),
       (2, 'b', 'dispatch', 'foreign', 0),
       (3, 'a', 'dispatch', 'initial', 0),
       (4, 'a', 'retired', 'hidden', 1);
INSERT INTO work_technician
VALUES (1, 'a', 8, 11, 0),
       (2, 'b', 8, 22, 0),
       (3, 'a', 8, 33, 0),
       (4, 'a', 8, 44, 0),
       (5, 'a', 7, 55, 0),
       (6, 'a', 8, 66, 0),
       (7, 'a', 8, 77, 1);
INSERT INTO work_appointment
VALUES (11, 'a', 'one'),
       (22, 'b', 'foreign'),
       (33, 'a', 'three'),
       (44, 'a', 'four'),
       (55, 'a', 'other'),
       (66, 'a', 'six');
