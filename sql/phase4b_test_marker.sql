-- 仅用于本项目隔离测试库；CommonTestBase 清理前必须校验该标记
CREATE TABLE IF NOT EXISTS wms_test_marker (
  id INT NOT NULL PRIMARY KEY,
  marker VARCHAR(32) NOT NULL,
  UNIQUE KEY uk_marker (marker)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO wms_test_marker (id, marker)
VALUES (1, 'WMS_TEST_ONLY')
ON DUPLICATE KEY UPDATE marker = VALUES(marker);
