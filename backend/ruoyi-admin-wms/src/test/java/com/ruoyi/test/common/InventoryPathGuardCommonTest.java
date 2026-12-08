package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.controller.CheckOrderDetailController;
import com.ruoyi.wms.controller.InventoryHistoryController;
import com.ruoyi.wms.controller.MovementOrderDetailController;
import com.ruoyi.wms.controller.ReceiptOrderDetailController;
import com.ruoyi.wms.controller.ShipmentOrderDetailController;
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
import com.ruoyi.wms.service.ItemService;
import com.ruoyi.wms.service.MovementOrderService;
import com.ruoyi.wms.service.ReceiptOrderService;
import com.ruoyi.wms.service.ShipmentOrderService;
import com.ruoyi.wms.service.WarehouseService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 其他库存写入路径/审计绕过入口保护。
 */
@Tag("dev")
class InventoryPathGuardCommonTest extends CommonTestBase {

    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private ItemService itemService;
    @Autowired
    private WarehouseService warehouseService;
    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private ReceiptOrderService receiptOrderService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private CheckOrderService checkOrderService;
    @Autowired
    private ShipmentOrderDetailController shipmentOrderDetailController;
    @Autowired
    private ReceiptOrderDetailController receiptOrderDetailController;
    @Autowired
    private MovementOrderDetailController movementOrderDetailController;
    @Autowired
    private CheckOrderDetailController checkOrderDetailController;
    @Autowired
    private InventoryHistoryController inventoryHistoryController;

    @Test
    @DisplayName("出库明细 CRUD 停用")
    void shipmentDetailWritesDisabled() {
        assertThrows(ServiceException.class,
            () -> shipmentOrderDetailController.add(new ShipmentOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> shipmentOrderDetailController.edit(new ShipmentOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> shipmentOrderDetailController.remove(new Long[]{1L}));
    }

    @Test
    @DisplayName("入库/移库/盘库明细 CRUD 停用")
    void otherOrderDetailWritesDisabled() {
        assertThrows(ServiceException.class,
            () -> receiptOrderDetailController.add(new ReceiptOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> receiptOrderDetailController.edit(new ReceiptOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> receiptOrderDetailController.remove(new Long[]{1L}));
        assertThrows(ServiceException.class,
            () -> movementOrderDetailController.add(new MovementOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> movementOrderDetailController.edit(new MovementOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> movementOrderDetailController.remove(new Long[]{1L}));
        assertThrows(ServiceException.class,
            () -> checkOrderDetailController.add(new CheckOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> checkOrderDetailController.edit(new CheckOrderDetailBo()));
        assertThrows(ServiceException.class,
            () -> checkOrderDetailController.remove(new Long[]{1L}));
    }

    @Test
    @DisplayName("库存流水手工新增/修改/删除停用")
    void inventoryHistoryWritesDisabled() {
        assertThrows(ServiceException.class,
            () -> inventoryHistoryController.add(new com.ruoyi.wms.domain.bo.InventoryHistoryBo()));
        assertThrows(ServiceException.class,
            () -> inventoryHistoryController.edit(new com.ruoyi.wms.domain.bo.InventoryHistoryBo()));
        assertThrows(ServiceException.class,
            () -> inventoryHistoryController.remove(new Long[]{1L}));
    }

    @Test
    @DisplayName("物料有库存时删除被拒绝，物料不被删除")
    void itemDeleteBlocked() {
        insertInventory(WH1, SKU1, "1");
        assertThrows(ServiceException.class, () -> itemService.deleteById(ITEM1));
        assertEquals(1, count("wms_item WHERE id=" + ITEM1));
        assertEquals(1, count("wms_item_sku WHERE id=" + SKU1));
    }

    @Test
    @DisplayName("仓库有库存时删除被拒绝")
    void warehouseDeleteBlocked() {
        insertInventory(WH1, SKU1, "1");
        assertThrows(ServiceException.class, () -> warehouseService.deleteById(WH1));
        assertEquals(1, count("wms_warehouse WHERE id=" + WH1));
    }

    @Test
    @DisplayName("同一出库单完成后重复出库：幂等，不重复扣减")
    void repeatShipmentBlocked() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));

        ShipmentOrderBo create = new ShipmentOrderBo();
        create.setOrderNo("T-SHIP-REPEAT-1");
        create.setOptType(2L);
        create.setWarehouseId(WH1);
        create.setDetails(List.of(shipmentDetail(SKU1, WH1, "4")));
        Long id = shipmentOrderService.insertByBo(create);

        ShipmentOrderBo first = new ShipmentOrderBo();
        first.setId(id);
        first.setOrderNo("T-SHIP-REPEAT-1");
        first.setOptType(2L);
        first.setWarehouseId(WH1);
        first.setOrderStatus(1);
        // 客户端篡改为 10；确认时必须按数据库持久化的 4 执行
        first.setDetails(List.of(shipmentDetail(SKU1, WH1, "10")));
        shipmentOrderService.shipment(first);

        assertQty("6", inventoryService, WH1, SKU1);
        shipmentOrderService.shipment(first);
        assertQty("6", inventoryService, WH1, SKU1);
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-SHIP-REPEAT-1'"));
    }

    @Test
    @DisplayName("同一入库单完成后重复入库：幂等，不重复增加")
    void repeatReceiptBlocked() {
        ReceiptOrderBo create = new ReceiptOrderBo();
        create.setOrderNo("T-RECEIPT-REPEAT-1");
        create.setOptType(1L);
        create.setWarehouseId(WH1);
        create.setDetails(List.of(receiptDetail(SKU1, WH1, "10")));
        create.setOrderStatus(0);
        Long id = receiptOrderService.insertByBo(create);

        ReceiptOrderBo first = new ReceiptOrderBo();
        first.setId(id);
        first.setOrderNo("T-RECEIPT-REPEAT-1");
        first.setOptType(1L);
        first.setWarehouseId(WH1);
        first.setOrderStatus(1);
        first.setDetails(List.of(receiptDetail(SKU1, WH1, "10")));
        receiptOrderService.receive(first);

        assertQty("10", inventoryService, WH1, SKU1);
        receiptOrderService.receive(first);
        assertQty("10", inventoryService, WH1, SKU1);
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-RECEIPT-REPEAT-1'"));
    }

    @Test
    @DisplayName("客户端主键/明细归属：新建时清除，跨单明细拒绝")
    void maliciousShipmentIdsRejected() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        ShipmentOrderBo create = new ShipmentOrderBo();
        create.setId(999999L);
        create.setOrderNo("T-MALICIOUS-1");
        create.setOptType(2L);
        create.setWarehouseId(WH1);
        create.setOrderStatus(1); // 服务端/Controller 应覆盖；此处验证 id 清理
        ShipmentOrderDetailBo d = shipmentDetail(SKU1, WH1, "1");
        d.setId(888888L);
        create.setDetails(List.of(d));

        Long orderId = shipmentOrderService.insertByBo(create);
        assertTrue(orderId != 999999L, "client order id must not be used");
        Long detailId = jdbc.queryForObject(
            "SELECT id FROM wms_shipment_order_detail WHERE order_id=?", Long.class, orderId);
        assertTrue(detailId != 888888L, "client detail id must not be used");
        assertEquals(orderId, jdbc.queryForObject(
            "SELECT order_id FROM wms_shipment_order_detail WHERE id=?", Long.class, detailId));

        // 第二张单，尝试用它的明细 id 更新第一张单
        ShipmentOrderBo create2 = new ShipmentOrderBo();
        create2.setOrderNo("T-MALICIOUS-2");
        create2.setOptType(2L);
        create2.setWarehouseId(WH1);
        create2.setOrderStatus(0);
        create2.setDetails(List.of(shipmentDetail(SKU1, WH1, "2")));
        Long orderId2 = shipmentOrderService.insertByBo(create2);
        Long detailId2 = jdbc.queryForObject(
            "SELECT id FROM wms_shipment_order_detail WHERE order_id=?", Long.class, orderId2);

        ShipmentOrderBo update = new ShipmentOrderBo();
        update.setId(orderId);
        update.setOrderNo("T-MALICIOUS-1");
        update.setOptType(2L);
        update.setWarehouseId(WH1);
        ShipmentOrderDetailBo stolen = shipmentDetail(SKU1, WH1, "3");
        stolen.setId(detailId2);
        update.setDetails(List.of(stolen));
        assertThrows(ServiceException.class, () -> shipmentOrderService.updateByBo(update));
    }

    @Test
    @DisplayName("出库单重复明细/非法数量：创建时拒绝")
    void invalidShipmentDetailsRejected() {
        ShipmentOrderBo duplicate = new ShipmentOrderBo();
        duplicate.setOrderNo("T-SHIP-BAD-DUP");
        duplicate.setOptType(2L);
        duplicate.setWarehouseId(WH1);
        duplicate.setOrderStatus(0);
        duplicate.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "1"),
            shipmentDetail(SKU1, WH1, "2")));
        assertThrows(ServiceException.class,
            () -> shipmentOrderService.insertByBo(duplicate));

        ShipmentOrderBo zero = new ShipmentOrderBo();
        zero.setOrderNo("T-SHIP-BAD-ZERO");
        zero.setOptType(2L);
        zero.setWarehouseId(WH1);
        zero.setOrderStatus(0);
        zero.setDetails(List.of(shipmentDetail(SKU1, WH1, "0")));
        assertThrows(ServiceException.class,
            () -> shipmentOrderService.insertByBo(zero));

        assertEquals(0, count("wms_shipment_order WHERE order_no LIKE 'T-SHIP-BAD-%'"));
    }

    @Test
    @DisplayName("业务级回滚：第一项库存已扣、第二项失败，订单状态/库存/流水恢复")
    void shipmentBusinessRollback() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "10")));

        ShipmentOrderBo create = new ShipmentOrderBo();
        create.setOrderNo("T-SHIP-ROLLBACK");
        create.setOptType(2L);
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        create.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "5"),
            shipmentDetail(SKU2, WH1, "5")));
        Long id = shipmentOrderService.insertByBo(create);

        // 制造第二项库存不足；第一项仍足够
        jdbc.update("UPDATE wms_inventory SET quantity=0 WHERE warehouse_id=? AND sku_id=?",
            WH1, SKU2);

        ShipmentOrderBo confirm = new ShipmentOrderBo();
        confirm.setId(id);
        confirm.setOrderNo("T-SHIP-ROLLBACK");
        confirm.setOptType(2L);
        confirm.setWarehouseId(WH1);
        confirm.setOrderStatus(1);
        confirm.setDetails(List.of(
            shipmentDetail(SKU1, WH1, "5"),
            shipmentDetail(SKU2, WH1, "5")));
        assertThrows(ServiceException.class, () -> shipmentOrderService.shipment(confirm));

        assertQty("10", inventoryService, WH1, SKU1);
        assertQty("0", inventoryService, WH1, SKU2);
        assertEquals(0, jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, id));
        assertEquals(0, count("wms_inventory_history WHERE order_no='T-SHIP-ROLLBACK'"));
    }

    @Test
    @DisplayName("同一移库单完成后重复移库：幂等，不重复改库存")
    void repeatMovementBlocked() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));

        MovementOrderBo create = new MovementOrderBo();
        create.setOrderNo("T-MOVE-REPEAT-1");
        create.setSourceWarehouseId(WH1);
        create.setTargetWarehouseId(WH2);
        create.setOrderStatus(0);
        create.setDetails(List.of(movementDetail(SKU1, WH1, WH2, "2")));
        movementOrderService.insertByBo(create);
        Long id = create.getId();

        MovementOrderBo first = new MovementOrderBo();
        first.setId(id);
        first.setOrderNo("T-MOVE-REPEAT-1");
        first.setSourceWarehouseId(WH1);
        first.setTargetWarehouseId(WH2);
        first.setOrderStatus(1);
        first.setDetails(List.of(movementDetail(SKU1, WH1, WH2, "2")));
        movementOrderService.move(first);

        assertQty("8", inventoryService, WH1, SKU1);
        assertQty("2", inventoryService, WH2, SKU1);
        movementOrderService.move(first);
        assertQty("8", inventoryService, WH1, SKU1);
        assertQty("2", inventoryService, WH2, SKU1);
        assertEquals(2, count("wms_inventory_history WHERE order_no='T-MOVE-REPEAT-1'"));
    }

    @Test
    @DisplayName("同一盘库单完成后重复盘库：幂等，不重复改库存")
    void repeatCheckBlocked() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));

        CheckOrderBo create = new CheckOrderBo();
        create.setOrderNo("T-CHECK-REPEAT-1");
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        create.setDetails(List.of(checkDetail(WH1, SKU1, "10", "7")));
        checkOrderService.insertByBo(create);
        Long id = jdbc.queryForObject(
            "SELECT id FROM wms_check_order WHERE order_no=?", Long.class, "T-CHECK-REPEAT-1");

        CheckOrderBo first = new CheckOrderBo();
        first.setId(id);
        first.setOrderNo("T-CHECK-REPEAT-1");
        first.setWarehouseId(WH1);
        first.setOrderStatus(1);
        first.setDetails(List.of(checkDetail(WH1, SKU1, "10", "7")));
        checkOrderService.check(first);

        assertQty("7", inventoryService, WH1, SKU1);
        checkOrderService.check(first);
        assertQty("7", inventoryService, WH1, SKU1);
        assertEquals(1, count("wms_inventory_history WHERE order_no='T-CHECK-REPEAT-1'"));
    }

    @Test
    @DisplayName("取消出库单：INVALID 保留记录，重复取消幂等")
    void cancelShipmentKeepsRecord() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        ShipmentOrderBo create = new ShipmentOrderBo();
        create.setOrderNo("T-SHIP-CANCEL-1");
        create.setOptType(2L);
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        create.setDetails(List.of(shipmentDetail(SKU1, WH1, "1")));
        Long id = shipmentOrderService.insertByBo(create);

        shipmentOrderService.deleteById(id);
        assertEquals(-1, jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, id));
        assertEquals(1, count("wms_shipment_order WHERE id=" + id));

        shipmentOrderService.deleteById(id);
        assertEquals(-1, jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, id));
    }

    private ShipmentOrderDetailBo shipmentDetail(long skuId, long warehouseId, String qty) {
        ShipmentOrderDetailBo bo = new ShipmentOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new java.math.BigDecimal(qty));
        return bo;
    }

    private ReceiptOrderDetailBo receiptDetail(long skuId, long warehouseId, String qty) {
        ReceiptOrderDetailBo bo = new ReceiptOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new java.math.BigDecimal(qty));
        return bo;
    }

    private MovementOrderDetailBo movementDetail(long skuId, long source, long target, String qty) {
        MovementOrderDetailBo bo = new MovementOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setQuantity(new java.math.BigDecimal(qty));
        bo.setSourceWarehouseId(source);
        bo.setTargetWarehouseId(target);
        return bo;
    }

    @Override
    protected CheckOrderDetailBo checkDetail(long warehouseId, long skuId,
                                             String book, String target) {
        CheckOrderDetailBo bo = new CheckOrderDetailBo();
        bo.setWarehouseId(warehouseId);
        bo.setSkuId(skuId);
        bo.setQuantity(new java.math.BigDecimal(book));
        bo.setCheckQuantity(new java.math.BigDecimal(target));
        return bo;
    }

    private void assertQty(String expected, InventoryService service, long wh, long sku) {
        java.math.BigDecimal actual = jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            java.math.BigDecimal.class, wh, sku);
        assertEquals(0, new java.math.BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
