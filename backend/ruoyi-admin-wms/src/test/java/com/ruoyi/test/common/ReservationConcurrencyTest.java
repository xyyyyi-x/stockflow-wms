package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.domain.bo.MovementOrderBo;
import com.ruoyi.wms.domain.bo.MovementOrderDetailBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.service.InventoryService;
import com.ruoyi.wms.domain.bo.ReceiptOrderBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderDetailBo;
import com.ruoyi.wms.service.CheckOrderService;
import com.ruoyi.wms.service.MovementOrderService;
import com.ruoyi.wms.service.ReceiptOrderService;
import com.ruoyi.wms.service.ShipmentOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * S1-Core 预占并发：有限库存竞争、目标库存行首次创建。
 */
@Tag("dev")
class ReservationConcurrencyTest extends CommonTestBase {

    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private ReceiptOrderService receiptOrderService;
    @Autowired
    private CheckOrderService checkOrderService;

    @Test
    @Timeout(60)
    @DisplayName("多订单并发预占有限库存：成功数=库存数，不超卖")
    void concurrentReserveLimitedStock() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();
        try {
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        ShipmentOrderBo bo = order("T-RES-CONC-" + index);
                        bo.setDetails(List.of(detailBo(SKU1, WH1, "1")));
                        shipmentOrderService.insertByBo(bo);
                        success.incrementAndGet();
                    } catch (ServiceException e) {
                        if (e.getCode() != null && e.getCode() == 409) {
                            conflict.incrementAndGet();
                        } else {
                            unexpected.incrementAndGet();
                        }
                    } catch (Throwable t) {
                        unexpected.incrementAndGet();
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(10, success.get(), "success count");
        assertEquals(10, conflict.get(), "expected conflict count");
        assertEquals(0, unexpected.get(), "unexpected errors");
        assertEquals(10, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_shipment_order WHERE order_no LIKE 'T-RES-CONC-%'",
            Integer.class));
        assertQty("10", jdbc.queryForObject(
            "SELECT reserved_quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, WH1, SKU1));
        assertEquals(10, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log WHERE operation=1 AND order_no LIKE 'T-RES-CONC-%'",
            Integer.class));
        assertTrue(jdbc.queryForList(
            "SELECT i.sku_id FROM wms_inventory i LEFT JOIN ("
                + " SELECT d.sku_id,d.warehouse_id,SUM(d.quantity) pending_qty"
                + " FROM wms_shipment_order_detail d JOIN wms_shipment_order o"
                + " ON o.id=d.order_id AND o.order_status=0"
                + " GROUP BY d.sku_id,d.warehouse_id) p"
                + " ON p.sku_id=i.sku_id AND p.warehouse_id=i.warehouse_id"
                + " WHERE i.reserved_quantity <> COALESCE(p.pending_qty,0)").isEmpty());
    }

    @Test
    @Timeout(60)
    @DisplayName("目标库存行不存在时并发移库：只创建一行，不丢数量")
    void concurrentMovementMissingTarget() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    MovementOrderBo bo = new MovementOrderBo();
                    bo.setOrderNo("T-RES-MOVE-MISS-" + index);
                    bo.setSourceWarehouseId(WH1);
                    bo.setTargetWarehouseId(WH2);
                    bo.setOrderStatus(1);
                    MovementOrderDetailBo d = new MovementOrderDetailBo();
                    d.setSkuId(SKU1);
                    d.setQuantity(new BigDecimal("2"));
                    d.setSourceWarehouseId(WH1);
                    d.setTargetWarehouseId(WH2);
                    bo.setDetails(List.of(d));
                    movementOrderService.move(bo);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertQty("6", jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, WH1, SKU1));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            Integer.class, WH2, SKU1));
        assertQty("4", jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, WH2, SKU1));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发入库：流水 before/after 形成正确链，不丢更新")
    void concurrentReceiptHistoryChain() throws Exception {
        // 两张入库单，各 1；并发完成
        ReceiptOrderBo a = receipt("T-RES-RECEIPT-A");
        ReceiptOrderBo b = receipt("T-RES-RECEIPT-B");
        Long idA = receiptOrderService.insertByBo(a);
        Long idB = receiptOrderService.insertByBo(b);

        runConcurrently(2, i -> {
            ReceiptOrderBo bo = i == 0 ? receipt("T-RES-RECEIPT-A") : receipt("T-RES-RECEIPT-B");
            bo.setId(i == 0 ? idA : idB);
            bo.setOrderStatus(1);
            receiptOrderService.receive(bo);
        });

        assertQty("2", jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, WH1, SKU1));
        var rows = jdbc.queryForList(
            "SELECT before_quantity, after_quantity FROM wms_inventory_history "
                + "WHERE order_no IN ('T-RES-RECEIPT-A','T-RES-RECEIPT-B') ORDER BY id");
        assertEquals(2, rows.size());
        BigDecimal firstBefore = (BigDecimal) rows.get(0).get("before_quantity");
        BigDecimal firstAfter = (BigDecimal) rows.get(0).get("after_quantity");
        BigDecimal secondBefore = (BigDecimal) rows.get(1).get("before_quantity");
        BigDecimal secondAfter = (BigDecimal) rows.get(1).get("after_quantity");
        assertQty("0", firstBefore);
        assertQty("1", firstAfter);
        assertQty("1", secondBefore);
        assertQty("2", secondAfter);
    }

    @Test
    @Timeout(60)
    @DisplayName("盘库与入库并发：已提交入库不被静默覆盖")
    void concurrentCheckVsReceipt() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        // 盘库单账面 10，目标 8；同时入库 2。允许盘库先成功或冲突，但不能丢入库。
        com.ruoyi.wms.domain.bo.CheckOrderBo check = new com.ruoyi.wms.domain.bo.CheckOrderBo();
        check.setOrderNo("T-RES-CHECK-RACE");
        check.setWarehouseId(WH1);
        check.setOrderStatus(0);
        com.ruoyi.wms.domain.bo.CheckOrderDetailBo cd = new com.ruoyi.wms.domain.bo.CheckOrderDetailBo();
        cd.setSkuId(SKU1);
        cd.setWarehouseId(WH1);
        cd.setQuantity(new BigDecimal("10"));
        cd.setCheckQuantity(new BigDecimal("8"));
        check.setDetails(List.of(cd));
        checkOrderService.insertByBo(check);
        Long checkId = check.getId();

        ReceiptOrderBo receipt = receipt("T-RES-RECEIPT-RACE");
        Long receiptId = receiptOrderService.insertByBo(receipt);

        List<Throwable> unexpected = new java.util.concurrent.CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> c = pool.submit(() -> {
                start.await();
                try {
                    com.ruoyi.wms.domain.bo.CheckOrderBo run = new com.ruoyi.wms.domain.bo.CheckOrderBo();
                    run.setId(checkId);
                    run.setOrderNo("T-RES-CHECK-RACE");
                    run.setWarehouseId(WH1);
                    run.setOrderStatus(1);
                    run.setDetails(List.of(cd));
                    checkOrderService.check(run);
                } catch (ServiceException e) {
                    if (e.getCode() == null || e.getCode() != 409) {
                        unexpected.add(e);
                    }
                } catch (Throwable t) {
                    unexpected.add(t);
                }
                return null;
            });
            Future<?> r = pool.submit(() -> {
                start.await();
                try {
                    ReceiptOrderBo bo = receipt("T-RES-RECEIPT-RACE");
                    bo.setId(receiptId);
                    bo.setOrderStatus(1);
                    receiptOrderService.receive(bo);
                } catch (Throwable t) {
                    unexpected.add(t);
                }
                return null;
            });
            start.countDown();
            c.get(30, TimeUnit.SECONDS);
            r.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);
        // 入库必须生效：盘库先成功则 8+1=9；入库先成功则 10+1=11 且盘库冲突
        BigDecimal finalQty = jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE warehouse_id=? AND sku_id=?",
            BigDecimal.class, WH1, SKU1);
        assertTrue(finalQty.compareTo(new BigDecimal("9")) == 0
                || finalQty.compareTo(new BigDecimal("11")) == 0,
            "unexpected final quantity: " + finalQty);
    }

    private void runConcurrently(int threads, ThrowingIntConsumer action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        List<Throwable> errors = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        action.accept(index);
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertTrue(errors.isEmpty(), "concurrent errors: " + errors);
    }

    @FunctionalInterface
    private interface ThrowingIntConsumer {
        void accept(int index) throws Exception;
    }

    private ReceiptOrderBo receipt(String orderNo) {
        ReceiptOrderBo bo = new ReceiptOrderBo();
        bo.setOrderNo(orderNo);
        bo.setOptType(1L);
        bo.setWarehouseId(WH1);
        bo.setOrderStatus(0);
        ReceiptOrderDetailBo d = new ReceiptOrderDetailBo();
        d.setSkuId(SKU1);
        d.setWarehouseId(WH1);
        d.setQuantity(BigDecimal.ONE);
        bo.setDetails(List.of(d));
        return bo;
    }

    private ShipmentOrderBo order(String orderNo) {
        ShipmentOrderBo bo = new ShipmentOrderBo();
        bo.setOrderNo(orderNo);
        bo.setOptType(2L);
        bo.setWarehouseId(WH1);
        bo.setOrderStatus(0);
        return bo;
    }

    private ShipmentOrderDetailBo detailBo(long skuId, long warehouseId, String qty) {
        ShipmentOrderDetailBo bo = new ShipmentOrderDetailBo();
        bo.setSkuId(skuId);
        bo.setWarehouseId(warehouseId);
        bo.setQuantity(new BigDecimal(qty));
        return bo;
    }

    private void assertQty(String expected, BigDecimal actual) {
        assertTrue(actual != null);
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
