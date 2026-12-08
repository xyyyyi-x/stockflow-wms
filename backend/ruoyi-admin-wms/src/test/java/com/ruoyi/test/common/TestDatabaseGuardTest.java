package com.ruoyi.test.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A-R10：错误测试数据库目标必须被拒绝。
 */
@Tag("dev")
class TestDatabaseGuardTest {

    private JdbcTemplate jdbc(String database) {
        String user = System.getenv().getOrDefault("WMS_TEST_DB_USERNAME", "root");
        String password = System.getenv().getOrDefault("WMS_TEST_DB_PASSWORD", "");
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setUrl("jdbc:mysql://127.0.0.1:13306/" + database
            + "?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8");
        ds.setUsername(user);
        ds.setPassword(password);
        return new JdbcTemplate(ds);
    }

    @Test
    @DisplayName("wms_test 通过安全门禁")
    void safeTestDatabasePasses() {
        assertDoesNotThrow(() -> TestDatabaseGuard.assertSafe(jdbc("wms_test")));
    }

    @Test
    @DisplayName("wms_dev 被安全门禁拒绝")
    void devDatabaseRejected() {
        assertThrows(IllegalStateException.class,
            () -> TestDatabaseGuard.assertSafe(jdbc("wms_dev")));
    }

    @Test
    @DisplayName("wms_verify 被安全门禁拒绝")
    void verifyDatabaseRejected() {
        assertThrows(IllegalStateException.class,
            () -> TestDatabaseGuard.assertSafe(jdbc("wms_verify")));
    }
}
