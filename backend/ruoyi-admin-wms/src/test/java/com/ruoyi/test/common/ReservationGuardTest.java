package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.domain.bo.CheckOrderBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.bo.MovementOrderBo;
import com.ruoyi.wms.domain.bo.MovementOrderDetailBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderDetailBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.service.CheckOrderService;
import com.ruoyi.wms.service.InventoryService;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * S1-Core 其他库存路径：移库不能用预占、盘库不能低于预占、入库不覆盖预占。
 */
@Tag("dev")
class ReservationGuardTest extends CommonTestBase {

    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private CheckOrderService checkOrderService;
    @Autowired
    private ReceiptOrderService receiptOrderService;

    @Test
    @DisplayName("移库只能使用未预占库存")
    void movementCannotUseReserved() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        createShipment("T-GUARD-RESERVE", "8");

        // 可用=2，移 3 失败，移 2 成功
        MovementOrderBo fail = movement("T-GUARD-MOVE-FAIL", "3");
        assertThrows(ServiceException.class, () -> movementOrderService.move(fail));
        assertQty("10", quantity(WH1, SKU1));

        MovementOrderBo ok = movement("T-GUARD-MOVE-OK", "2");
        movementOrderService.move(ok);
        assertQty("8", quantity(WH1, SKU1));
        assertQty("2", quantity(WH2, SKU1));
        assertQty("8", reserved(WH1, SKU1));
    }

    @Test
    @DisplayName("表头/明细仓库不一致：入库/移库/盘库均拒绝")
    void headerDetailMismatchRejected() {
        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-GUARD-BAD-RECEIPT");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        ReceiptOrderDetailBo rd = new ReceiptOrderDetailBo();
        rd.setSkuId(SKU1);
        rd.setWarehouseId(WH2);
        rd.setQuantity(BigDecimal.ONE);
        receipt.setDetails(List.of(rd));
        assertThrows(ServiceException.class, () -> receiptOrderService.insertByBo(receipt));

        MovementOrderBo movement = movement("T-GUARD-BAD-MOVE", "1");
        movement.getDetails().get(0).setSourceWarehouseId(WH2);
        assertThrows(ServiceException.class, () -> movementOrderService.insertByBo(movement));

        CheckOrderBo check = new CheckOrderBo();
        check.setOrderNo("T-GUARD-BAD-CHECK");
        check.setWarehouseId(WH1);
        CheckOrderDetailBo cd = checkDetail(WH2, SKU1, "0", "1");
        check.setDetails(List.of(cd));
        assertThrows(ServiceException.class, () -> checkOrderService.insertByBo(check));
    }

    @Test
    @DisplayName("服务端计算表头汇总数量，客户端审计字段不生效")
    void totalQuantityComputedAndAuditIgnored() {
        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-GUARD-TOTAL");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        receipt.setCreateBy("hacker");
        ReceiptOrderDetailBo d1 = new ReceiptOrderDetailBo();
        d1.setSkuId(SKU1);
        d1.setWarehouseId(WH1);
        d1.setQuantity(new BigDecimal("2"));
        ReceiptOrderDetailBo d2 = new ReceiptOrderDetailBo();
        d2.setSkuId(SKU2);
        d2.setWarehouseId(WH1);
        d2.setQuantity(new BigDecimal("3"));
        receipt.setDetails(List.of(d1, d2));
        receiptOrderService.insertByBo(receipt);

        assertEquals(0, new BigDecimal("5").compareTo(jdbc.queryForObject(
            "SELECT total_quantity FROM wms_receipt_order WHERE order_no='T-GUARD-TOTAL'",
            BigDecimal.class)));
        String createBy = jdbc.queryForObject(
            "SELECT create_by FROM wms_receipt_order WHERE order_no='T-GUARD-TOTAL'", String.class);
        assertTrue(createBy == null || !"hacker".equals(createBy));
    }

    @Test
    @DisplayName("盘库目标不能低于当前预占")
    void checkCannotGoBelowReserved() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        createShipment("T-GUARD-CHECK", "4");

        CheckOrderBo create = new CheckOrderBo();
        create.setOrderNo("T-GUARD-CHECK-ORDER");
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        create.setDetails(List.of(checkDetail(WH1, SKU1, "10", "3")));
        checkOrderService.insertByBo(create);

        CheckOrderBo run = new CheckOrderBo();
        run.setId(create.getId());
        run.setOrderNo("T-GUARD-CHECK-ORDER");
        run.setWarehouseId(WH1);
        run.setOrderStatus(1);
        run.setDetails(List.of(checkDetail(WH1, SKU1, "10", "3")));
        assertThrows(ServiceException.class, () -> checkOrderService.check(run));

        assertQty("10", quantity(WH1, SKU1));
        assertQty("4", reserved(WH1, SKU1));
        assertEquals(0, jdbc.queryForObject(
            "SELECT order_status FROM wms_check_order WHERE order_no='T-GUARD-CHECK-ORDER'",
            Integer.class));
    }

    @Test
    @DisplayName("入库只增加 quantity，不覆盖 reserved")
    void receiptDoesNotOverwriteReserved() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        createShipment("T-GUARD-RECEIPT", "4");

        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-GUARD-RECEIPT-ORDER");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        receipt.setOrderStatus(1);
        ReceiptOrderDetailBo d = new ReceiptOrderDetailBo();
        d.setSkuId(SKU1);
        d.setWarehouseId(WH1);
        d.setQuantity(new BigDecimal("5"));
        receipt.setDetails(List.of(d));
        receiptOrderService.receive(receipt);

        assertQty("15", quantity(WH1, SKU1));
        assertQty("4", reserved(WH1, SKU1));
    }

    private Long createShipment(String orderNo, String qty) {
        ShipmentOrderBo bo = new ShipmentOrderBo();
        bo.setOrderNo(orderNo);
        bo.setOptType(2L);
        bo.setWarehouseId(WH1);
        bo.setOrderStatus(0);
        ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
        d.setSkuId(SKU1);
        d.setWarehouseId(WH1);
        d.setQuantity(new BigDecimal(qty));
        bo.setDetails(List.of(d));
        return shipmentOrderService.insertByBo(bo);
    }

    private MovementOrderBo movement(String orderNo, String qty) {
        MovementOrderBo bo = new MovementOrderBo();
        bo.setOrderNo(orderNo);
        bo.setSourceWarehouseId(WH1);
        bo.setTargetWarehouseId(WH2);
        bo.setOrderStatus(1);
        MovementOrderDetailBo d = new MovementOrderDetailBo();
        d.setSkuId(SKU1);
        d.setQuantity(new BigDecimal(qty));
        d.setSourceWarehouseId(WH1);
        d.setTargetWarehouseId(WH2);
        bo.setDetails(List.of(d));
        return bo;
    }

    @Override
    protected CheckOrderDetailBo checkDetail(long warehouseId, long skuId,
                                             String book, String target) {
        CheckOrderDetailBo bo = new CheckOrderDetailBo();
        bo.setWarehouseId(warehouseId);
        bo.setSkuId(skuId);
        bo.setQuantity(new BigDecimal(book));
        bo.setCheckQuantity(new BigDecimal(target));
        return bo;
    }

    private BigDecimal quantity(long warehouseId, long skuId) {
        return jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, warehouseId, skuId);
    }

    private BigDecimal reserved(long warehouseId, long skuId) {
        return jdbc.queryForObject(
            "SELECT reserved_quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, warehouseId, skuId);
    }

    private void assertQty(String expected, BigDecimal actual) {
        assertTrue(actual != null);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
