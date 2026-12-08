-- M2：S1-Core 预占专项迁移（MySQL 5.7）
-- 前置：M1 已应用；phase4b_migration_gate.sh m2 预检通过；PENDING 出库单为 0。
ALTER TABLE wms_inventory
  ADD COLUMN reserved_quantity DECIMAL(20,2) NOT NULL DEFAULT 0.00 AFTER quantity;

CREATE TABLE wms_inventory_reservation_log (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  order_no VARCHAR(22) NOT NULL,
  detail_id BIGINT NOT NULL,
  sku_id BIGINT NOT NULL,
  warehouse_id BIGINT NOT NULL,
  operation TINYINT NOT NULL COMMENT '1 reserve, 2 release, 3 consume',
  quantity DECIMAL(20,2) NOT NULL,
  reserved_before DECIMAL(20,2) NOT NULL,
  reserved_after DECIMAL(20,2) NOT NULL,
  create_by VARCHAR(64) NULL,
  create_time DATETIME(3) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_detail_operation (detail_id, operation),
  KEY idx_order (order_id),
  KEY idx_sku_wh (sku_id, warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='库存预占/释放/核销日志';
