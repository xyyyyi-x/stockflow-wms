package com.ruoyi.test.common;

import com.ruoyi.wms.domain.bo.BaseOrderDetailBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;

/**
 * 公共基础测试基类：真实 MySQL（wms_test）+ 隔离 Redis DB 15。
 * 不使用测试事务包裹，保证 Service 的 @Transactional 真正提交/回滚。
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class CommonTestBase {

    protected static final long WH1 = 9001L;
    protected static final long WH2 = 9002L;
    protected static final long ITEM1 = 9101L;
    protected static final long ITEM2 = 9102L;
    protected static final long SKU1 = 9201L;
    protected static final long SKU2 = 9202L;

    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void resetAndSeed() {
        // 安全门禁：拒绝 wms_dev / wms_verify / 其他项目库
        TestDatabaseGuard.assertSafe(jdbc);
        Integer logTable = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() "
                + "AND table_name='wms_inventory_reservation_log'", Integer.class);
        if (logTable != null && logTable > 0) {
            jdbc.execute("DELETE FROM wms_inventory_reservation_log");
        }
        // 按外键依赖顺序清理：库存先于 SKU/仓库；不修改连接级 FOREIGN_KEY_CHECKS
        for (String table : new String[]{
            "wms_inventory_history",
            "wms_inventory",
            "wms_shipment_order_detail",
            "wms_shipment_order",
            "wms_receipt_order_detail",
            "wms_receipt_order",
            "wms_movement_order_detail",
            "wms_movement_order",
            "wms_check_order_detail",
            "wms_check_order",
            "wms_item_sku",
            "wms_item",
            "wms_warehouse"
        }) {
            jdbc.execute("DELETE FROM " + table);
        }

        jdbc.update("INSERT INTO wms_warehouse (id, warehouse_code, warehouse_name, order_num) VALUES (?,?,?,?)",
            WH1, "TWH1", "测试仓1", 1);
        jdbc.update("INSERT INTO wms_warehouse (id, warehouse_code, warehouse_name, order_num) VALUES (?,?,?,?)",
            WH2, "TWH2", "测试仓2", 2);
        jdbc.update("INSERT INTO wms_item (id, item_name, item_category, unit) VALUES (?,?,?,?)",
            ITEM1, "测试物料1", "1", "pcs");
        jdbc.update("INSERT INTO wms_item (id, item_name, item_category, unit) VALUES (?,?,?,?)",
            ITEM2, "测试物料2", "1", "pcs");
        jdbc.update("INSERT INTO wms_item_sku (id, sku_name, item_id, sku_code) VALUES (?,?,?,?)",
            SKU1, "测试SKU1", ITEM1, "TSKU1");
        jdbc.update("INSERT INTO wms_item_sku (id, sku_name, item_id, sku_code) VALUES (?,?,?,?)",
            SKU2, "测试SKU2", ITEM2, "TSKU2");
    }

    protected BaseOrderDetailBo detail(long warehouseId, long skuId, String quantity) {
        BaseOrderDetailBo bo = new BaseOrderDetailBo();
        bo.setWarehouseId(warehouseId);
        bo.setSkuId(skuId);
        bo.setQuantity(new BigDecimal(quantity));
        return bo;
    }

    protected CheckOrderDetailBo checkDetail(long warehouseId, long skuId,
                                             String bookQuantity, String checkQuantity) {
        CheckOrderDetailBo bo = new CheckOrderDetailBo();
        bo.setWarehouseId(warehouseId);
        bo.setSkuId(skuId);
        bo.setQuantity(new BigDecimal(bookQuantity));
        bo.setCheckQuantity(new BigDecimal(checkQuantity));
        return bo;
    }

    protected BigDecimal inventoryQuantity(long warehouseId, long skuId) {
        return jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, warehouseId, skuId);
    }

    protected int inventoryRowCount(long warehouseId, long skuId) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            Integer.class, warehouseId, skuId);
        return count == null ? 0 : count;
    }

    protected void insertInventory(long warehouseId, long skuId, String quantity) {
        jdbc.update("INSERT INTO wms_inventory (sku_id, warehouse_id, quantity, create_time) VALUES (?,?,?,NOW(3))",
            skuId, warehouseId, new BigDecimal(quantity));
    }

    protected long count(String table) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return n == null ? 0 : n;
    }
}
