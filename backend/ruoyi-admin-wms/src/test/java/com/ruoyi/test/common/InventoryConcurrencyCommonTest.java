package com.ruoyi.test.common;

import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.wms.domain.bo.BaseOrderDetailBo;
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
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 MySQL 并发：首次建行、并发增加、并发扣减、增扣混合。
 * 测试方法不使用外层测试事务，线程各自通过 Spring Service 代理提交/回滚。
 */
@Tag("dev")
class InventoryConcurrencyCommonTest extends CommonTestBase {

    @Autowired
    private InventoryService inventoryService;
    @Autowired
    private MovementOrderService movementOrderService;
    @Autowired
    private ShipmentOrderService shipmentOrderService;
    @Autowired
    private ReceiptOrderService receiptOrderService;
    @Autowired
    private CheckOrderService checkOrderService;

    @Test
    @Timeout(60)
    @DisplayName("并发首次插入：只有一行，数量为总和")
    void concurrentFirstInsert() throws Exception {
        int threads = 20;
        runConcurrently(threads, i -> inventoryService.add(
            List.of(detail(WH1, SKU2, "1"))));

        assertEquals(1, inventoryRowCount(WH1, SKU2));
        assertQty("20", inventoryQuantity(WH1, SKU2));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发增加：无丢失更新")
    void concurrentIncrease() throws Exception {
        int threads = 20;
        runConcurrently(threads, i -> inventoryService.add(
            List.of(detail(WH1, SKU1, "1"))));

        assertQty("20", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发扣减：库存10，20个请求只有10个成功，不超卖")
    void concurrentDecreaseNoOversell() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        AtomicInteger success = new AtomicInteger();
        AtomicInteger failure = new AtomicInteger();
        List<Throwable> unexpected = new java.util.concurrent.CopyOnWriteArrayList<>();

        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        inventoryService.decreaseUnreserved(List.of(detail(WH1, SKU1, "1")));
                        success.incrementAndGet();
                    } catch (ServiceException e) {
                        if (e.getCode() != null && e.getCode() == 409) {
                            failure.incrementAndGet();
                        } else {
                            unexpected.add(e);
                        }
                    } catch (Throwable t) {
                        unexpected.add(t);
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

        assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);
        assertEquals(10, success.get(), "success count");
        assertEquals(10, failure.get(), "business conflict count");
        assertQty("0", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发增加与扣减混合：最终数量正确")
    void concurrentIncreaseAndDecrease() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "100")));

        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    inventoryService.add(List.of(detail(WH1, SKU1, "1")));
                    return null;
                }));
            }
            for (int i = 0; i < 10; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    inventoryService.decreaseUnreserved(List.of(detail(WH1, SKU1, "1")));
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

        assertQty("100", inventoryQuantity(WH1, SKU1));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发反向移库：允许死锁失败，但失败事务必须完整回滚、不产生部分移库")
    void concurrentReverseMovement() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "100")));
        inventoryService.add(List.of(detail(WH2, SKU1, "100")));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        List<Throwable> unexpected = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        MovementOrderBo bo = new MovementOrderBo();
                        bo.setOrderNo("T-REV-MOVE-" + index);
                        bo.setSourceWarehouseId(index == 0 ? WH1 : WH2);
                        bo.setTargetWarehouseId(index == 0 ? WH2 : WH1);
                        bo.setOrderStatus(1);
                        MovementOrderDetailBo d = new MovementOrderDetailBo();
                        d.setSkuId(SKU1);
                        d.setQuantity(new BigDecimal("10"));
                        d.setSourceWarehouseId(index == 0 ? WH1 : WH2);
                        d.setTargetWarehouseId(index == 0 ? WH2 : WH1);
                        bo.setDetails(List.of(d));
                        movementOrderService.move(bo);
                        return 1;
                    } catch (DeadlockLoserDataAccessException e) {
                        // 允许死锁失败；下面断言事务完整回滚、总量不变
                        return 0;
                    } catch (Throwable t) {
                        unexpected.add(t);
                        return -1;
                    }
                }));
            }
            start.countDown();
            int success = 0;
            for (Future<Integer> f : futures) {
                success += f.get(30, TimeUnit.SECONDS);
            }
            assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);

            BigDecimal left = inventoryQuantity(WH1, SKU1);
            BigDecimal right = inventoryQuantity(WH2, SKU1);
            assertQty("200", left.add(right)); // 失败事务不得留下部分移库
            assertTrue(left.signum() >= 0 && right.signum() >= 0, "no negative inventory");
            if (success == 2) {
                assertQty("100", left);
                assertQty("100", right);
            } else {
                // 一个成功、一个死锁回滚：成功单保持总量不变
                assertTrue((left.compareTo(new BigDecimal("90")) == 0
                        && right.compareTo(new BigDecimal("110")) == 0)
                        || (left.compareTo(new BigDecimal("110")) == 0
                        && right.compareTo(new BigDecimal("90")) == 0),
                    "unexpected inventory after partial rollback: " + left + "/" + right);
            }
            assertEquals(success, jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_movement_order WHERE order_no LIKE 'T-REV-MOVE-%'",
                Integer.class));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 单并发确认（库存足够扣两次）：只扣一次、流水一条")
    void concurrentConfirmSameOrder() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long orderId = createPendingShipment("T-CONFIRM-SAME", SKU1, WH1, "4");

        runConcurrently(2, i -> {
            ShipmentOrderBo bo = new ShipmentOrderBo();
            bo.setId(orderId);
            bo.setOrderNo("T-CONFIRM-SAME");
            bo.setOptType(2L);
            bo.setWarehouseId(WH1);
            bo.setOrderStatus(1);
            ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
            d.setSkuId(SKU1);
            d.setWarehouseId(WH1);
            d.setQuantity(new BigDecimal("4"));
            bo.setDetails(List.of(d));
            shipmentOrderService.shipment(bo);
        });

        assertQty("6", inventoryQuantity(WH1, SKU1));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-CONFIRM-SAME'",
            Integer.class));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_shipment_order WHERE id=? AND order_status=1",
            Integer.class, orderId));
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 单确认与取消竞争：只允许一个终态")
    void concurrentConfirmAndCancel() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long orderId = createPendingShipment("T-CONFIRM-CANCEL", SKU1, WH1, "4");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Throwable> unexpected = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            Future<?> confirm = pool.submit(() -> {
                start.await();
                try {
                    ShipmentOrderBo bo = new ShipmentOrderBo();
                    bo.setId(orderId);
                    bo.setOrderNo("T-CONFIRM-CANCEL");
                    bo.setOptType(2L);
                    bo.setWarehouseId(WH1);
                    bo.setOrderStatus(1);
                    ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
                    d.setSkuId(SKU1);
                    d.setWarehouseId(WH1);
                    d.setQuantity(new BigDecimal("4"));
                    bo.setDetails(List.of(d));
                    shipmentOrderService.shipment(bo);
                } catch (ServiceException e) {
                    if (e.getCode() == null || e.getCode() != 409) {
                        unexpected.add(e);
                    }
                } catch (Throwable t) {
                    unexpected.add(t);
                }
                return null;
            });
            Future<?> cancel = pool.submit(() -> {
                start.await();
                try {
                    shipmentOrderService.deleteById(orderId);
                } catch (ServiceException e) {
                    if (e.getCode() == null || e.getCode() != 409) {
                        unexpected.add(e);
                    }
                } catch (Throwable t) {
                    unexpected.add(t);
                }
                return null;
            });
            start.countDown();
            confirm.get(30, TimeUnit.SECONDS);
            cancel.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);

        Integer status = jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, orderId);
        BigDecimal qty = inventoryQuantity(WH1, SKU1);
        if (status == 1) {
            assertQty("6", qty);
            assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-CONFIRM-CANCEL'",
                Integer.class));
        } else {
            assertEquals(-1, status);
            assertQty("10", qty);
            assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-CONFIRM-CANCEL'",
                Integer.class));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 单并发取消：幂等，只有一个 INVALID")
    void concurrentCancelSameOrder() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        Long orderId = createPendingShipment("T-CANCEL-SAME", SKU1, WH1, "1");
        runConcurrently(2, i -> shipmentOrderService.deleteById(orderId));
        assertEquals(-1, jdbc.queryForObject(
            "SELECT order_status FROM wms_shipment_order WHERE id=?", Integer.class, orderId));
    }

    private Long createPendingShipment(String orderNo, long skuId, long warehouseId, String qty) {
        ShipmentOrderBo bo = new ShipmentOrderBo();
        bo.setOrderNo(orderNo);
        bo.setOptType(2L);
        bo.setWarehouseId(warehouseId);
        bo.setOrderStatus(0);
        ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
        d.setSkuId(skuId);
        d.setWarehouseId(warehouseId);
        d.setQuantity(new BigDecimal(qty));
        bo.setDetails(List.of(d));
        return shipmentOrderService.insertByBo(bo);
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 入库单并发完成：只增加一次")
    void concurrentReceiveSameOrder() throws Exception {
        ReceiptOrderBo create = new ReceiptOrderBo();
        create.setOrderNo("T-RECEIPT-SAME");
        create.setOptType(1L);
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        ReceiptOrderDetailBo d = new ReceiptOrderDetailBo();
        d.setSkuId(SKU1);
        d.setWarehouseId(WH1);
        d.setQuantity(BigDecimal.ONE);
        create.setDetails(List.of(d));
        Long id = receiptOrderService.insertByBo(create);

        runConcurrently(2, i -> {
            ReceiptOrderBo bo = new ReceiptOrderBo();
            bo.setId(id);
            bo.setOrderNo("T-RECEIPT-SAME");
            bo.setOptType(1L);
            bo.setWarehouseId(WH1);
            bo.setOrderStatus(1);
            bo.setDetails(List.of(d));
            receiptOrderService.receive(bo);
        });

        assertQty("1", inventoryQuantity(WH1, SKU1));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-RECEIPT-SAME'",
            Integer.class));
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 移库单并发完成：只移一次")
    void concurrentMoveSameOrder() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        MovementOrderBo create = new MovementOrderBo();
        create.setOrderNo("T-MOVE-SAME");
        create.setSourceWarehouseId(WH1);
        create.setTargetWarehouseId(WH2);
        create.setOrderStatus(0);
        MovementOrderDetailBo d = new MovementOrderDetailBo();
        d.setSkuId(SKU1);
        d.setQuantity(new BigDecimal("2"));
        d.setSourceWarehouseId(WH1);
        d.setTargetWarehouseId(WH2);
        create.setDetails(List.of(d));
        movementOrderService.insertByBo(create);
        Long id = create.getId();

        runConcurrently(2, i -> {
            MovementOrderBo bo = new MovementOrderBo();
            bo.setId(id);
            bo.setOrderNo("T-MOVE-SAME");
            bo.setSourceWarehouseId(WH1);
            bo.setTargetWarehouseId(WH2);
            bo.setOrderStatus(1);
            bo.setDetails(List.of(d));
            movementOrderService.move(bo);
        });

        assertQty("8", inventoryQuantity(WH1, SKU1));
        assertQty("2", inventoryQuantity(WH2, SKU1));
        assertEquals(2, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-MOVE-SAME'",
            Integer.class));
    }

    @Test
    @Timeout(60)
    @DisplayName("同一 PENDING 盘库单并发完成：只设置一次")
    void concurrentCheckSameOrder() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "10")));
        CheckOrderBo create = new CheckOrderBo();
        create.setOrderNo("T-CHECK-SAME");
        create.setWarehouseId(WH1);
        create.setOrderStatus(0);
        CheckOrderDetailBo d = new CheckOrderDetailBo();
        d.setSkuId(SKU1);
        d.setWarehouseId(WH1);
        d.setQuantity(new BigDecimal("10"));
        d.setCheckQuantity(new BigDecimal("7"));
        create.setDetails(List.of(d));
        checkOrderService.insertByBo(create);
        Long id = create.getId();

        runConcurrently(2, i -> {
            CheckOrderBo bo = new CheckOrderBo();
            bo.setId(id);
            bo.setOrderNo("T-CHECK-SAME");
            bo.setWarehouseId(WH1);
            bo.setOrderStatus(1);
            bo.setDetails(List.of(d));
            checkOrderService.check(bo);
        });

        assertQty("7", inventoryQuantity(WH1, SKU1));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-CHECK-SAME'",
            Integer.class));
    }

    @Test
    @Timeout(60)
    @DisplayName("并发创建同一出库单号：唯一索引兜底，只有一个成功")
    void concurrentDuplicateShipmentOrderNo() throws Exception {
        inventoryService.add(List.of(detail(WH1, SKU1, "100")));
        int threads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        List<Throwable> unexpected = new java.util.concurrent.CopyOnWriteArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        ShipmentOrderBo bo = new ShipmentOrderBo();
                        bo.setOrderNo("T-DUP-ORDER-1");
                        bo.setOptType(2L);
                        bo.setWarehouseId(WH1);
                        bo.setOrderStatus(0);
                        ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
                        d.setSkuId(SKU1);
                        d.setWarehouseId(WH1);
                        d.setQuantity(BigDecimal.ONE);
                        bo.setDetails(List.of(d));
                        shipmentOrderService.insertByBo(bo);
                        return 1;
                    } catch (ServiceException e) {
                        if (e.getCode() != null && e.getCode() == 409) {
                            return 0;
                        }
                        unexpected.add(e);
                        return -1;
                    } catch (Throwable t) {
                        unexpected.add(t);
                        return -1;
                    }
                }));
            }
            start.countDown();
            int success = 0;
            for (Future<Integer> f : futures) {
                success += f.get(30, TimeUnit.SECONDS);
            }
            assertTrue(unexpected.isEmpty(), "unexpected errors: " + unexpected);
            assertEquals(1, success, "only one concurrent insert should succeed");
            assertEquals(1, count("wms_shipment_order WHERE order_no='T-DUP-ORDER-1'"));
        } finally {
            pool.shutdownNow();
        }
    }

    private void runConcurrently(int threads, ThrowingIntConsumer action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        List<Throwable> errors = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final int index = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        action.accept(index);
                    } catch (Throwable t) {
                        synchronized (errors) {
                            errors.add(t);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                try {
                    f.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    errors.add(e.getCause());
                }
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

    private void assertQty(String expected, BigDecimal actual) {
        assertTrue(actual != null, "quantity should not be null");
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual);
    }
}
