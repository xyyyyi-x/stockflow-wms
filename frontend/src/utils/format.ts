import dayjs from 'dayjs'

export function numberValue(value: unknown): number {
  const result = Number(value ?? 0)
  return Number.isFinite(result) ? result : 0
}

export function formatNumber(value: unknown): string {
  return numberValue(value).toLocaleString('zh-CN', {
    maximumFractionDigits: 2
  })
}

export function formatMoney(value: unknown): string {
  if (value === null || value === undefined || value === '') return '—'
  return `¥${numberValue(value).toLocaleString('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  })}`
}

export function formatDate(value?: string | null): string {
  if (!value) return '—'
  return dayjs(value).format('YYYY-MM-DD HH:mm')
}

export function formatShortDate(value?: string | null): string {
  if (!value) return '—'
  return dayjs(value).format('MM-DD HH:mm')
}

export function availableQuantity(quantity: unknown, reserved: unknown): number {
  return Math.max(0, numberValue(quantity) - numberValue(reserved))
}

export function makeOrderNo(prefix: string): string {
  const stamp = dayjs().format('YYMMDDHHmmss')
  return `${prefix}${stamp}`
}
