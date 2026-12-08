package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.service.InventoryService;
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
 * S1-Core 预占主闭环：创建预占、取消释放、确认核销、直接出库、预占日志、聚合对账。
 * 仅在 M2 测试库（wms_s1_test）运行。
 */
@Tag("dev")
class ReservationCoreTest extends CommonTestBase {

    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private InventoryService inventoryService;

    @Test
    @DisplayName("创建 PENDING 即预占：quantity 不变，reserved 增加")
    void createReserves() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-CREATE", "4");

        assertEquals(0, orderStatus(id));
        assertQty("10", inventoryQuantity(WH1, SKU1));
        assertQty("4", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-CREATE", 1));
        assertEquals(0, logCount("T-RES-CREATE", 2));
    }

    @Test
    @DisplayName("可用不足：整单回滚，不落订单/明细/预占/日志")
    void insufficientReserveRollsBack() {
        inventoryService.add(List.of(detail(WH1, SKU1, "2")));
        assertThrows(ServiceException.class, () -> create("T-RES-SHORT", "3"));

        assertEquals(0, count("wms_shipment_order WHERE order_no='T-RES-SHORT'"));
        assertEquals(0, count("wms_shipment_order_detail d JOIN wms_shipment_order o ON o.id=d.order_id WHERE o.order_no='T-RES-SHORT'"));
        assertQty("2", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(0, logCount("T-RES-SHORT", 1));
    }

    @Test
    @DisplayName("多 SKU 全部预占成功，确认后全部核销")
    void multiSkuReserveSuccess() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "10")));
        ShipmentOrderBo bo = order("T-RES-MULTI-OK");
        bo.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "2"),
            shipmentDetail(SKU2, WH1, "3")));
        Long id = shipmentOrderService.insertByBo(bo);

        assertQty("2", reserved(WH1, SKU1));
        assertQty("3", reserved(WH1, SKU2));
        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log WHERE order_no='T-RES-MULTI-OK' AND operation=1",
            Integer.class));

        shipmentOrderService.confirm(id);
        assertQty("8", inventoryQuantity(WH1, SKU1));
        assertQty("7", inventoryQuantity(WH1, SKU2));
        assertQty("0", reserved(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU2));
        assertEquals(2, count("wms_inventory_history WHERE order_no='T-RES-MULTI-OK'"));
    }

    @Test
    @DisplayName("多 SKU 取消：第一项释放后第二项失败，整单回滚")
    void multiSkuCancelRollbackAfterFirstRelease() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "10")));
        ShipmentOrderBo bo = order("T-RES-MULTI-CANCEL");
        bo.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "2"),
            shipmentDetail(SKU2, WH1, "3")));
        Long id = shipmentOrderService.insertByBo(bo);
        // 制造第二项预占异常，使 release 在 SKU1 成功后失败
        jdbc.update("UPDATE wms_inventory SET reserved_quantity=0 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU2);

        assertThrows(ServiceException.class, () -> shipmentOrderService.cancel(id));

        assertEquals(0, orderStatus(id));
        assertQty("2", reserved(WH1, SKU1));
        assertEquals(0, logCount("T-RES-MULTI-CANCEL", 2));
    }

    @Test
    @DisplayName("共享库存键：取消一张单不释放另一张单的预占")
    void cancelOneDoesNotReleaseOther() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long a = create("T-RES-SHARED-A", "5");
        Long b = create("T-RES-SHARED-B", "3");

        shipmentOrderService.cancel(a);
        assertQty("3", reserved(WH1, SKU1));
        assertQty("10", inventoryQuantity(WH1, SKU1));

        shipmentOrderService.confirm(b);
        assertQty("7", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-SHARED-A", 2));
        assertEquals(1, logCount("T-RES-SHARED-B", 3));
    }

    @Test
    @DisplayName("聚合对账负例：孤立预占余额能够被发现")
    void aggregateNegativeDetected() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        jdbc.update("UPDATE wms_inventory SET reserved_quantity=3 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU1);
        assertTrue(!jdbc.queryForList(
            "SELECT i.sku_id FROM wms_inventory i LEFT JOIN ("
                + " SELECT d.sku_id,d.warehouse_id,SUM(d.quantity) pending_qty"
                + " FROM wms_shipment_order_detail d JOIN wms_shipment_order o"
                + " ON o.id=d.order_id AND o.order_status=0"
                + " GROUP BY d.sku_id,d.warehouse_id) p"
                + " ON p.sku_id=i.sku_id AND p.warehouse_id=i.warehouse_id"
                + " WHERE i.reserved_quantity <> COALESCE(p.pending_qty,0)").isEmpty());
        jdbc.update("UPDATE wms_inventory SET reserved_quantity=0 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU1);
    }

    @Test
    @DisplayName("多 SKU 部分可用不足：第一项预占也回滚")
    void multiSkuPartialInsufficientRollsBack() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "1")));

        ShipmentOrderBo bo = order("T-RES-MULTI-SHORT");
        bo.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "5"),
            shipmentDetail(SKU2, WH1, "5")));
        assertThrows(ServiceException.class, () -> shipmentOrderService.insertByBo(bo));

        assertEquals(0, count("wms_shipment_order WHERE order_no='T-RES-MULTI-SHORT'"));
        assertQty("0", reserved(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU2));
    }

    @Test
    @DisplayName("取消释放：reserved 归零，quantity 不变，日志 release 唯一")
    void cancelReleases() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-CANCEL", "4");

        shipmentOrderService.cancel(id);
        assertEquals(-1, orderStatus(id));
        assertQty("10", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-CANCEL", 2));

        shipmentOrderService.cancel(id); // 幂等
        assertEquals(1, logCount("T-RES-CANCEL", 2));
        assertQty("0", reserved(WH1, SKU1));
    }

    @Test
    @DisplayName("确认核销：quantity/reserved 同减，流水和 consume 日志各一条")
    void confirmConsumes() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-CONFIRM", "4");

        shipmentOrderService.confirm(id);
        assertEquals(1, orderStatus(id));
        assertQty("6", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-CONFIRM", 3));
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-RES-CONFIRM'"));
    }

    @Test
    @DisplayName("确认多 SKU 第二项失败：第一项库存/预占/日志/流水全部回滚")
    void confirmRollbackAfterFirstWrite() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "10")));
        ShipmentOrderBo bo = order("T-RES-ROLLBACK-CONFIRM");
        bo.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "3"),
            shipmentDetail(SKU2, WH1, "3")));
        Long id = shipmentOrderService.insertByBo(bo);

        // 制造第二项预占异常（quantity 足够但 reserved 不足）
        jdbc.update("UPDATE wms_inventory SET reserved_quantity=0 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU2);

        assertThrows(ServiceException.class, () -> shipmentOrderService.confirm(id));

        assertEquals(0, orderStatus(id));
        assertQty("10", inventoryQuantity(WH1, SKU1));
        assertQty("3", reserved(WH1, SKU1));
        assertEquals(0, logCount("T-RES-ROLLBACK-CONFIRM", 3));
        assertEquals(0, count("wms_inventory_history WHERE order_no='T-RES-ROLLBACK-CONFIRM'"));
    }

    @Test
    @DisplayName("取消释放失败：预占异常时状态回滚为 PENDING")
    void cancelRollbackWhenReleaseFails() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-ROLLBACK-CANCEL", "4");

        // 制造预占余额异常，使 release 失败
        jdbc.update("UPDATE wms_inventory SET reserved_quantity=0 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU1);
        assertThrows(ServiceException.class, () -> shipmentOrderService.cancel(id));

        assertEquals(0, orderStatus(id));
        assertEquals(0, logCount("T-RES-ROLLBACK-CANCEL", 2));
    }

    @Test
    @DisplayName("重复确认：持久幂等，不重复扣减/流水/日志")
    void repeatConfirmIdempotent() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-REPEAT", "4");

        shipmentOrderService.confirm(id);
        shipmentOrderService.confirm(id);
        assertQty("6", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-REPEAT", 3));
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-RES-REPEAT'"));
    }

    @Test
    @DisplayName("INVALID 单确认拒绝；FINISH 单取消拒绝")
    void invalidStateTransitionsRejected() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long cancelled = create("T-RES-INVALID", "1");
        shipmentOrderService.cancel(cancelled);
        assertThrows(ServiceException.class, () -> shipmentOrderService.confirm(cancelled));
        assertEquals(-1, orderStatus(cancelled));

        Long finished = create("T-RES-FINISH", "1");
        shipmentOrderService.confirm(finished);
        assertThrows(ServiceException.class, () -> shipmentOrderService.cancel(finished));
        assertEquals(1, orderStatus(finished));
    }

    @Test
    @DisplayName("预占单普通编辑拒绝")
    void reservedOrderEditRejected() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-EDIT", "2");

        ShipmentOrderBo update = order("T-RES-EDIT");
        update.setId(id);
        assertThrows(ServiceException.class, () -> shipmentOrderService.updateByBo(update));
        assertEquals(0, orderStatus(id));
        assertQty("2", reserved(WH1, SKU1));
    }

    @Test
    @DisplayName("直接出库：创建+预占+核销同事务，最终 FINISH")
    void directShipmentWorks() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        ShipmentOrderBo bo = order("T-RES-DIRECT");
        bo.setDetails(List.of(shipmentDetail(SKU1, WH1, "4")));
        shipmentOrderService.shipment(bo);

        Long id = jdbc.queryForObject(
            "SELECT id FROM wms_shipment_order WHERE order_no='T-RES-DIRECT'", Long.class);
        assertEquals(1, orderStatus(id));
        assertQty("6", inventoryQuantity(WH1, SKU1));
        assertQty("0", reserved(WH1, SKU1));
        assertEquals(1, logCount("T-RES-DIRECT", 1));
        assertEquals(1, logCount("T-RES-DIRECT", 3));
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-RES-DIRECT'"));
    }

    @Test
    @DisplayName("确认请求篡改数量：按持久化明细核销")
    void tamperedConfirmUsesPersistedDetails() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long id = create("T-RES-TAMPER", "2");

        ShipmentOrderBo tampered = order("T-RES-TAMPER");
        tampered.setId(id);
        tampered.setDetails(List.of(shipmentDetail(SKU1, WH1, "9")));
        shipmentOrderService.shipment(tampered);

        assertQty("8", inventoryQuantity(WH1, SKU1));
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-RES-TAMPER'"));
    }

    @Test
    @DisplayName("重复单号：唯一索引拒绝，不重复预占")
    void duplicateOrderNoRejected() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        create("T-RES-DUP", "1");
        assertThrows(ServiceException.class, () -> create("T-RES-DUP", "1"));
        assertEquals(1, count("wms_shipment_order WHERE order_no='T-RES-DUP'"));
        assertQty("1", reserved(WH1, SKU1));
    }

    @Test
    @DisplayName("聚合对账：reserved = 合法 PENDING 明细之和，无异常行")
    void reservationAggregateReconciles() {
        inventoryService.add(List.of(detail(WH1, SKU1, "20")));
        Long pending = create("T-RES-AGG-PENDING", "5");
        Long cancelled = create("T-RES-AGG-CANCEL", "3");
        Long finished = create("T-RES-AGG-FINISH", "4");
        shipmentOrderService.cancel(cancelled);
        shipmentOrderService.confirm(finished);

        // reserved 只应剩 pending 的 5
        assertQty("5", reserved(WH1, SKU1));
        assertTrue(jdbc.queryForList(
            "SELECT i.sku_id, i.warehouse_id, i.reserved_quantity, COALESCE(p.pending_qty,0) pending_qty "
                + "FROM wms_inventory i LEFT JOIN ("
                + "  SELECT d.sku_id,d.warehouse_id,SUM(d.quantity) pending_qty "
                + "  FROM wms_shipment_order_detail d JOIN wms_shipment_order o "
                + "    ON o.id=d.order_id AND o.order_status=0 "
                + "  GROUP BY d.sku_id,d.warehouse_id"
                + ") p ON p.sku_id=i.sku_id AND p.warehouse_id=i.warehouse_id "
                + "WHERE i.reserved_quantity <> COALESCE(p.pending_qty,0) "
                + "   OR i.reserved_quantity < 0 OR i.quantity < i.reserved_quantity").isEmpty());
        assertTrue(jdbc.queryForList(
            "SELECT d.id FROM wms_shipment_order_detail d JOIN wms_shipment_order o "
                + "ON o.id=d.order_id AND o.order_status=0 "
                + "LEFT JOIN wms_inventory i ON i.sku_id=d.sku_id AND i.warehouse_id=d.warehouse_id "
                + "WHERE i.id IS NULL").isEmpty());
    }

    private Long create(String orderNo, String qty) {
        ShipmentOrderBo bo = order(orderNo);
        bo.setDetails(List.of(shipmentDetail(SKU1, WH1, qty)));
        return shipmentOrderService.insertByBo(bo);
    }

    private ShipmentOrderBo order(String orderNo) {
        ShipmentOrderBo bo = new ShipmentOrderBo();
        bo.setOrderNo(orderNo);
        bo.setOptType(2L);
        bo.setWarehouseId(WH1);
        bo.setOrderStatus(0);
        return bo;
    }

    private ShipmentOrderDetailBo shipmentDetail(long skuId, long warehouseId, String qty) {
        ShipmentOrderDetailBo bo = new ShipmentOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new BigDecimal(qty));
        return bo;
    }

    private int orderStatus(Long id) {
        return jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, id);
    }

    private BigDecimal reserved(long warehouseId, long skuId) {
        return jdbc.queryForObject(
            "SELECT reserved_quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, warehouseId, skuId);
    }

    private long logCount(String orderNo, int operation) {
        Long n = jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log WHERE order_no=? AND operation=?",
            Long.class, orderNo, operation);
        return n == null ? 0 : n;
    }

    private void assertQty(String expected, BigDecimal actual) {
        assertTrue(actual != null, "quantity should not be null");
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
