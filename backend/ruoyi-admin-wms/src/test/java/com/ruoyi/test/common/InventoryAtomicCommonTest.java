package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.domain.bo.BaseOrderDetailBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.bo.InventoryBo;
import com.ruoyi.wms.service.InventoryService;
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
 * 公共库存原语：增加/扣减/盘库绝对值/前后值/事务回滚。
 */
@Tag("dev")
class InventoryAtomicCommonTest extends CommonTestBase {

    @Autowired
    private InventoryService inventoryService;

    @Test
    @DisplayName("increase 首次建行：before=0, after=qty")
    void increaseCreatesRow() {
        BaseOrderDetailBo detail = detail(WH1, SKU1, "10");
        inventoryService.add(List.of(detail));

        assertEquals(1, inventoryRowCount(WH1, SKU1));
        assertQty("10", inventoryQuantity(WH1, SKU1));
        assertQty("0", detail.getBeforeQuantity());
        assertQty("10", detail.getAfterQuantity());
    }

    @Test
    @DisplayName("increase 已有行：before/after 正确叠加")
    void increaseExistingRow() {
        BaseOrderDetailBo first = detail(WH1, SKU1, "10");
        inventoryService.add(List.of(first));
        BaseOrderDetailBo second = detail(WH1, SKU1, "5");
        inventoryService.add(List.of(second));

        assertQty("15", inventoryQuantity(WH1, SKU1));
        assertQty("10", second.getBeforeQuantity());
        assertQty("15", second.getAfterQuantity());
    }

    @Test
    @DisplayName("decrease 正常扣减：before/after 正确")
    void decreaseSuccess() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        BaseOrderDetailBo ship = detail(WH1, SKU1, "4");
        inventoryService.decreaseUnreserved(List.of(ship));

        assertQty("6", inventoryQuantity(WH1, SKU1));
        assertQty("10", ship.getBeforeQuantity());
        assertQty("6", ship.getAfterQuantity());
    }

    @Test
    @DisplayName("decrease 库存不足：失败且不改库存")
    void decreaseInsufficient() {
        inventoryService.add(List.of(detail(WH1, SKU1, "2")));
        assertThrows(ServiceException.class,
            () -> inventoryService.decreaseUnreserved(List.of(detail(WH1, SKU1, "3"))));
        assertQty("2", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @DisplayName("多明细第一项成功、第二项失败：整单回滚")
    void rollbackAfterFirstWrite() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.add(List.of(detail(WH1, SKU2, "2")));

        List<BaseOrderDetailBo> details = List.of(
            detail(WH1, SKU1, "5"),
            detail(WH1, SKU2, "3")
        );
        assertThrows(ServiceException.class, () -> inventoryService.decreaseUnreserved(details));

        assertQty("10", inventoryQuantity(WH1, SKU1));
        assertQty("2", inventoryQuantity(WH1, SKU2));
    }

    @Test
    @DisplayName("同一单重复仓库+SKU明细：拒绝")
    void duplicateDetailsRejected() {
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(
                detail(WH1, SKU1, "1"),
                detail(WH1, SKU1, "2")
            )));
    }

    @Test
    @DisplayName("非法数量：0/负数/3位小数 拒绝")
    void invalidQuantitiesRejected() {
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(WH1, SKU1, "0"))));
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(WH1, SKU1, "-1"))));
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(WH1, SKU1, "1.001"))));
    }

    @Test
    @DisplayName("盘库已有行：账面匹配则设置绝对值")
    void setAbsoluteExisting() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        CheckOrderDetailBo check = checkDetail(WH1, SKU1, "10", "7");
        inventoryService.updateInventory(List.of(check));

        assertQty("7", inventoryQuantity(WH1, SKU1));
        assertQty("10", check.getBeforeQuantity());
        assertQty("7", check.getAfterQuantity());
    }

    @Test
    @DisplayName("盘库目标为0：允许")
    void setAbsoluteZero() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        inventoryService.updateInventory(List.of(checkDetail(WH1, SKU1, "10", "0")));
        assertQty("0", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @DisplayName("盘库首次建行为0：允许")
    void setAbsoluteMissingZero() {
        inventoryService.updateInventory(List.of(checkDetail(WH1, SKU1, "0", "0")));
        assertEquals(1, inventoryRowCount(WH1, SKU1));
        assertQty("0", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @DisplayName("盘库账面不匹配：拒绝且不改库存")
    void setAbsoluteBookMismatch() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        assertThrows(ServiceException.class,
            () -> inventoryService.updateInventory(List.of(checkDetail(WH1, SKU1, "9", "8"))));
        assertQty("10", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @DisplayName("盘库负数/超精度：拒绝")
    void setAbsoluteInvalidTarget() {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        assertThrows(ServiceException.class,
            () -> inventoryService.updateInventory(List.of(checkDetail(WH1, SKU1, "10", "-1"))));
        assertThrows(ServiceException.class,
            () -> inventoryService.updateInventory(List.of(checkDetail(WH1, SKU1, "10", "1.001"))));
        assertQty("10", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @DisplayName("非法 SKU/仓库引用与超范围数量：拒绝")
    void invalidInventoryRefsOrRangeRejected() {
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(WH1, 999999L, "1"))));
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(999999L, SKU1, "1"))));
        assertThrows(ServiceException.class,
            () -> inventoryService.add(List.of(detail(WH1, SKU1, "1000000000000000000"))));
    }

    @Test
    @DisplayName("直接库存 CRUD：公共阶段停用")
    void directInventoryWritesDisabled() {
        InventoryBo bo = new InventoryBo();
        bo.setSkuId(SKU1);
        bo.setWarehouseId(WH1);
        bo.setQuantity(BigDecimal.ONE);

        assertThrows(ServiceException.class, () -> inventoryService.insertByBo(bo));
        assertThrows(ServiceException.class, () -> inventoryService.updateByBo(bo));
        assertThrows(ServiceException.class, () -> inventoryService.deleteByIds(List.of(1L)));
    }

    private void assertQty(String expected, BigDecimal actual) {
        assertTrue(actual != null, "quantity should not be null");
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
