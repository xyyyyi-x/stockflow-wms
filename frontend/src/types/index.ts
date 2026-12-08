export type Id = string

export interface ApiResult<T> {
  code: number
  msg: string
  detailMessage?: string | null
  data: T
}

export interface PageResult<T> {
  code: number
  msg: string
  total: number
  rows: T[]
}

export interface PageQuery {
  pageNum?: number
  pageSize?: number
}

export interface BaseEntity {
  createBy?: string
  createTime?: string
  updateBy?: string
  updateTime?: string
}

export interface Warehouse extends BaseEntity {
  id: Id
  warehouseCode?: string | null
  warehouseName: string
  orderNum?: number | null
  remark?: string | null
}

export interface ItemCategory {
  id: Id
  parentId?: Id
  categoryName: string
  orderNum?: number
  status?: string
  children?: ItemCategory[]
}

export interface ItemBrand {
  id: Id
  brandName: string
  brandCode?: string
  remark?: string
}

export interface Item extends BaseEntity {
  id: Id
  itemCode?: string | null
  itemName: string
  itemCategory: string
  unit?: string | null
  itemBrand?: Id | null
  remark?: string | null
  itemCategoryInfo?: ItemCategory | null
}

export interface Sku {
  id: Id
  skuName: string
  itemId: Id
  skuCode?: string | null
  barcode?: string | null
  length?: number | string | null
  width?: number | string | null
  height?: number | string | null
  grossWeight?: number | string | null
  netWeight?: number | string | null
  costPrice?: number | string | null
  sellingPrice?: number | string | null
}

export interface SkuRow {
  skuId: Id
  item: Item
  itemSku: Sku
}

export interface Merchant extends BaseEntity {
  id: Id
  merchantCode: string
  merchantName: string
  merchantType: number
  merchantLevel?: string | null
  contactPerson?: string | null
  mobile?: string | null
  tel?: string | null
  email?: string | null
  address?: string | null
  bankName?: string | null
  bankAccount?: string | null
  remark?: string | null
}

export interface InventoryRow {
  id: Id
  skuId: Id
  warehouseId: Id
  quantity: string | number
  reservedQuantity: string | number
  remark?: string | null
  itemSku: Sku
  item: Item
}

export interface OrderDetail {
  id: Id
  orderId: Id
  skuId: Id
  quantity: string | number
  amount?: string | number | null
  remark?: string | null
  warehouseId?: Id | null
  itemSku: Sku
  item: Item
  checkQuantity?: string | number | null
  inventoryId?: Id | null
  sourceWarehouseId?: Id | null
  targetWarehouseId?: Id | null
}

export interface BaseOrder extends BaseEntity {
  id: Id
  orderNo: string
  totalQuantity: string | number
  totalAmount?: string | number | null
  orderStatus: number
  warehouseId?: Id | null
  remark?: string | null
  details?: OrderDetail[] | null
}

export interface ReceiptOrder extends BaseOrder {
  optType: number
  merchantId?: Id | null
  bizOrderNo?: string | null
}

export interface ShipmentOrder extends BaseOrder {
  optType: number
  merchantId?: Id | null
  bizOrderNo?: string | null
}

export interface MovementOrder extends BaseOrder {
  sourceWarehouseId: Id
  targetWarehouseId: Id
}

export interface CheckOrder extends BaseOrder {}

export interface InventoryHistory {
  id: Id
  orderId: Id
  orderNo: string
  orderType: number
  skuId: Id
  amount?: string | number | null
  quantity: string | number
  remark?: string | null
  warehouseId: Id
  beforeQuantity: string | number
  afterQuantity: string | number
  itemSku: Sku
  item: Item
  createTime: string
}

export interface UserProfile {
  userId: Id
  userName: string
  nickName: string
  deptName?: string
  phoneNumber?: string
  avatar?: string
  roles?: Array<{ roleId: Id; roleName: string; roleKey: string }>
}

export interface LoginInfo {
  token: string
}

export interface UserInfo {
  user: UserProfile
  roles: string[]
  permissions: string[]
}

export interface SkuOption extends Sku {
  itemName?: string
  itemCode?: string | null
}

export interface OrderLineInput {
  skuId: Id | ''
  quantity: number
}

export interface CheckLineInput {
  skuId: Id
  quantity: number
  checkQuantity: number
}
