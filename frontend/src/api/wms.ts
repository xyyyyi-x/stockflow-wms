import http from './http'
import type {
  ApiResult,
  CheckOrder,
  CheckLineInput,
  Id,
  InventoryHistory,
  InventoryRow,
  Item,
  ItemBrand,
  ItemCategory,
  Merchant,
  MovementOrder,
  PageResult,
  ReceiptOrder,
  ShipmentOrder,
  Sku,
  SkuRow,
  Warehouse
} from '@/types'

type Query = Record<string, unknown>

function clean(params: Query = {}) {
  return Object.fromEntries(
    Object.entries(params).filter(([, value]) => value !== '' && value !== null && value !== undefined)
  )
}

/* ---------------- 仓库 ---------------- */
export function listWarehouses(params: Query = {}) {
  return http.get<any, PageResult<Warehouse>>('/wms/warehouse/list', { params: clean(params) })
}
export function listAllWarehouses() {
  return http.get<any, ApiResult<Warehouse[]>>('/wms/warehouse/listNoPage')
}
export function addWarehouse(data: Partial<Warehouse>) {
  return http.post<any, ApiResult<void>>('/wms/warehouse', data)
}
export function updateWarehouse(data: Partial<Warehouse>) {
  return http.put<any, ApiResult<void>>('/wms/warehouse', data)
}
export function deleteWarehouse(id: Id) {
  return http.delete<any, ApiResult<void>>(`/wms/warehouse/${id}`)
}

/* ---------------- 物料 / SKU ---------------- */
export function listItems(params: Query = {}) {
  return http.get<any, PageResult<Item>>('/wms/item/list', { params: clean(params) })
}
export function listAllItems() {
  return http.get<any, ApiResult<Item[]>>('/wms/item/listNoPage')
}
export function getItem(id: Id) {
  return http.get<any, ApiResult<Item>>(`/wms/item/${id}`)
}
export function addItem(data: Record<string, unknown>) {
  return http.post<any, ApiResult<void>>('/wms/item', data)
}
export function updateItem(data: Record<string, unknown>) {
  return http.put<any, ApiResult<void>>('/wms/item', data)
}
export function deleteItem(id: Id) {
  return http.delete<any, ApiResult<void>>(`/wms/item/${id}`)
}

export function listSkus(params: Query = {}) {
  return http.get<any, PageResult<SkuRow>>('/wms/itemSku/list', { params: clean(params) })
}
export function listAllSkus() {
  return http.get<any, ApiResult<Sku[]>>('/wms/itemSku/listNoPage')
}
export function addSku(data: Partial<Sku>) {
  return http.post<any, ApiResult<void>>('/wms/itemSku', data)
}
export function updateSku(data: Partial<Sku>) {
  return http.put<any, ApiResult<void>>('/wms/itemSku', data)
}
export function deleteSku(id: Id) {
  return http.delete<any, ApiResult<void>>(`/wms/itemSku/${id}`)
}

export function listCategories() {
  return http.get<any, ApiResult<ItemCategory[]>>('/wms/itemCategory/listNoPage')
}
export function listBrands() {
  return http.get<any, ApiResult<ItemBrand[]>>('/wms/itemBrand/listNoPage')
}

/* ---------------- 往来单位 ---------------- */
export function listMerchants(params: Query = {}) {
  return http.get<any, PageResult<Merchant>>('/wms/merchant/list', { params: clean(params) })
}
export function listAllMerchants() {
  return http.get<any, ApiResult<Merchant[]>>('/wms/merchant/listNoPage')
}
export function addMerchant(data: Partial<Merchant>) {
  return http.post<any, ApiResult<void>>('/wms/merchant', data)
}
export function updateMerchant(data: Partial<Merchant>) {
  return http.put<any, ApiResult<void>>('/wms/merchant', data)
}
export function deleteMerchant(id: Id) {
  return http.delete<any, ApiResult<void>>(`/wms/merchant/${id}`)
}

/* ---------------- 库存 ---------------- */
export function listInventoryBoard(params: Query = {}) {
  return http.get<any, PageResult<InventoryRow>>('/wms/inventory/boardList/warehouse', { params: clean(params) })
}
export function listInventoryNoPage(params: Query = {}) {
  return http.get<any, ApiResult<InventoryRow[]>>('/wms/inventory/listNoPage', { params: clean(params) })
}

/* ---------------- 入库 ---------------- */
export function listReceipts(params: Query = {}) {
  return http.get<any, PageResult<ReceiptOrder>>('/wms/receiptOrder/list', { params: clean(params) })
}
export function getReceipt(id: Id) {
  return http.get<any, ApiResult<ReceiptOrder>>(`/wms/receiptOrder/${id}`)
}
export function warehousing(data: Record<string, unknown>) {
  return http.post<any, ApiResult<void>>('/wms/receiptOrder/warehousing', data)
}

/* ---------------- 出库 ---------------- */
export function listShipments(params: Query = {}) {
  return http.get<any, PageResult<ShipmentOrder>>('/wms/shipmentOrder/list', { params: clean(params) })
}
export function getShipment(id: Id) {
  return http.get<any, ApiResult<ShipmentOrder>>(`/wms/shipmentOrder/${id}`)
}
export function addShipment(data: Record<string, unknown>) {
  return http.post<any, ApiResult<Id>>('/wms/shipmentOrder', data)
}
export function confirmShipment(id: Id) {
  return http.put<any, ApiResult<void>>(`/wms/shipmentOrder/${id}/confirm`)
}
export function cancelShipment(id: Id) {
  return http.put<any, ApiResult<void>>(`/wms/shipmentOrder/${id}/cancel`)
}

/* ---------------- 移库 ---------------- */
export function listMovements(params: Query = {}) {
  return http.get<any, PageResult<MovementOrder>>('/wms/movementOrder/list', { params: clean(params) })
}
export function getMovement(id: Id) {
  return http.get<any, ApiResult<MovementOrder>>(`/wms/movementOrder/${id}`)
}
export function moveInventory(data: Record<string, unknown>) {
  return http.post<any, ApiResult<void>>('/wms/movementOrder/move', data)
}

/* ---------------- 盘库 ---------------- */
export function listChecks(params: Query = {}) {
  return http.get<any, PageResult<CheckOrder>>('/wms/checkOrder/list', { params: clean(params) })
}
export function getCheck(id: Id) {
  return http.get<any, ApiResult<CheckOrder>>(`/wms/checkOrder/${id}`)
}
export function submitCheck(data: { orderNo: string; warehouseId: Id; remark?: string; details: CheckLineInput[] }) {
  return http.post<any, ApiResult<void>>('/wms/checkOrder/check', data)
}

/* ---------------- 库存流水 ---------------- */
export function listHistory(params: Query = {}) {
  return http.get<any, PageResult<InventoryHistory>>('/wms/inventoryHistory/list', { params: clean(params) })
}
