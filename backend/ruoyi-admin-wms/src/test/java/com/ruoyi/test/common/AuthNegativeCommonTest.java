package com.ruoyi.test.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 未登录访问库存写接口：必须被认证拦截，不能落库。
 */
@Tag("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthNegativeCommonTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @DisplayName("未登录 POST /wms/inventory 返回 401，不执行业务")
    void noTokenRejected() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<String> request = new HttpEntity<>(
            "{\"skuId\":9201,\"warehouseId\":9001,\"quantity\":1}", headers);

        ResponseEntity<String> response = restTemplate.postForEntity(
            "http://127.0.0.1:" + port + "/wms/inventory", request, String.class);

        assertNotNull(response.getBody());
        JsonNode body = new ObjectMapper().readTree(response.getBody());
        assertEquals(401, body.path("code").asInt(),
            "expected 401 but body was " + response.getBody());
    }
}
