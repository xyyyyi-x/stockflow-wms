package com.ruoyi.test.common;

import com.ruoyi.wms.domain.bo.CheckOrderBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.bo.MovementOrderBo;
import com.ruoyi.wms.domain.bo.MovementOrderDetailBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderDetailBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.service.CheckOrderService;
import com.ruoyi.wms.service.MovementOrderService;
import com.ruoyi.wms.service.ReceiptOrderService;
import com.ruoyi.wms.service.ShipmentOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 改造后的原业务主流程回归：入库/出库/移库/盘库/流水。
 */
@Tag("dev")
class BaselineRegressionCommonTest extends CommonTestBase {

    @Autowired
    private ReceiptOrderService receiptOrderService;
    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private CheckOrderService checkOrderService;

    @Test
    @DisplayName("入库→出库→移库→盘库 主流程回归")
    void baselineFlowsStillWork() {
        // 1. 入库 10
        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-BASE-RECEIPT-1");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        receipt.setOrderStatus(1);
        receipt.setDetails(List.of(receiptDetail(SKU1, WH1, "10")));
        receiptOrderService.receive(receipt);

        assertQty("10", WH1, SKU1);
        assertEquals(1, historyCount(1));
        assertHistory("T-BASE-RECEIPT-1", WH1, SKU1, "10", "0", "10");

        // 2. 出库 4
        ShipmentOrderBo shipment = new ShipmentOrderBo();
        shipment.setOrderNo("T-BASE-SHIPMENT-1");
        shipment.setOptType(2L);
        shipment.setWarehouseId(WH1);
        shipment.setOrderStatus(1);
        shipment.setDetails(List.of(shipmentDetail(SKU1, WH1, "4")));
        shipmentOrderService.shipment(shipment);

        assertQty("6", WH1, SKU1);
        assertEquals(2, historyCount(null));
        assertHistory("T-BASE-SHIPMENT-1", WH1, SKU1, "-4", "10", "6");

        // 3. 移库 2：WH1 -> WH2
        MovementOrderBo movement = new MovementOrderBo();
        movement.setOrderNo("T-BASE-MOVE-1");
        movement.setSourceWarehouseId(WH1);
        movement.setTargetWarehouseId(WH2);
        movement.setOrderStatus(1);
        MovementOrderDetailBo moveDetail = new MovementOrderDetailBo();
        moveDetail.setSkuId(SKU1);
        moveDetail.setQuantity(new BigDecimal("2"));
        moveDetail.setSourceWarehouseId(WH1);
        moveDetail.setTargetWarehouseId(WH2);
        movement.setDetails(List.of(moveDetail));
        movementOrderService.move(movement);

        assertQty("4", WH1, SKU1);
        assertQty("2", WH2, SKU1);
        assertEquals(4, historyCount(null));
        assertHistory("T-BASE-MOVE-1", WH1, SKU1, "-2", "6", "4");
        assertHistory("T-BASE-MOVE-1", WH2, SKU1, "2", "0", "2");

        // 4. 盘库 WH1：账面 4 -> 3
        CheckOrderBo check = new CheckOrderBo();
        check.setOrderNo("T-BASE-CHECK-1");
        check.setWarehouseId(WH1);
        check.setOrderStatus(1);
        CheckOrderDetailBo checkDetail = new CheckOrderDetailBo();
        checkDetail.setSkuId(SKU1);
        checkDetail.setWarehouseId(WH1);
        checkDetail.setQuantity(new BigDecimal("4"));
        checkDetail.setCheckQuantity(new BigDecimal("3"));
        check.setDetails(List.of(checkDetail));
        checkOrderService.check(check);

        assertQty("3", WH1, SKU1);
        assertEquals(5, historyCount(null));
        assertHistory("T-BASE-CHECK-1", WH1, SKU1, "-1", "4", "3");
    }

    private void assertHistory(String orderNo, long warehouseId, long skuId,
                               String qty, String before, String after) {
        var row = jdbc.queryForMap(
            "SELECT quantity,before_quantity,after_quantity FROM wms_inventory_history " +
                "WHERE order_no=? AND warehouse_id=? AND sku_id=? ORDER BY id DESC LIMIT 1",
            orderNo, warehouseId, skuId);
        assertEquals(0, new BigDecimal(qty)
            .compareTo((BigDecimal) row.get("quantity")), "history qty");
        assertEquals(0, new BigDecimal(before)
            .compareTo((BigDecimal) row.get("before_quantity")), "history before");
        assertEquals(0, new BigDecimal(after)
            .compareTo((BigDecimal) row.get("after_quantity")), "history after");
    }

    private ReceiptOrderDetailBo receiptDetail(long skuId, long warehouseId, String qty) {
        ReceiptOrderDetailBo bo = new ReceiptOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new BigDecimal(qty));
        return bo;
    }

    private ShipmentOrderDetailBo shipmentDetail(long skuId, long warehouseId, String qty) {
        ShipmentOrderDetailBo bo = new ShipmentOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new BigDecimal(qty));
        return bo;
    }

    private void assertQty(String expected, long warehouseId, long skuId) {
        BigDecimal actual = jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, warehouseId, skuId);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }

    private long historyCount(Integer orderType) {
        Long count;
        if (orderType == null) {
            count = jdbc.queryForObject("SELECT COUNT(*) FROM wms_inventory_history", Long.class);
        } else {
            count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_inventory_history WHERE order_type=?",
                Long.class, orderType);
        }
        return count == null ? 0 : count;
    }
}
