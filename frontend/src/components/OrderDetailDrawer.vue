<script setup lang="ts">
import { computed } from 'vue'
import StatusPill from './StatusPill.vue'
import { useMetaStore } from '@/stores/meta'
import type { CheckOrder, MovementOrder, ReceiptOrder, ShipmentOrder } from '@/types'
import { formatDate, formatMoney, formatNumber, numberValue } from '@/utils/format'
import {
  orderStatusLabel,
  orderStatusType,
  receiptTypeLabel,
  reservationLabel,
  reservationType,
  shipmentTypeLabel
} from '@/utils/labels'

type Order = ReceiptOrder | ShipmentOrder | MovementOrder | CheckOrder
type Kind = 'receipt' | 'shipment' | 'movement' | 'check'

const visible = defineModel<boolean>({ default: false })
const props = defineProps<{
  order: Order | null
  kind: Kind
}>()

const meta = useMetaStore()

const title = computed(() => ({
  receipt: '入库单详情',
  shipment: '出库单详情',
  movement: '移库单详情',
  check: '盘库单详情'
})[props.kind])

const typeLabel = computed(() => {
  if (!props.order) return '—'
  if (props.kind === 'receipt') return receiptTypeLabel((props.order as ReceiptOrder).optType)
  if (props.kind === 'shipment') return shipmentTypeLabel((props.order as ShipmentOrder).optType)
  if (props.kind === 'movement') return '仓间移库'
  return '库存盘点'
})

const merchantName = computed(() => {
  if (!props.order) return '—'
  const id = (props.order as ReceiptOrder | ShipmentOrder).merchantId
  return id ? (meta.merchantMap.get(id)?.merchantName || '—') : '—'
})

const warehouseName = computed(() => {
  if (!props.order) return '—'
  return meta.warehouseMap.get(props.order.warehouseId || '')?.warehouseName || '—'
})

const movementSource = computed(() => {
  if (!props.order || props.kind !== 'movement') return '—'
  return meta.warehouseMap.get((props.order as MovementOrder).sourceWarehouseId)?.warehouseName || '—'
})

const movementTarget = computed(() => {
  if (!props.order || props.kind !== 'movement') return '—'
  return meta.warehouseMap.get((props.order as MovementOrder).targetWarehouseId)?.warehouseName || '—'
})

const detailQuantityLabel = computed(() => props.kind === 'check' ? '账面数量' : '数量')

function checkDiff(detail: { quantity: string | number; checkQuantity?: string | number | null }) {
  return numberValue(detail.checkQuantity) - numberValue(detail.quantity)
}
</script>

<template>
  <el-drawer v-model="visible" :title="title" size="580px" destroy-on-close>
    <template v-if="order">
      <div class="detail-hero">
        <div>
          <div class="order-no">{{ order.orderNo }}</div>
          <div class="order-time">创建于 {{ formatDate(order.createTime) }} · {{ order.createBy || '系统' }}</div>
        </div>
        <StatusPill :label="orderStatusLabel(order.orderStatus, '已取消')" :type="orderStatusType(order.orderStatus)" />
      </div>

      <div class="meta-grid">
        <div class="meta-item">
          <span>业务类型</span>
          <strong>{{ typeLabel }}</strong>
        </div>
        <div class="meta-item">
          <span>{{ kind === 'movement' ? '源仓库' : '仓库' }}</span>
          <strong>{{ kind === 'movement' ? movementSource : warehouseName }}</strong>
        </div>
        <div v-if="kind === 'movement'" class="meta-item">
          <span>目标仓库</span>
          <strong>{{ movementTarget }}</strong>
        </div>
        <div v-else-if="kind === 'receipt' || kind === 'shipment'" class="meta-item">
          <span>{{ kind === 'receipt' ? '供应商' : '客户' }}</span>
          <strong>{{ merchantName }}</strong>
        </div>
        <div v-if="kind === 'shipment'" class="meta-item">
          <span>预占状态</span>
          <StatusPill :label="reservationLabel(order.orderStatus)" :type="reservationType(order.orderStatus)" />
        </div>
        <div class="meta-item">
          <span>总数量</span>
          <strong>{{ formatNumber(order.totalQuantity) }} 件</strong>
        </div>
        <div class="meta-item">
          <span>总金额</span>
          <strong>{{ formatMoney(order.totalAmount) }}</strong>
        </div>
        <div v-if="(order as ReceiptOrder | ShipmentOrder).bizOrderNo" class="meta-item">
          <span>业务单号</span>
          <strong class="sf-mono">{{ (order as ReceiptOrder | ShipmentOrder).bizOrderNo }}</strong>
        </div>
      </div>

      <div v-if="order.remark" class="remark-box">
        <span>备注</span>
        <p>{{ order.remark }}</p>
      </div>

      <div class="detail-head">
        <h4>商品明细</h4>
        <span>{{ order.details?.length || 0 }} 条</span>
      </div>

      <el-table :data="order.details || []" size="small" border empty-text="暂无明细">
        <el-table-column label="商品 / 规格" min-width="170">
          <template #default="{ row }">
            <div class="detail-name">{{ row.item?.itemName || '—' }}</div>
            <div class="detail-sub">{{ row.itemSku?.skuName || '—' }}<span v-if="row.itemSku?.skuCode"> · {{ row.itemSku.skuCode }}</span></div>
          </template>
        </el-table-column>
        <el-table-column v-if="kind === 'movement'" label="源 → 目标" min-width="150">
          <template #default="{ row }">
            <div class="route-cell">
              <span>{{ meta.warehouseMap.get(row.sourceWarehouseId)?.warehouseName || '—' }}</span>
              <el-icon :size="12"><Right /></el-icon>
              <span>{{ meta.warehouseMap.get(row.targetWarehouseId)?.warehouseName || '—' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column v-if="kind === 'check'" :label="detailQuantityLabel" width="90" align="right">
          <template #default="{ row }">{{ formatNumber(row.quantity) }}</template>
        </el-table-column>
        <el-table-column v-if="kind === 'check'" label="实盘数量" width="95" align="right">
          <template #default="{ row }">
            <strong>{{ formatNumber(row.checkQuantity) }}</strong>
          </template>
        </el-table-column>
        <el-table-column v-if="kind === 'check'" label="盈亏" width="80" align="right">
          <template #default="{ row }">
            <span :class="checkDiff(row) === 0 ? 'diff-zero' : checkDiff(row) > 0 ? 'diff-plus' : 'diff-minus'">
              {{ checkDiff(row) > 0 ? '+' : '' }}{{ formatNumber(checkDiff(row)) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column v-else label="数量" width="100" align="right">
          <template #default="{ row }">{{ formatNumber(row.quantity) }}</template>
        </el-table-column>
        <el-table-column label="金额" width="100" align="right">
          <template #default="{ row }">{{ formatMoney(row.amount) }}</template>
        </el-table-column>
      </el-table>

      <div class="drawer-foot">
        <span>数据来源：StockFlow 真实业务接口</span>
        <span>更新时间 {{ formatDate(order.updateTime || order.createTime) }}</span>
      </div>
    </template>
  </el-drawer>
</template>

<style scoped>
.detail-hero {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 15px;
  padding-bottom: 18px;
  border-bottom: 1px solid var(--sf-border);
}

.order-no {
  color: var(--sf-ink);
  font-family: Consolas, monospace;
  font-size: 16px;
  font-weight: 700;
  word-break: break-all;
}

.order-time {
  margin-top: 6px;
  color: var(--sf-muted);
  font-size: 11px;
}

.meta-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 1px;
  margin-top: 18px;
  overflow: hidden;
  border: 1px solid var(--sf-border);
  border-radius: 9px;
  background: var(--sf-border);
}

.meta-item {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding: 12px 13px;
  background: #fff;
}

.meta-item span {
  color: var(--sf-muted);
  font-size: 10px;
}

.meta-item strong {
  color: var(--sf-ink);
  font-size: 12px;
  font-weight: 600;
}

.remark-box {
  margin-top: 14px;
  padding: 11px 13px;
  border-radius: 8px;
  background: #f8fafb;
}

.remark-box span {
  color: var(--sf-muted);
  font-size: 10px;
}

.remark-box p {
  margin-top: 5px;
  color: #475569;
  font-size: 12px;
  line-height: 1.6;
}

.detail-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 22px 0 10px;
}

.detail-head h4 {
  color: var(--sf-ink);
  font-size: 13px;
  font-weight: 700;
}

.detail-head span {
  color: var(--sf-muted);
  font-size: 10px;
}

.detail-name {
  color: var(--sf-ink);
  font-size: 12px;
  font-weight: 600;
}

.detail-sub {
  margin-top: 3px;
  color: var(--sf-muted);
  font-size: 10px;
}

.route-cell {
  display: flex;
  align-items: center;
  gap: 4px;
  color: #60758a;
  font-size: 10px;
}

.diff-plus { color: #0f766e; font-weight: 700; }
.diff-minus { color: #b91c1c; font-weight: 700; }
.diff-zero { color: #94a3b8; }

.drawer-foot {
  display: flex;
  justify-content: space-between;
  margin-top: 20px;
  padding-top: 14px;
  border-top: 1px solid var(--sf-border);
  color: #9aa6b3;
  font-size: 9px;
}
</style>
