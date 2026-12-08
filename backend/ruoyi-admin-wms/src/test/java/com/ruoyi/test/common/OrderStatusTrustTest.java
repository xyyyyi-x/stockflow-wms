package com.ruoyi.test.common;

import com.ruoyi.wms.domain.bo.CheckOrderBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.bo.MovementOrderBo;
import com.ruoyi.wms.domain.bo.MovementOrderDetailBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderDetailBo;
import com.ruoyi.wms.service.CheckOrderService;
import com.ruoyi.wms.service.InventoryService;
import com.ruoyi.wms.service.MovementOrderService;
import com.ruoyi.wms.service.ReceiptOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * B-R02：普通新建状态由 Service 固定 PENDING；直接完成由受控流程进入 FINISH。
 */
@Tag("dev")
class OrderStatusTrustTest extends CommonTestBase {

    @Autowired
    private ReceiptOrderService receiptOrderService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private CheckOrderService checkOrderService;
    @Autowired
    private InventoryService inventoryService;

    @Test
    @DisplayName("普通新建忽略客户端 FINISH：入库/移库/盘库均 PENDING")
    void createForcesPending() {
        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-STATUS-R");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        receipt.setOrderStatus(1);
        ReceiptOrderDetailBo rd = new ReceiptOrderDetailBo();
        rd.setSkuId(SKU1);
        rd.setWarehouseId(WH1);
        rd.setQuantity(BigDecimal.ONE);
        receipt.setDetails(List.of(rd));
        receiptOrderService.insertByBo(receipt);

        MovementOrderBo movement = new MovementOrderBo();
        movement.setOrderNo("T-STATUS-M");
        movement.setSourceWarehouseId(WH1);
        movement.setTargetWarehouseId(WH2);
        movement.setOrderStatus(1);
        MovementOrderDetailBo md = new MovementOrderDetailBo();
        md.setSkuId(SKU1);
        md.setQuantity(BigDecimal.ONE);
        md.setSourceWarehouseId(WH1);
        md.setTargetWarehouseId(WH2);
        movement.setDetails(List.of(md));
        movementOrderService.insertByBo(movement);

        CheckOrderBo check = new CheckOrderBo();
        check.setOrderNo("T-STATUS-C");
        check.setWarehouseId(WH1);
        check.setOrderStatus(1);
        CheckOrderDetailBo cd = new CheckOrderDetailBo();
        cd.setSkuId(SKU1);
        cd.setWarehouseId(WH1);
        cd.setQuantity(BigDecimal.ZERO);
        cd.setCheckQuantity(BigDecimal.ONE);
        check.setDetails(List.of(cd));
        checkOrderService.insertByBo(check);

        assertEquals(0, status("wms_receipt_order", "T-STATUS-R"));
        assertEquals(0, status("wms_movement_order", "T-STATUS-M"));
        assertEquals(0, status("wms_check_order", "T-STATUS-C"));
    }

    @Test
    @DisplayName("直接完成流程最终为 FINISH")
    void directCompletionForcesFinish() {
        ReceiptOrderBo receipt = new ReceiptOrderBo();
        receipt.setOrderNo("T-STATUS-RD");
        receipt.setOptType(1L);
        receipt.setWarehouseId(WH1);
        receipt.setOrderStatus(1);
        ReceiptOrderDetailBo rd = new ReceiptOrderDetailBo();
        rd.setSkuId(SKU1);
        rd.setWarehouseId(WH1);
        rd.setQuantity(BigDecimal.ONE);
        receipt.setDetails(List.of(rd));
        receiptOrderService.receive(receipt);
        assertEquals(1, status("wms_receipt_order", "T-STATUS-RD"));

        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        MovementOrderBo movement = new MovementOrderBo();
        movement.setOrderNo("T-STATUS-MD");
        movement.setSourceWarehouseId(WH1);
        movement.setTargetWarehouseId(WH2);
        movement.setOrderStatus(1);
        MovementOrderDetailBo md = new MovementOrderDetailBo();
        md.setSkuId(SKU1);
        md.setQuantity(BigDecimal.ONE);
        md.setSourceWarehouseId(WH1);
        md.setTargetWarehouseId(WH2);
        movement.setDetails(List.of(md));
        movementOrderService.move(movement);
        assertEquals(1, status("wms_movement_order", "T-STATUS-MD"));

        CheckOrderBo check = new CheckOrderBo();
        check.setOrderNo("T-STATUS-CD");
        check.setWarehouseId(WH1);
        check.setOrderStatus(1);
        CheckOrderDetailBo cd = new CheckOrderDetailBo();
        cd.setSkuId(SKU1);
        cd.setWarehouseId(WH1);
        cd.setQuantity(new BigDecimal("10"));
        cd.setCheckQuantity(new BigDecimal("10"));
        check.setDetails(List.of(cd));
        checkOrderService.check(check);
        assertEquals(1, status("wms_check_order", "T-STATUS-CD"));
    }

    private int status(String table, String orderNo) {
        return jdbc.queryForObject(
            "SELECT order_status FROM " + table + " WHERE order_no=?", Integer.class, orderNo);
    }
}
