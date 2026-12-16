ALTER TABLE trade_order
    ADD COLUMN payment_key_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '首次支付确认幂等键的 SHA-256 摘要，历史订单未知时为空',
    ADD COLUMN payment_confirmed_by BIGINT DEFAULT NULL COMMENT '首次支付确认的操作人，系统操作为 0，历史未知时为空',
    ADD COLUMN payment_confirmed_time DATETIME(3) DEFAULT NULL COMMENT '首次支付确认时保存的更新审计时间，历史未知时为空';
