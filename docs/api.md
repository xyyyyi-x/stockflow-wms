# API 说明

## 认证

| 接口 | 方法 | 说明 |
|---|---|---|
| `/login` | POST | 用户名密码登录，返回 Sa-Token |
| `/getInfo` | GET | 当前用户、角色、权限 |
| `/logout` | POST | 退出登录 |

登录请求：

```json
{ "username": "admin", "password": "admin123" }
```

后续请求头：

```http
Authorization: Bearer <token>
```

## 通用响应

普通响应：

```json
{ "code": 200, "msg": "操作成功", "data": {} }
```

分页响应：

```json
{ "code": 200, "msg": "查询成功", "total": 10, "rows": [] }
```

业务校验失败使用 `code=409` 与 `detailMessage`；登录失效使用 `code=401`。

## 仓库

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/warehouse/list` | GET | 分页查询 |
| `/wms/warehouse/listNoPage` | GET | 全部仓库 |
| `/wms/warehouse/{id}` | GET | 详情 |
| `/wms/warehouse` | POST | 新增 |
| `/wms/warehouse` | PUT | 修改 |
| `/wms/warehouse/{id}` | DELETE | 删除 |

## 物料与 SKU

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/item/list` | GET | 物料分页 |
| `/wms/item/listNoPage` | GET | 物料全量 |
| `/wms/item` | POST / PUT | 新增/修改物料（含 SKU 列表） |
| `/wms/item/{id}` | DELETE | 删除物料 |
| `/wms/itemSku/list` | GET | SKU 分页 |
| `/wms/itemSku/listNoPage` | GET | SKU 全量 |
| `/wms/itemSku` | POST / PUT | 新增/修改 SKU |

## 库存

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/inventory/boardList/warehouse` | GET | 仓库维度库存分页 |
| `/wms/inventory/boardList/item` | GET | 商品维度库存分页 |
| `/wms/inventory/listNoPage` | GET | 库存全量（可按仓库/SKU过滤） |

库存字段：

```json
{
  "quantity": "100.00",
  "reservedQuantity": "10.00",
  "item": {},
  "itemSku": {}
}
```

## 入库

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/receiptOrder/list` | GET | 入库单分页 |
| `/wms/receiptOrder/{id}` | GET | 详情（含明细） |
| `/wms/receiptOrder/warehousing` | POST | 新建并直接完成入库 |

`warehousing` 请求示例：

```json
{
  "orderNo": "RK202601010001",
  "optType": 2,
  "warehouseId": "1",
  "merchantId": "2",
  "details": [
    { "skuId": "10", "warehouseId": "1", "quantity": 20 }
  ]
}
```

## 出库

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/shipmentOrder/list` | GET | 出库单分页 |
| `/wms/shipmentOrder/{id}` | GET | 详情（含明细） |
| `/wms/shipmentOrder` | POST | 创建并预占 |
| `/wms/shipmentOrder/{id}/confirm` | PUT | 确认出库（核销） |
| `/wms/shipmentOrder/{id}/cancel` | PUT | 取消出库（释放） |
| `/wms/shipmentOrder/getIdByNo` | GET | 按单号查询 ID |

创建请求示例：

```json
{
  "orderNo": "CK202601010001",
  "optType": 2,
  "warehouseId": "1",
  "merchantId": "3",
  "details": [
    { "skuId": "10", "warehouseId": "1", "quantity": 4 }
  ]
}
```

## 移库

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/movementOrder/list` | GET | 移库单分页 |
| `/wms/movementOrder/{id}` | GET | 详情 |
| `/wms/movementOrder/move` | POST | 新建并直接移库 |

## 盘库

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/checkOrder/list` | GET | 盘库单分页 |
| `/wms/checkOrder/{id}` | GET | 详情 |
| `/wms/checkOrder/check` | POST | 新建并直接完成盘库 |

盘库明细同时提交账面数量 `quantity` 与实盘数量 `checkQuantity`。

## 库存流水

| 接口 | 方法 | 说明 |
|---|---|---|
| `/wms/inventoryHistory/list` | GET | 流水分页 |

支持 `orderType`、`warehouseId`、`orderNo`、`itemName`、`startTime`、`endTime` 等筛选。

## 权限

后端使用 Sa-Token 权限注解。主要权限：

- `wms:warehouse:list/edit`
- `wms:item:list/edit`
- `wms:inventory:all`
- `wms:receipt:all`
- `wms:shipment:all`
- `wms:movement:all`
- `wms:check:all`
- `wms:inventoryHistory:all`

演示管理员拥有 `*:*:*`。普通账号需要对应权限才能访问接口。
