#!/usr/bin/env bash
# 阶段五迁移门禁：m1 / m2 / verify
# 预检或结构不完整时在 DDL 前非零退出；不自动清理脏数据。
set -euo pipefail

MODE="${1:-verify}"
HOST="${WMS_DB_HOST:-127.0.0.1}"
PORT="${WMS_DB_PORT:-13306}"
USER="${WMS_DB_USER:-root}"
DB="${WMS_DB_NAME:?WMS_DB_NAME is required}"
PASSWORD="${WMS_DB_PASSWORD:?WMS_DB_PASSWORD is required}"
BASE_DIR="$(cd "$(dirname "$0")" && pwd)"

fail() { echo "GATE_FAIL: $*" >&2; exit 1; }

case "$DB" in
  wms_dev|wms_test|wms_m1_demo|wms_s1_dev|wms_s1_test|wms_s1_demo|wms_final_demo|wms_m1_gate_negative|wms_s1_gate_negative)
    ;;
  *) fail "refuse database '$DB' (not in project allowlist)" ;;
esac

mysql_q() {
  MYSQL_PWD="$PASSWORD" mysql -h "$HOST" -P "$PORT" -u "$USER" \
    --default-character-set=utf8mb4 -N -B "$DB" -e "$1"
}
mysql_file() {
  MYSQL_PWD="$PASSWORD" mysql -h "$HOST" -P "$PORT" -u "$USER" \
    --default-character-set=utf8mb4 "$DB" < "$1"
}
must_zero() { local label="$1" sql="$2" v; v="$(mysql_q "$sql")"; [ "$v" = "0" ] || fail "$label=$v"; }
must_empty() { local label="$1" sql="$2" v; v="$(mysql_q "$sql")"; [ -z "$v" ] || fail "$label: $v"; }

actual_db="$(mysql_q 'SELECT DATABASE()')"
[ "$actual_db" = "$DB" ] || fail "connected database '$actual_db' != requested '$DB'"
case "$(mysql_q 'SELECT @@sql_mode')" in
  *STRICT_TRANS_TABLES*) ;;
  *) fail "STRICT_TRANS_TABLES missing" ;;
esac

# 公共数据预检
must_empty "duplicate_inventory_key" \
  "SELECT CONCAT(sku_id,':',warehouse_id,':',c) FROM (SELECT sku_id,warehouse_id,COUNT(*) c FROM wms_inventory GROUP BY sku_id,warehouse_id HAVING c>1) t"
must_zero "null_keys_or_qty" \
  "SELECT COUNT(*) FROM wms_inventory WHERE sku_id IS NULL OR warehouse_id IS NULL OR quantity IS NULL"
must_zero "negative_qty" \
  "SELECT COUNT(*) FROM wms_inventory WHERE quantity < 0"
must_zero "qty_scale_gt_2" \
  "SELECT COUNT(*) FROM wms_inventory WHERE quantity <> ROUND(quantity,2)"
must_zero "orphan_inventory" \
  "SELECT COUNT(*) FROM wms_inventory i LEFT JOIN wms_item_sku s ON s.id=i.sku_id LEFT JOIN wms_warehouse w ON w.id=i.warehouse_id WHERE s.id IS NULL OR w.id IS NULL"
must_empty "duplicate_shipment_order_no" \
  "SELECT CONCAT(order_no,':',c) FROM (SELECT order_no,COUNT(*) c FROM wms_shipment_order GROUP BY order_no HAVING c>1) t"
must_zero "null_or_empty_order_no" \
  "SELECT COUNT(*) FROM wms_shipment_order WHERE order_no IS NULL OR TRIM(order_no)=''"
must_zero "invalid_shipment_status" \
  "SELECT COUNT(*) FROM wms_shipment_order WHERE order_status IS NULL OR order_status NOT IN (-1,0,1)"

col_spec() {
  mysql_q "SELECT CONCAT(is_nullable,'|',column_type,'|',COALESCE(column_default,'NULL')) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='$1' AND column_name='$2'"
}
idx_spec() {
  mysql_q "SELECT CONCAT(MAX(non_unique),'|',COALESCE(GROUP_CONCAT(column_name ORDER BY seq_in_index),'')) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='$1' AND index_name='$2'"
}
expect_col() {
  local table="$1" col="$2" expected="$3" actual
  actual="$(col_spec "$table" "$col")"
  [ "$actual" = "$expected" ] || fail "column $table.$col spec='$actual' expected='$expected'"
}
expect_idx() {
  local table="$1" idx="$2" expected="$3" actual
  actual="$(idx_spec "$table" "$idx")"
  [ "$actual" = "$expected" ] || fail "index $table.$idx spec='$actual' expected='$expected'"
}
fk_count() {
  mysql_q "SELECT COUNT(*) FROM information_schema.referential_constraints rc JOIN information_schema.key_column_usage k ON k.constraint_schema=rc.constraint_schema AND k.constraint_name=rc.constraint_name WHERE rc.constraint_schema=DATABASE() AND rc.table_name='wms_inventory' AND rc.constraint_name='$1' AND k.referenced_table_name='$2'"
}

verify_m1() {
  expect_col wms_inventory sku_id "NO|bigint(20)|NULL"
  expect_col wms_inventory warehouse_id "NO|bigint(20)|NULL"
  expect_col wms_inventory quantity "NO|decimal(20,2)|0.00"
  expect_idx wms_inventory uk_sku_warehouse "0|sku_id,warehouse_id"
  expect_col wms_shipment_order order_no "NO|varchar(22)|NULL"
  expect_col wms_shipment_order order_status "NO|tinyint(4)|0"
  expect_idx wms_shipment_order uk_shipment_order_no "0|order_no"
}
verify_r1() {
  [ "$(fk_count fk_inventory_sku wms_item_sku)" = "1" ] || fail "missing fk_inventory_sku"
  [ "$(fk_count fk_inventory_warehouse wms_warehouse)" = "1" ] || fail "missing fk_inventory_warehouse"
}
verify_m2() {
  expect_col wms_inventory reserved_quantity "NO|decimal(20,2)|0.00"
  local n; n="$(mysql_q "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='wms_inventory_reservation_log'")"
  [ "$n" = "1" ] || fail "missing wms_inventory_reservation_log"
  expect_col wms_inventory_reservation_log operation "NO|tinyint(4)|NULL"
  expect_col wms_inventory_reservation_log quantity "NO|decimal(20,2)|NULL"
  expect_col wms_inventory_reservation_log reserved_before "NO|decimal(20,2)|NULL"
  expect_col wms_inventory_reservation_log reserved_after "NO|decimal(20,2)|NULL"
  expect_idx wms_inventory_reservation_log uk_detail_operation "0|detail_id,operation"
}

m1_ok=0; m2_ok=0; r1_ok=0
(verify_m1) >/dev/null 2>&1 && m1_ok=1 || true
(verify_r1) >/dev/null 2>&1 && r1_ok=1 || true
(verify_m2) >/dev/null 2>&1 && m2_ok=1 || true

# 检测“部分迁移”：存在预期结构的一部分但不是完整结构
m1_any="$(mysql_q "SELECT (SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name IN ('wms_inventory','wms_shipment_order') AND index_name IN ('uk_sku_warehouse','uk_shipment_order_no')) + (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND ((table_name='wms_inventory' AND column_name IN ('sku_id','warehouse_id','quantity')) OR (table_name='wms_shipment_order' AND column_name IN ('order_no','order_status'))) AND is_nullable='NO')")"
m2_any="$(mysql_q "SELECT (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='wms_inventory' AND column_name='reserved_quantity') + (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='wms_inventory_reservation_log')")"

if [ "$m1_ok" != "1" ] && [ "$m1_any" != "0" ]; then
  fail "partial M1 structure detected (index/column); stop and inspect manually"
fi
if [ "$m2_ok" != "1" ] && [ "$m2_any" != "0" ]; then
  fail "partial M2 structure detected (reserved/log table); stop and inspect manually"
fi

case "$MODE" in
  m1)
    if [ "$m1_ok" = "1" ]; then
      echo "GATE_PASS: M1 already complete"
    else
      echo "GATE_OK: applying M1"
      mysql_file "$BASE_DIR/phase4a_m1_common.sql"
      verify_m1
      echo "GATE_PASS: M1"
    fi
    ;;
  m2)
    [ "$m1_ok" = "1" ] || fail "M2 requires complete M1"
    [ "$r1_ok" = "1" ] || fail "M2 requires R1 foreign keys"
    if [ "$m2_ok" = "1" ]; then
      echo "GATE_PASS: M2 already complete (PENDING allowed for structural verify)"
    else
      must_zero "pending_shipments_before_m2" \
        "SELECT COUNT(*) FROM wms_shipment_order WHERE order_status=0"
      echo "GATE_OK: applying M2"
      mysql_file "$BASE_DIR/phase4b_m2_reservation.sql"
      verify_m2
      echo "GATE_PASS: M2"
    fi
    ;;
  verify)
    [ "$m1_ok" = "1" ] || fail "verify requires complete M1"
    [ "$r1_ok" = "1" ] || fail "verify requires R1 foreign keys"
    [ "$m2_ok" = "1" ] || fail "verify requires complete M2"
    echo "GATE_PASS: verify (M1+R1+M2 complete; PENDING allowed)"
    ;;
  *) fail "unknown mode '$MODE' (m1|m2|verify)" ;;
esac
