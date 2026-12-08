# 库存预占与出库一致性设计

## 1. 库存模型

```text
现存库存 quantity
预占库存 reserved_quantity
可用库存 available = quantity - reserved_quantity
```

约束：

- `quantity >= 0`
- `reserved_quantity >= 0`
- `quantity >= reserved_quantity`
- `(sku_id, warehouse_id)` 联合唯一

## 2. 出库单状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING: 创建出库单
    PENDING --> FINISH: 确认出库
    PENDING --> INVALID: 取消出库
    FINISH --> FINISH: 重复确认幂等
    INVALID --> INVALID: 重复取消幂等
    FINISH --> [*]
    INVALID --> [*]
```

| 状态 | 值 | 预占含义 |
|---|---:|---|
| PENDING | 0 | 占用 `reserved_quantity` |
| FINISH | 1 | 已核销，`quantity` 与 `reserved_quantity` 同减 |
| INVALID | -1 | 已释放，单据保留用于审计 |

## 3. 创建：预占库存

创建出库单与预占在同一事务内完成：

```mermaid
sequenceDiagram
    participant UI as 前端
    participant API as ShipmentOrderController
    participant S as ShipmentOrderService
    participant I as InventoryService
    participant DB as MySQL

    UI->>API: POST /wms/shipmentOrder
    API->>S: insertByBo
    S->>DB: 插入 PENDING 单据与明细
    S->>I: reserve(details)
    I->>DB: UPDATE wms_inventory
    Note right of DB: quantity - reserved >= qty
    alt 任一 SKU 可用不足
        DB-->>S: 更新 0 行
        S-->>UI: 整单回滚 + 409
    else 全部预占成功
        I->>DB: 写 RESERVE 日志
        S-->>UI: 返回出库单 ID
    end
```

原子预占 SQL（简化）：

```sql
UPDATE wms_inventory
SET reserved_quantity = reserved_quantity + #{quantity}
WHERE sku_id = #{skuId}
  AND warehouse_id = #{warehouseId}
  AND quantity - reserved_quantity >= #{quantity};
```

## 4. 确认：核销预占

```mermaid
sequenceDiagram
    participant UI as 前端
    participant S as ShipmentOrderService
    participant DB as MySQL

    UI->>S: PUT /wms/shipmentOrder/{id}/confirm
    S->>DB: UPDATE order SET status=FINISH WHERE id=? AND status=PENDING
    alt claim = 1
        S->>DB: 读取持久化明细
        S->>DB: UPDATE inventory SET quantity=quantity-q, reserved=reserved-q
        S->>DB: 写 CONSUME 日志 + 库存流水
    else claim = 0
        S->>DB: SELECT ... FOR UPDATE
        alt 已是 FINISH
            S-->>UI: 200（幂等）
        else 已 INVALID / 非法状态
            S-->>UI: 409
        end
    end
```

关键点：

- 只使用数据库持久化明细，不信任客户端提交的明细。
- 状态抢占使用条件更新，只有一个请求能从 PENDING 进入 FINISH。
- `consume` 同时校验 `quantity >= q` 与 `reserved_quantity >= q`。
- 重复确认在状态已经是 FINISH 时直接返回，不再扣减。

## 5. 取消：释放预占

- 先对出库单行执行 `SELECT ... FOR UPDATE`。
- FINISH 单拒绝取消。
- PENDING 单条件更新为 INVALID。
- 释放本单全部预占，写 RELEASE 日志。
- 重复取消直接返回 200，保留 INVALID 状态。

## 6. 并发控制

本实现不依赖分布式锁，主要使用数据库能力：

| 手段 | 作用 |
|---|---|
| `UPDATE ... WHERE quantity - reserved >= qty` | 原子判断并占用可用库存，避免超卖 |
| `(sku_id, warehouse_id)` 唯一索引 | 防止同一仓库 + SKU 生成重复库存行 |
| `UPDATE order SET status=? WHERE status=PENDING` | 抢占唯一终态，避免重复核销 |
| `SELECT ... FOR UPDATE` | 取消/确认竞争时读取当前最新状态 |
| 事务边界 | 单据、库存、日志、流水同事务提交或回滚 |
| `@RepeatSubmit` | 短间隔重复 HTTP 请求保护 |

已覆盖的并发场景包括：多请求竞争有限库存、同单并发确认、确认与取消竞争、并发库存流水、盘库竞态、反向移库死锁回滚。

## 7. 其他库存路径

- 入库：`quantity = quantity + qty`，不覆盖 `reserved_quantity`。
- 移库：源仓使用 `quantity - reserved >= qty` 扣减，只动未预占库存。
- 盘库：目标数量必须 `>= reserved_quantity`，差额写库存流水。
- 直接库存 CRUD / 明细写 / 流水写：后端返回 409，防止绕过业务链路。

## 8. 聚合对账

`sql/phase4b_reconcile.sql` 检查：

1. `reserved_quantity` 是否等于所有 PENDING 出库明细汇总；
2. 是否存在负预占或 `quantity < reserved`；
3. PENDING 明细是否存在对应库存行。

实际验收与发布前复验结果均为：

```text
reserved_mismatch = 0
pending_without_stock = 0
```

## 9. 设计取舍

- 预占在创建出库单时发生，确保销售承诺先锁定库存。
- 不支持编辑 PENDING 单据，避免明细变化导致预占重算；需要修改时取消后重建。
- 预占日志 `detail_id` 无数据库外键，作为已接受限制保留；聚合以 PENDING 明细为准。
- 单库事务方案适合当前单租户演示规模，未宣称生产级高并发能力。
