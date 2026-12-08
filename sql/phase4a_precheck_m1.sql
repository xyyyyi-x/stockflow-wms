-- phase4a 公共迁移 M1 预检（MySQL 5.7）
-- 用法：mysql -h ... -u ... -p DB < phase4a_precheck_m1.sql
-- 判定：
--   1) 计数类查询必须返回 0
--   2) 明细类查询必须返回空结果集
--   3) PENDING 数量仅公共阶段提示，不强制为 0（M2 预占专项才强制策略）
-- 注意：COUNT(*) 永远返回一行，必须看数值，不能按“返回行数”判断。

-- 1. 重复库存业务键（必须为空）
SELECT sku_id, warehouse_id, COUNT(*) AS c
FROM wms_inventory
GROUP BY sku_id, warehouse_id
HAVING c > 1;

-- 2. NULL 业务键/数量（必须为 0）
SELECT COUNT(*) AS null_keys_or_qty
FROM wms_inventory
WHERE sku_id IS NULL OR warehouse_id IS NULL OR quantity IS NULL;

-- 3. 负数库存（必须为 0）
SELECT COUNT(*) AS negative_qty
FROM wms_inventory
WHERE quantity < 0;

-- 4. 数量精度异常（DECIMAL(20,2) 下通常为 0；仍显式检查）
SELECT COUNT(*) AS qty_scale_gt_2
FROM wms_inventory
WHERE quantity <> ROUND(quantity, 2);

-- 5. 库存引用不存在的 SKU / 仓库（必须为 0）
SELECT COUNT(*) AS orphan_inventory
FROM wms_inventory i
LEFT JOIN wms_item_sku s ON s.id = i.sku_id
LEFT JOIN wms_warehouse w ON w.id = i.warehouse_id
WHERE s.id IS NULL OR w.id IS NULL;

-- 6. 出库单号重复（必须为空）
SELECT order_no, COUNT(*) AS c
FROM wms_shipment_order
GROUP BY order_no
HAVING c > 1;

-- 7. 出库单号 NULL/空（必须为 0）
SELECT COUNT(*) AS null_or_empty_order_no
FROM wms_shipment_order
WHERE order_no IS NULL OR TRIM(order_no) = '';

-- 8. 出库单非法状态（必须为 0）：NULL 或不在 -1/0/1
SELECT COUNT(*) AS invalid_shipment_status
FROM wms_shipment_order
WHERE order_status IS NULL OR order_status NOT IN (-1, 0, 1);

-- 9. 出库单状态分布（人工核对）
SELECT order_status, COUNT(*) AS c
FROM wms_shipment_order
GROUP BY order_status;

-- 10. 旧 PENDING 出库单数量（M1 仅提示；M2 才要求清零/显式迁移）
SELECT COUNT(*) AS pending_shipments
FROM wms_shipment_order
WHERE order_status = 0;

-- 11. SQL mode（人工核对，避免静默截断）
SELECT @@sql_mode AS sql_mode;

-- 12. 现有列定义（人工核对，不能只看列名）
SELECT table_name, column_name, is_nullable, column_type, column_default
FROM information_schema.columns
WHERE table_schema = DATABASE()
  AND table_name IN ('wms_inventory', 'wms_shipment_order')
ORDER BY table_name, ordinal_position;

-- 13. 现有索引定义（人工核对，不能只看索引名）
SELECT table_name, index_name, non_unique, seq_in_index, column_name
FROM information_schema.statistics
WHERE table_schema = DATABASE()
  AND table_name IN ('wms_inventory', 'wms_shipment_order')
ORDER BY table_name, index_name, seq_in_index;

-- 14. 入库单号重复（M1 不加唯一索引；人工登记）
SELECT order_no, COUNT(*) AS c
FROM wms_receipt_order
GROUP BY order_no
HAVING c > 1;
