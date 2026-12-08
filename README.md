# StockFlow WMS · 智仓库存管理系统

面向中小企业的仓储业务管理、库存协同与出库一致性保障系统。

后端基于 Spring Boot 3 + MyBatis-Plus + MySQL，前端为独立开发的 Vue 3 + TypeScript 管理系统。项目重点不是普通 CRUD，而是围绕 **库存预占、并发超卖防护、出库状态机、业务幂等与库存对账** 构建一条可验证的一致性链路。

![Java](https://img.shields.io/badge/Java-17-2f6f4e)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.2.6-2f6f4e)
![Vue](https://img.shields.io/badge/Vue-3.5-2f6f4e)
![TypeScript](https://img.shields.io/badge/TypeScript-5.7-2f6f4e)
![License](https://img.shields.io/badge/License-Modified%20Apache%202.0-2f6f4e)

## 目录

- [项目背景](#项目背景)
- [功能模块](#功能模块)
- [技术栈](#技术栈)
- [系统架构](#系统架构)
- [核心业务流程](#核心业务流程)
- [库存预占机制](#库存预占机制)
- [并发库存控制](#并发库存控制)
- [出库确认与取消幂等](#出库确认与取消幂等)
- [事务与一致性](#事务与一致性)
- [数据库设计](#数据库设计)
- [自动化测试与验证](#自动化测试与验证)
- [系统截图](#系统截图)
- [本地启动](#本地启动)
- [已知限制](#已知限制)
- [开源来源与二次开发边界](#开源来源与二次开发边界)
- [许可证](#许可证)

## 项目背景

普通 WMS 往往只记录“库存还有多少”，但销售承诺、出库排单与仓库实际出库之间缺少一层可靠的库存占用语义：

- 多个出库单同时看到同一份库存，容易超卖；
- 出库单确认被重复提交时，库存可能被重复扣减；
- 出库单取消后没有释放占用，导致可用库存长期偏低；
- 移库或盘库可以绕过预占直接改库存，破坏已承诺出库单；
- 单据状态、库存数量、库存流水之间缺少可对账的约束。

StockFlow WMS 在原有仓储单据能力上补齐了这条链路：

```text
现存库存 - 预占库存 = 可用库存
创建出库单 → 预占 → 确认核销 / 取消释放
```

所有库存变化写入库存流水，所有预占变化写入预占日志，并可通过聚合 SQL 对账。

## 功能模块

| 模块 | 主要内容 |
|---|---|
| 登录与权限 | Sa-Token 登录、Token 请求头、权限注解、登录失效处理 |
| 业务工作台 | 仓库/SKU/库存统计、待确认出库、预占余量、状态分布、仓库库存分布、最近单据与流水 |
| 仓库管理 | 仓库主数据 CRUD |
| 物料与 SKU | 物料、SKU 规格、价格基础信息 |
| 库存查询 | 现存、预占、可用、预占比例、库存状态 |
| 入库管理 | 新建即入库、库存增加、流水写入、单据详情 |
| 出库管理 | 创建预占、待确认、确认核销、取消释放、完成/取消查询、明细查看 |
| 移库管理 | 仓间移库，只允许扣减未预占库存 |
| 盘库管理 | 实盘数量校正，目标数量不得低于预占库存 |
| 库存流水 | 入库/出库/移库/盘库前后数量与变化量 |
| 往来单位 | 客户/供应商基础资料 |

## 技术栈

| 层 | 技术 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite 6、Element Plus、Pinia、Vue Router、Axios、ECharts |
| 后端 | Java 17、Spring Boot 3.2.6、MyBatis-Plus、Sa-Token、Undertow |
| 数据库 | MySQL 5.7.44 |
| 缓存/会话 | Redis 7、Redisson |
| 构建 | Maven 3.9、npm |
| 测试 | JUnit 5、Spring Boot Test、MyBatis-Plus、真实 MySQL/Redis 集成测试 |

## 系统架构

```mermaid
flowchart LR
    U[浏览器] --> F[Vue 3 前端<br/>StockFlow WMS]
    F -->|/api 代理| B[Spring Boot 3 后端]
    B --> S[Controller / Service]
    S --> M[(MySQL 5.7)]
    S --> R[(Redis 7)]
    S --> H[库存流水]
    S --> L[预占日志]
    M --> I[wms_inventory]
    M --> O[出库/入库/移库/盘库单据]
    L --> RL[wms_inventory_reservation_log]
```

后端分层：

```text
Controller → Service → Mapper → MySQL
                ├── InventoryHistoryService
                └── InventoryReservationLogService
```

## 核心业务流程

```mermaid
flowchart TD
    A[创建出库单] --> B[写入 PENDING 单据与明细]
    B --> C{逐 SKU 原子预占}
    C -->|可用不足| D[整单回滚 + 409]
    C -->|成功| E[可用库存减少<br/>预占库存增加]
    E --> F[写 RESERVE 日志]
    F --> G{后续操作}
    G -->|确认出库| H[PENDING → FINISH<br/>quantity 与 reserved 同减]
    H --> I[写 CONSUME 日志 + 库存流水]
    G -->|取消出库| J[PENDING → INVALID<br/>reserved 减少]
    J --> K[写 RELEASE 日志]
    H --> L[重复确认：幂等返回]
    J --> M[重复取消：幂等返回]
```

## 库存预占机制

### 库存字段

| 字段 | 含义 |
|---|---|
| `quantity` | 现存库存 |
| `reserved_quantity` | 已承诺给 PENDING 出库单的库存 |
| `available` | 计算值：`quantity - reserved_quantity` |

### 创建即预占

```sql
UPDATE wms_inventory
SET reserved_quantity = reserved_quantity + #{quantity}
WHERE sku_id = #{skuId}
  AND warehouse_id = #{warehouseId}
  AND quantity - reserved_quantity >= #{quantity};
```

- 更新 0 行表示可用库存不足，事务回滚；
- 预占成功后写 append-only 预占日志；
- 多 SKU 出库单中任一 SKU 失败，整单回滚。

### 确认核销

```sql
UPDATE wms_inventory
SET quantity = quantity - #{quantity},
    reserved_quantity = reserved_quantity - #{quantity}
WHERE sku_id = #{skuId}
  AND warehouse_id = #{warehouseId}
  AND quantity >= #{quantity}
  AND reserved_quantity >= #{quantity};
```

### 取消释放

只减少 `reserved_quantity`，不改变实际库存。出库单置为 INVALID，记录保留。

### 移库与盘库

- 移库：源仓 `quantity - reserved_quantity >= qty`，只移动未预占部分。
- 盘库：目标数量必须 `>= reserved_quantity`，避免把已承诺库存盘掉。
- 入库：只增加 `quantity`，从不覆盖 `reserved_quantity`。

## 并发库存控制

| 手段 | 解决的问题 |
|---|---|
| MySQL 原子条件更新 | 多请求同时预占时，只有一个条件更新能成功，防止超卖 |
| `(sku_id, warehouse_id)` 联合唯一索引 | 防止同一仓库 + SKU 出现重复库存行 |
| 条件状态更新 `WHERE status = PENDING` | 同单并发确认/取消只允许一个终态 |
| `SELECT ... FOR UPDATE` | 取消/确认竞争时读取最新已提交状态 |
| 事务 | 单据、库存、日志、流水同时提交或回滚 |
| 请求重复提交保护 | 拦截短时间重复 HTTP 请求 |

实现没有引入 MQ 或分布式锁，当前演示规模使用数据库原子性完成一致性控制。

## 出库确认与取消幂等

### 确认幂等

1. `UPDATE order SET status=FINISH WHERE id=? AND status=PENDING` 抢占；
2. 抢占成功：读取数据库持久化明细，执行核销；
3. 抢占失败：当前读；
   - 已是 FINISH：返回 200，不再扣减；
   - 已是 INVALID：返回 409；
4. 客户端提交的明细不参与确认，避免篡改。

### 取消幂等

- FINISH 单拒绝取消；
- PENDING 单条件更新为 INVALID，然后释放；
- 已是 INVALID 直接返回 200；
- 重复取消不会重复释放。

### 重复提交保护

短间隔相同请求会被后端重复提交机制拦截；间隔足够后重复确认/取消返回幂等结果。该行为在真实 HTTP 测试中验证。

## 事务与一致性

核心操作使用 Spring 声明式事务：

- 创建出库单：单据 + 明细 + 库存预占 + 预占日志；
- 确认出库：状态抢占 + 库存核销 + 日志 + 流水；
- 取消出库：状态变更 + 库存释放 + 日志；
- 入库：单据 + 明细 + 库存增加 + 流水；
- 移库：源仓扣减 + 目标仓增加 + 两条流水；
- 盘库：库存校正 + 差额流水。

任何一步失败都会回滚整个业务事务。库存流水用于审计，预占日志用于解释预占余额变化，聚合对账用于发现两者与 PENDING 明细的不一致。

## 数据库设计

### 核心表

| 表 | 作用 |
|---|---|
| `wms_warehouse` | 仓库 |
| `wms_item` | 物料 |
| `wms_item_sku` | SKU 规格 |
| `wms_inventory` | 仓库 × SKU 库存；`quantity`、`reserved_quantity` |
| `wms_inventory_reservation_log` | 预占/释放/核销日志，append-only |
| `wms_inventory_history` | 库存流水，记录前后数量 |
| `wms_receipt_order` / `wms_receipt_order_detail` | 入库单与明细 |
| `wms_shipment_order` / `wms_shipment_order_detail` | 出库单与明细 |
| `wms_movement_order` / `wms_movement_order_detail` | 移库单与明细 |
| `wms_check_order` / `wms_check_order_detail` | 盘库单与明细 |

### 关键约束

- `wms_inventory(sku_id, warehouse_id)` 唯一；
- 出库单号唯一；
- 库存数量不能为负，不能低于预占；
- 预占日志唯一键 `(detail_id, operation)`，避免同一明细重复记录同一操作；
- 迁移脚本 M1 负责唯一索引/NOT NULL，R1 负责库存外键，M2 负责预占字段与日志表；
- `sql/phase4b_reconcile.sql` 提供聚合对账检查。

## 自动化测试与验证

### 正式验收结果

- 后端最终版本：`43f98b4db68d7707e612a0a2b037bb1e2ceb65b4`
- 验收标签：`s1-core-accepted-43f98b4`
- **79 tests，0 failures，0 errors，0 skipped**
- 其中原项目已有测试 **1 项**，本次新增测试 **78 项**
- 独立复验结论：`READY_FOR_FINAL_ACCEPTANCE`，无 BLOCKER、无 REQUIRED_FIX

覆盖方向：

- 创建预占、取消释放、确认核销、重复确认/取消；
- 有限库存并发竞争、同单并发确认、确认/取消竞争；
- 盘库竞态、并发流水、反向移库死锁回滚；
- 移库未预占保护、盘库下限保护、入库不覆盖预占；
- 直接库存/明细/流水写入拒绝；
- 客户端状态篡改与服务端状态可信；
- 权限拒绝、登录失效；
- M1/R1/M2 迁移门禁与测试库隔离；
- 原项目基础业务回归。

### 前端联调验证

独立前端使用真实后端与演示库完成：

```text
入库 → 创建出库单 → 库存预占 → 确认出库
→ 重复确认 → 创建另一张出库单 → 取消释放
→ 库存查询 → 聚合对账
```

关键结果：

- 入库 +5：库存 `118 → 123`；
- 创建出库 4：预占 4，可用 119；
- 确认出库：库存 119，预占 0；
- 间隔重复确认：均 200，库存保持 119/0；
- 第二张出库 3：预占 3；
- 取消出库：库存 119，预占 0；
- 重复取消：均 200，库存不变；
- 聚合对账：`reserved_mismatch = 0`、`pending_without_stock = 0`。

### 构建检查

```bash
cd backend && mvn -DskipTests clean package
cd frontend && npm ci && npm run typecheck && npm run build
```

发布前实际执行结果（2026-12-08）：

- 后端 `mvn -DskipTests clean package`：**BUILD SUCCESS**；
- 前端 `npm ci`、`npm run typecheck`、`npm run build`：通过；
- SQL 初始化脚本在临时 MySQL 5.7 数据库执行通过，共 34 张表，库存唯一索引、预占字段与预占日志表均存在。

项目未宣称 QPS、吞吐量、用户量或生产环境运行规模。

## 系统截图

### 登录页

![登录页](screenshots/01-login.png)

### 首页工作台

![工作台](screenshots/02-dashboard.png)

### 库存查询

![库存查询](screenshots/05-inventory.png)

### 入库管理

![入库管理](screenshots/06-receipts.png)

### 出库管理

![出库管理](screenshots/07-shipments.png)

### 移库管理

![移库管理](screenshots/08-movements.png)

### 盘库管理

![盘库管理](screenshots/09-checks.png)

### 库存流水

![库存流水](screenshots/10-history.png)

### 预占下限保护

![盘库预占保护](screenshots/14-check-guard.png)

### 库存不足响应

![库存不足](screenshots/15-insufficient-stock.png)

## 本地启动

### 环境要求

- JDK 17
- Maven 3.9+
- Node.js 20+
- MySQL 5.7.44
- Redis 7（默认端口 6379；本仓库 compose 映射到 16379）

### 1. 启动 MySQL 与 Redis

```bash
cp .env.example .env
# 修改 .env 中的 MYSQL_ROOT_PASSWORD 等占位值
docker compose up -d
```

### 2. 初始化数据库

```bash
export WMS_DB_HOST=127.0.0.1
export WMS_DB_PORT=13306
export WMS_DB_USER=root
export WMS_DB_NAME=wms_s1_demo
export WMS_DB_PASSWORD='<本地数据库口令>'

mysql -h "$WMS_DB_HOST" -P "$WMS_DB_PORT" -u "$WMS_DB_USER" -p"$WMS_DB_PASSWORD" \
  -e "CREATE DATABASE IF NOT EXISTS $WMS_DB_NAME DEFAULT CHARACTER SET utf8mb4"

mysql -h "$WMS_DB_HOST" -P "$WMS_DB_PORT" -u "$WMS_DB_USER" -p"$WMS_DB_PASSWORD" \
  "$WMS_DB_NAME" < sql/wms.sql

bash sql/phase4b_migration_gate.sh m1

mysql -h "$WMS_DB_HOST" -P "$WMS_DB_PORT" -u "$WMS_DB_USER" -p"$WMS_DB_PASSWORD" \
  "$WMS_DB_NAME" < sql/phase4b_r1_integrity.sql

bash sql/phase4b_migration_gate.sh m2
bash sql/phase4b_migration_gate.sh verify
```

迁移门禁只接受项目允许的数据库名，拒绝 `wms_test` 等测试库被误迁移。演示库建议使用 `wms_s1_demo`，不要覆盖既有验收库。

### 3. 构建并启动后端

```bash
cd backend
mvn -DskipTests clean package

export WMS_DB_PASSWORD='<本地数据库口令>'
export SA_TOKEN_JWT_SECRET='<本地随机密钥>'

java -jar ruoyi-admin-wms/target/ruoyi-admin-wms.jar \
  --server.address=127.0.0.1 \
  --server.port=18086 \
  --spring.datasource.dynamic.datasource.master.url="jdbc:mysql://127.0.0.1:13306/wms_s1_demo?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=false&serverTimezone=GMT%2B8&autoReconnect=true&rewriteBatchedStatements=true" \
  --spring.datasource.dynamic.datasource.master.username=root \
  --spring.datasource.dynamic.datasource.master.password="$WMS_DB_PASSWORD" \
  --spring.data.redis.port=16379 \
  --captcha.enable=false
```

`--captcha.enable=false` 仅用于本地演示。生产环境应通过环境变量提供数据库密码与 JWT 密钥，不要写入仓库。

### 4. 启动前端

```bash
cd frontend
npm ci
npm run dev
```

访问 `http://127.0.0.1:18088`，演示账号 `admin / admin123`。

生产构建：

```bash
npm run typecheck
npm run build
npm run preview
# http://127.0.0.1:18089
```

### 5. 运行后端测试

完整测试需要两个带测试标记的专用库：`wms_test` 与 `wms_s1_test`。

```bash
export WMS_TEST_DB_URL='jdbc:mysql://127.0.0.1:13306/wms_s1_test?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=false&serverTimezone=GMT%2B8&autoReconnect=true&rewriteBatchedStatements=true'
export WMS_TEST_DB_USERNAME=root
export WMS_TEST_DB_PASSWORD='<本地测试库口令>'

cd backend
mvn -pl ruoyi-admin-wms -am test
```

## 已知限制

- 实际验证数据库为 MySQL 5.7.44，MySQL 8 未验证。
- 完整测试依赖两个专用测试库。
- 反向移库可能触发死锁，不自动重试，依赖事务回滚。
- 预占日志 `detail_id` 无数据库外键。
- 不支持部分出库、自动释放、批次/效期、SN。
- 未做生产级压力测试、生产部署、多租户适配。
- 前端为演示实现，未建立独立单元测试体系，使用浏览器端到端脚本验证。
- 前端构建中 Element Plus / ECharts 依赖 chunk 体积较大，属于体积提示，不影响运行。

## 开源来源与二次开发边界

### 来源

- 上游：RuoYi-WMS
- 上游基础提交：`7892bae5ff731fb15b4935fdc75d5501bb3abbd3`
- 冻结后端 HEAD：`43f98b4db68d7707e612a0a2b037bb1e2ceb65b4`
- 验收标签：`s1-core-accepted-43f98b4`

### 原项目已有

RuoYi 基础框架、Sa-Token 权限体系、基础 WMS 单据/库存模块、原始数据库结构、原项目已有测试。

### 本次二次开发

- 现存/预占/可用库存模型；
- `reserve` / `release` / `consume` / `decreaseUnreserved` 原子库存原语；
- 出库创建预占、确认核销、取消释放闭环；
- 出库单状态机、条件状态抢占与重复确认/取消幂等；
- 移库未预占保护、盘库下限保护、入库不覆盖预占；
- 预占日志、库存流水与聚合对账；
- M1/R1/M2 迁移门禁、测试库隔离；
- 新增 78 项测试；
- 独立 StockFlow WMS 前端。

不得把原项目已有能力表述为个人从零开发；不得虚构生产规模、性能或用户数据。

## 许可证

RuoYi-WMS 使用修改版 Apache License 2.0，完整原文见 [LICENSE](LICENSE)。主要附加条件：

1. 未经原作者书面授权，不得使用其源码运营多租户环境；
2. 不得移除 RuoYi-WMS **官方前端** 的 LOGO/版权信息；该条明确仅针对其官方前端。

本仓库不包含官方前端，`frontend/` 为独立实现；根目录保留原始许可证、`NOTICE.md` 与 [许可证核查说明](docs/license-review.md)。当前定位为单租户本地演示，公开、商业或多租户使用前请重新核实授权条件。以上不构成法律意见。
