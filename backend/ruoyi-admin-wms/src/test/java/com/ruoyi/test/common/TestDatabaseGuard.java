package com.ruoyi.test.common;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 测试库安全门禁：任何 DELETE/TRUNCATE 之前必须通过。
 * 不能仅凭 Spring profile 名判断目标库是否安全。
 */
public final class TestDatabaseGuard {

    public static final String MARKER = "WMS_TEST_ONLY";
    private static final String MARKER_TABLE = "wms_test_marker";

    private TestDatabaseGuard() {
    }

    public static void assertSafe(JdbcTemplate jdbc) {
        String database;
        try {
            database = jdbc.queryForObject("SELECT DATABASE()", String.class);
        } catch (Exception e) {
            throw new IllegalStateException("无法确认测试数据库身份", e);
        }
        if (!"wms_test".equals(database) && !"wms_s1_test".equals(database)) {
            throw new IllegalStateException(
                "拒绝清理非本项目测试库：" + database + "（只允许 wms_test / wms_s1_test）");
        }
        Integer markerCount;
        try {
            markerCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + MARKER_TABLE + " WHERE marker = ?",
                Integer.class, MARKER);
        } catch (Exception e) {
            throw new IllegalStateException("测试库缺少隔离标记表/标记", e);
        }
        if (markerCount == null || markerCount != 1) {
            throw new IllegalStateException("测试库隔离标记不匹配");
        }
    }
}
