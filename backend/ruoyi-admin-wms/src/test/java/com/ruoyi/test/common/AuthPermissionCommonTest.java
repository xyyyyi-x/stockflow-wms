package com.ruoyi.test.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A-R09：已登录但无权限用户不能调用库存/出库接口；拒绝后不产生数据。
 */
@Tag("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthPermissionCommonTest {

    private static final long NO_PERM_ROLE_ID = 990000000000000001L;
    private static final long NO_PERM_USER_ID = 990000000000000002L;
    private static final long RECEIPT_ROLE_ID = 990000000000000003L;
    private static final long SHIPMENT_ROLE_ID = 990000000000000004L;
    private static final long RECEIPT_USER_ID = 990000000000000005L;
    private static final long SHIPMENT_USER_ID = 990000000000000006L;
    private static final long RECEIPT_MENU_ID = 1818466281474822145L;
    private static final long SHIPMENT_MENU_ID = 1818854933803638785L;

    @LocalServerPort
    private int port;
    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void ensureNoPermissionUser() {
        String adminHash = jdbc.queryForObject(
            "SELECT password FROM sys_user WHERE user_id=1", String.class);
        jdbc.update("INSERT INTO sys_role (role_id, role_name, role_key, role_sort, data_scope, menu_check_strictly, dept_check_strictly, status, del_flag) "
                + "VALUES (?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE role_key=VALUES(role_key)",
            NO_PERM_ROLE_ID, "无权限测试角色", "noperm", 99, "1", 1, 1, "1", "0");
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag) "
                + "VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE password=VALUES(password)",
            NO_PERM_USER_ID, null, "noperm", "noperm", "sys_user", adminHash, "1", "0");
        jdbc.update("INSERT IGNORE INTO sys_user_role (user_id, role_id) VALUES (?,?)",
            NO_PERM_USER_ID, NO_PERM_ROLE_ID);
        ensureRoleUser(RECEIPT_ROLE_ID, RECEIPT_USER_ID, "receiptonly", adminHash, RECEIPT_MENU_ID);
        ensureRoleUser(SHIPMENT_ROLE_ID, SHIPMENT_USER_ID, "shipmentonly", adminHash, SHIPMENT_MENU_ID);
    }

    private void ensureRoleUser(long roleId, long userId, String userName,
                                String adminHash, long menuId) {
        jdbc.update("INSERT INTO sys_role (role_id, role_name, role_key, role_sort, data_scope, menu_check_strictly, dept_check_strictly, status, del_flag) "
                + "VALUES (?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE role_key=VALUES(role_key)",
            roleId, userName + "角色", userName, 98, "1", 1, 1, "1", "0");
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag) "
                + "VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE password=VALUES(password)",
            userId, null, userName, userName, "sys_user", adminHash, "1", "0");
        jdbc.update("INSERT IGNORE INTO sys_user_role (user_id, role_id) VALUES (?,?)", userId, roleId);
        jdbc.update("INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES (?,?)", roleId, menuId);
    }

    @Test
    @DisplayName("无权限用户创建出库单：403，不落库")
    void noPermissionCannotCreateShipment() throws Exception {
        String token = loginNoPermissionUser();
        long before = count("wms_shipment_order");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        HttpEntity<String> request = new HttpEntity<>(
            "{\"orderNo\":\"T-NOPERM-1\",\"optType\":2,\"warehouseId\":9001,"
                + "\"details\":[{\"skuId\":9201,\"quantity\":1,\"warehouseId\":9001}]}", headers);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder", request, String.class);

        assertNotNull(response.getBody());
        JsonNode body = new ObjectMapper().readTree(response.getBody());
        assertEquals(403, body.path("code").asInt(),
            "expected business code 403 but body was " + response.getBody());
        assertEquals(before, count("wms_shipment_order"));
    }

    @Test
    @DisplayName("无权限用户直接写库存：403，不落库")
    void noPermissionCannotWriteInventory() throws Exception {
        String token = loginNoPermissionUser();
        long before = count("wms_inventory");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(token);
        HttpEntity<String> request = new HttpEntity<>(
            "{\"skuId\":9201,\"warehouseId\":9001,\"quantity\":1}", headers);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "http://127.0.0.1:" + port + "/wms/inventory", request, String.class);

        assertNotNull(response.getBody());
        JsonNode body = new ObjectMapper().readTree(response.getBody());
        assertEquals(403, body.path("code").asInt(),
            "expected business code 403 but body was " + response.getBody());
        assertEquals(before, count("wms_inventory"));
    }

    @Test
    @DisplayName("无权限用户确认/取消出库：403，不产生库存副作用")
    void noPermissionCannotConfirmOrCancel() throws Exception {
        String token = loginNoPermissionUser();
        long orderBefore = count("wms_shipment_order");
        long inventoryBefore = count("wms_inventory");
        long logBefore = jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log", Long.class);

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        ResponseEntity<String> confirm = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/1/confirm",
            org.springframework.http.HttpMethod.PUT,
            new HttpEntity<>(headers), String.class);
        assertEquals(403, new ObjectMapper().readTree(confirm.getBody()).path("code").asInt(),
            "confirm body=" + confirm.getBody());

        ResponseEntity<String> cancel = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/1/cancel",
            org.springframework.http.HttpMethod.PUT,
            new HttpEntity<>(headers), String.class);
        assertEquals(403, new ObjectMapper().readTree(cancel.getBody()).path("code").asInt(),
            "cancel body=" + cancel.getBody());

        assertEquals(orderBefore, count("wms_shipment_order"));
        assertEquals(inventoryBefore, count("wms_inventory"));
        assertEquals(logBefore, jdbc.queryForObject(
            "SELECT COUNT(*) FROM wms_inventory_reservation_log", Long.class));
    }

    @Test
    @DisplayName("权限隔离：入库权限不能调出库查询，出库权限不能调入仓查询")
    void shipmentAndReceiptPermissionsIsolated() throws Exception {
        String receiptToken = login("receiptonly");
        String shipmentToken = login("shipmentonly");

        HttpHeaders receiptHeaders = new HttpHeaders();
        receiptHeaders.setBearerAuth(receiptToken);
        HttpHeaders shipmentHeaders = new HttpHeaders();
        shipmentHeaders.setBearerAuth(shipmentToken);

        ResponseEntity<String> receiptOnShipment = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/getIdByNo?orderNo=NOPE",
            HttpMethod.GET, new HttpEntity<>(receiptHeaders), String.class);
        assertEquals(403, new ObjectMapper().readTree(receiptOnShipment.getBody()).path("code").asInt());

        ResponseEntity<String> receiptOnReceipt = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/receiptOrder/getIdByNo?orderNo=NOPE",
            HttpMethod.GET, new HttpEntity<>(receiptHeaders), String.class);
        assertEquals(200, new ObjectMapper().readTree(receiptOnReceipt.getBody()).path("code").asInt());

        ResponseEntity<String> shipmentOnShipment = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/getIdByNo?orderNo=NOPE",
            HttpMethod.GET, new HttpEntity<>(shipmentHeaders), String.class);
        assertEquals(200, new ObjectMapper().readTree(shipmentOnShipment.getBody()).path("code").asInt());

        ResponseEntity<String> shipmentOnReceipt = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/receiptOrder/getIdByNo?orderNo=NOPE",
            HttpMethod.GET, new HttpEntity<>(shipmentHeaders), String.class);
        assertEquals(403, new ObjectMapper().readTree(shipmentOnReceipt.getBody()).path("code").asInt());

        ResponseEntity<String> receiptConfirm = restTemplate.exchange(
            "http://127.0.0.1:" + port + "/wms/shipmentOrder/1/confirm",
            HttpMethod.PUT, new HttpEntity<>(receiptHeaders), String.class);
        assertEquals(403, new ObjectMapper().readTree(receiptConfirm.getBody()).path("code").asInt());
    }

    private String loginNoPermissionUser() throws Exception {
        return login("noperm");
    }

    private String login(String username) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> request = new HttpEntity<>(
            "{\"username\":\"" + username + "\",\"password\":\"admin123\"}", headers);
        ResponseEntity<String> response = restTemplate.postForEntity(
            "http://127.0.0.1:" + port + "/login", request, String.class);
        assertNotNull(response.getBody());
        JsonNode body = new ObjectMapper().readTree(response.getBody());
        assertEquals(200, body.path("code").asInt(), "login failed: " + response.getBody());
        return body.path("data").path("token").asText();
    }

    private long count(String table) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return n == null ? 0 : n;
    }
}
