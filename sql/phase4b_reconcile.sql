-- S1-Core 预占聚合对账：任何返回行都是差异
-- 1) reserved_quantity 必须等于所有合法 PENDING 出库单明细之和；
--    同时检查 reserved<0、quantity<reserved。
SELECT i.sku_id, i.warehouse_id, i.reserved_quantity,
       COALESCE(p.pending_qty, 0) AS pending_qty
FROM wms_inventory i
LEFT JOIN (
  SELECT d.sku_id, d.warehouse_id, SUM(d.quantity) AS pending_qty
  FROM wms_shipment_order_detail d
  JOIN wms_shipment_order o ON o.id = d.order_id AND o.order_status = 0
  GROUP BY d.sku_id, d.warehouse_id
) p ON p.sku_id = i.sku_id AND p.warehouse_id = i.warehouse_id
WHERE i.reserved_quantity <> COALESCE(p.pending_qty, 0)
   OR i.reserved_quantity < 0
   OR i.quantity < i.reserved_quantity;

-- 2) PENDING 明细没有对应库存行
SELECT d.id, d.order_id, d.sku_id, d.warehouse_id, d.quantity
FROM wms_shipment_order_detail d
JOIN wms_shipment_order o ON o.id = d.order_id AND o.order_status = 0
LEFT JOIN wms_inventory i
  ON i.sku_id = d.sku_id AND i.warehouse_id = d.warehouse_id
WHERE i.id IS NULL;

-- 3) FINISH/INVALID 单残留的预占日志不应影响 reserved（reserved 只由 PENDING 聚合）；
--    若第 1 条已通过，这里仅输出最近日志用于人工核对。
SELECT order_no, operation, quantity, reserved_before, reserved_after
FROM wms_inventory_reservation_log
ORDER BY id DESC
LIMIT 20;
