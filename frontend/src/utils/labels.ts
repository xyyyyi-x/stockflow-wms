import type { InventoryRow } from '@/types'
import { availableQuantity, numberValue } from './format'

export type PillType = 'success' | 'warning' | 'danger' | 'info' | 'primary'

export function orderStatusLabel(status: number, cancelledAs = '作废'): string {
  if (status === 1) return '已完成'
  if (status === 0) return '待处理'
  if (status === -1) return cancelledAs
  return '未知状态'
}

export function orderStatusType(status: number): PillType {
  if (status === 1) return 'success'
  if (status === 0) return 'warning'
  return 'info'
}

export function reservationLabel(status: number): string {
  if (status === 1) return '已核销'
  if (status === 0) return '已预占'
  if (status === -1) return '已释放'
  return '未知'
}

export function reservationType(status: number): PillType {
  if (status === 1) return 'success'
  if (status === 0) return 'warning'
  return 'info'
}

export function inventoryStatus(row: InventoryRow): { label: string; type: PillType } {
  const quantity = numberValue(row.quantity)
  const reserved = numberValue(row.reservedQuantity)
  const available = availableQuantity(quantity, reserved)
  if (quantity <= 0) return { label: '无库存', type: 'info' }
  if (reserved > 0) return { label: '预占锁定', type: 'warning' }
  if (available <= 10) return { label: '低库存', type: 'danger' }
  return { label: '库存正常', type: 'success' }
}

export function orderTypeLabel(type: number): string {
  return ({ 1: '入库', 2: '出库', 3: '移库', 4: '盘库' } as Record<number, string>)[type] || '其他'
}

export function orderTypeType(type: number): PillType {
  return ({ 1: 'success', 2: 'warning', 3: 'primary', 4: 'info' } as Record<number, PillType>)[type] || 'info'
}

export function receiptTypeLabel(type: number): string {
  return ({ 1: '生产入库', 2: '采购入库', 3: '退货入库', 4: '归还入库' } as Record<number, string>)[type] || '其他入库'
}

export function shipmentTypeLabel(type: number): string {
  return ({ 1: '退货出库', 2: '销售出库', 3: '生产出库' } as Record<number, string>)[type] || '其他出库'
}

export function merchantTypeLabel(type: number): string {
  return ({ 1: '客户', 2: '供应商', 3: '客户 / 供应商' } as Record<number, string>)[type] || '未知类型'
}
