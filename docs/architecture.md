# 系统架构

## 总览

StockFlow WMS 采用前后端分离结构。独立 Vue 3 前端通过 HTTP API 访问 Spring Boot 后端，后端使用 MySQL 持久化业务数据，使用 Redis 承载 Sa-Token 会话与重复提交控制。

```mermaid
flowchart LR
    U[浏览器] --> F[StockFlow WMS 前端<br/>Vue 3 + TypeScript]
    F -->|/api 代理| B[Spring Boot 3 后端<br/>Sa-Token + MyBatis-Plus]
    B --> M[(MySQL 5.7<br/>库存/单据/流水)]
    B --> R[(Redis 7<br/>会话/幂等辅助)]
    B --> L[库存流水与预占日志]
```

## 前端分层

| 层 | 位置 | 职责 |
|---|---|---|
| 页面 | `frontend/src/views` | 工作台、库存、入库、出库、移库、盘库、流水、基础资料 |
| 布局与组件 | `frontend/src/layouts`、`components` | 侧边栏、顶部导航、状态标签、单据详情抽屉 |
| 状态 | `frontend/src/stores` | 登录态、用户信息、主数据缓存 |
| API 适配 | `frontend/src/api` | Axios 实例、Token 注入、统一错误处理、WMS 接口封装 |
| 路由 | `frontend/src/router` | 登录守卫、页面路由 |

前端不保存业务库存状态作为事实来源，所有库存与单据数据均来自后端；操作成功后重新查询。

## 后端分层

| 层 | 包/模块 | 职责 |
|---|---|---|
| Controller | `ruoyi-admin-wms/controller` | REST 接口、权限注解、参数校验 |
| Service | `ruoyi-admin-wms/service` | 预占、核销、释放、移库、盘库、库存流水 |
| Mapper | `mapper/wms` + XML | 原子 SQL、条件更新、当前读 |
| Domain | `domain/bo`、`domain/vo`、`domain/entity` | 请求/响应/持久化模型 |
| 公共能力 | `ruoyi-common`、`ruoyi-modules` | Sa-Token、MyBatis-Plus、Redis、系统权限 |
| 数据脚本 | `sql/` | 初始化、M1/R1/M2 迁移、门禁、对账 |

## 核心模块关系

```mermaid
flowchart TD
    SO[ShipmentOrderService] --> IS[InventoryService]
    SO --> SH[InventoryHistoryService]
    SO --> RL[InventoryReservationLogService]
    MO[MovementOrderService] --> IS
    MO --> SH
    CO[CheckOrderService] --> IS
    CO --> SH
    RO[ReceiptOrderService] --> IS
    RO --> SH
    IS --> IM[InventoryMapper]
    IM --> DB[(wms_inventory)]
    RL --> DB2[(wms_inventory_reservation_log)]
```

## 一致性边界

- 库存事实：`wms_inventory.quantity` 与 `wms_inventory.reserved_quantity`。
- 出库单：`wms_shipment_order` 与明细表；只有 PENDING 单参与预占聚合。
- 预占日志：append-only，记录 RESERVE / RELEASE / CONSUME。
- 库存流水：记录每次实际库存变化的前后值。
- 对账：按仓库 + SKU 聚合 PENDING 明细，与 `reserved_quantity` 比较。

## 非目标

- 不引入 MQ、分布式锁或跨服务事务。
- 不支持部分出库、自动释放、批次/效期。
- 当前验证数据库为 MySQL 5.7.44。
