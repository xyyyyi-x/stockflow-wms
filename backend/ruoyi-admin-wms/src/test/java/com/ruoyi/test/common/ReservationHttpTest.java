package com.ruoyi.test.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.service.ShipmentOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * B-R09：超过 Redis 5 秒防重窗口后的真实 HTTP 重复确认，应由业务状态幂等兜底。
 */
@Tag("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ReservationHttpTest {

    private static final long WH = 9401L;
    private static final long ITEM = 9401L;
    private static final long SKU = 9401L;

    @LocalServerPort
    private int port;
    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ShipmentOrderService shipmentOrderService;

    @BeforeEach
    void reset() {
        TestDatabaseGuard.assertSafe(jdbc);
        jdbc.execute("DELETE FROM wms_inventory_reservation_log");
        jdbc.execute("DELETE FROM wms_inventory_history");
        jdbc.execute("DELETE FROM wms_inventory");
        jdbc.execute("DELETE FROM wms_shipment_order_detail");
        jdbc.execute("DELETE FROM wms_shipment_order");
        jdbc.execute("DELETE FROM wms_item_sku");
        jdbc.execute("DELETE FROM wms_item");
        jdbc.execute("DELETE FROM wms_warehouse");
        jdbc.update("INSERT INTO wms_warehouse (id,warehouse_code,warehouse_name,order_num) VALUES (?,?,?,?)",
            WH, "HTTPWH", "HTTP测试仓", 1);
        jdbc.update("INSERT INTO wms_item (id,item_name,item_category,unit) VALUES (?,?,?,?)",
            ITEM, "HTTP测试物料", "1", "pcs");
        jdbc.update("INSERT INTO wms_item_sku (id,sku_name,item_id,sku_code) VALUES (?,?,?,?)",
            SKU, "HTTP测试SKU", ITEM, "HTTPSKU");
        jdbc.update("INSERT INTO wms_inventory (sku_id,warehouse_id,quantity,reserved_quantity,create_time) VALUES (?,?,?,?,NOW(3))",
            SKU, WH, new BigDecimal("10"), BigDecimal.ZERO);
    }

    @Test
    @DisplayName("超过 5 秒后真实 HTTP 重复确认：幂等，不重复扣减")
    void repeatConfirmAfterRepeatSubmitWindow() throws Exception {
        ShipmentOrderBo bo = new ShipmentOrderBo();
        bo.setOrderNo("T-HTTP-REPEAT");
        bo.setOptType(2L);
        bo.setWarehouseId(WH);
        bo.setOrderStatus(0);
        ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
        d.setSkuId(SKU);
        d.setWarehouseId(WH);
        d.setQuantity(new BigDecimal("2"));
        bo.setDetails(List.of(d));
        Long id = shipmentOrderService.insertByBo(bo);

        String token = login();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        HttpEntity<Void> request = new HttpEntity<>(headers);

        ResponseEntity<String> first = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/" + id + "/confirm",
            HttpMethod.PUT, request, String.class);
        assertNotNull(first.getBody());
        assertEquals(200, new ObjectMapper().readTree(first.getBody()).path("code").asInt());

        // 超过 Redis RepeatSubmit 默认 5s
        Thread.sleep(6000);

        ResponseEntity<String> second = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/" + id + "/confirm",
            HttpMethod.PUT, request, String.class);
        JsonNode secondBody = new ObjectMapper().readTree(second.getBody());
        assertEquals(200, secondBody.path("code").asInt(), "second body=" + second.getBody());

        assertEquals(0, new BigDecimal("8").compareTo(jdbc.queryForObject(
            "SELECT quantity FROM wms_inventory WHERE sku_id=? AND warehouse_id=?",
            BigDecimal.class, SKU, WH)));
        assertEquals(0, new BigDecimal("0").compareTo(jdbc.queryForObject(
            "SELECT reserved_quantity FROM wms_inventory WHERE sku_id=? AND warehouse_id=?",
            BigDecimal.class, SKU, WH)));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_history WHERE order_no='T-HTTP-REPEAT'",
            Integer.class));
        assertEquals(1, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log WHERE order_no='T-HTTP-REPEAT' AND operation=3",
            Integer.class));
    }

    private String login() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> request = new HttpEntity<>(
            "{\"username\":\"admin\",\"password\":\"admin123\"}", headers);
        ResponseEntity<String> response = restTemplate.postForEntity(
            "http://127.0.0.1:" + port + "/login", request, String.class);
        JsonNode body = new ObjectMapper().readTree(response.getBody());
        assertEquals(200, body.path("code").asInt(), "login body=" + response.getBody());
        return body.path("data").path("token").asText();
    }
}
