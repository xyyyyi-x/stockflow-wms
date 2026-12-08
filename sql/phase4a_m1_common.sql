-- phase4a 公共迁移 M1（MySQL 5.7，S1-Core 与 Fallback 共用）
-- 前置：phase4a_precheck_m1.sql 计数为 0、明细为空；已备份；已停止业务写入。
-- 注意：MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS；执行器先查 information_schema，已存在则跳过。
-- 注意：DDL 隐式提交，迁移不是单事务；分步执行并校验。

ALTER TABLE wms_inventory
  MODIFY COLUMN sku_id BIGINT NOT NULL,
  MODIFY COLUMN warehouse_id BIGINT NOT NULL,
  MODIFY COLUMN quantity DECIMAL(20,2) NOT NULL DEFAULT 0.00,
  ADD UNIQUE KEY uk_sku_warehouse (sku_id, warehouse_id);

ALTER TABLE wms_shipment_order
  MODIFY COLUMN order_no VARCHAR(22) NOT NULL,
  MODIFY COLUMN order_status TINYINT NOT NULL DEFAULT 0,
  ADD UNIQUE KEY uk_shipment_order_no (order_no);

-- 迁移后校验
SHOW CREATE TABLE wms_inventory;
SHOW CREATE TABLE wms_shipment_order;
SHOW INDEX FROM wms_inventory;
SHOW INDEX FROM wms_shipment_order;

SELECT COUNT(*) AS inventory_rows,
       SUM(CASE WHEN sku_id IS NULL OR warehouse_id IS NULL THEN 1 ELSE 0 END) AS null_keys,
       SUM(CASE WHEN quantity < 0 THEN 1 ELSE 0 END) AS negative_qty
FROM wms_inventory;

SELECT COUNT(*) AS shipment_rows,
       SUM(CASE WHEN order_no IS NULL OR TRIM(order_no) = '' THEN 1 ELSE 0 END) AS empty_order_no,
       SUM(CASE WHEN order_status IS NULL OR order_status NOT IN (-1,0,1) THEN 1 ELSE 0 END) AS invalid_status
FROM wms_shipment_order;
