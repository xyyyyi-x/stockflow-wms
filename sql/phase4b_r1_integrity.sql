-- 公共基础整改 R1：库存与基础资料引用完整性
-- 前置：precheck 无孤儿库存（sku_id/warehouse_id 均存在）
-- 作用：防止并发删除基础资料后产生孤儿库存；服务层检查 + 数据库外键双保险。
ALTER TABLE wms_inventory
  ADD CONSTRAINT fk_inventory_sku
    FOREIGN KEY (sku_id) REFERENCES wms_item_sku (id),
  ADD CONSTRAINT fk_inventory_warehouse
    FOREIGN KEY (warehouse_id) REFERENCES wms_warehouse (id);
