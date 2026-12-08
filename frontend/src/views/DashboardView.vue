<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import PageHeader from '@/components/PageHeader.vue'
import StatCard from '@/components/StatCard.vue'
import StatusPill from '@/components/StatusPill.vue'
import { useAuthStore } from '@/stores/auth'
import { useMetaStore } from '@/stores/meta'
import { listAllWarehouses, listHistory, listInventoryBoard, listReceipts, listShipments, listSkus } from '@/api/wms'
import type { InventoryRow, InventoryHistory, ReceiptOrder, ShipmentOrder } from '@/types'
import { availableQuantity, formatDate, formatNumber, numberValue } from '@/utils/format'
import { orderStatusLabel, orderStatusType, receiptTypeLabel, shipmentTypeLabel } from '@/utils/labels'

const router = useRouter()
const auth = useAuthStore()
const meta = useMetaStore()

const loading = ref(true)
const recentReceipts = ref<ReceiptOrder[]>([])
const recentShipments = ref<ShipmentOrder[]>([])
const recentHistory = ref<InventoryHistory[]>([])
const inventoryRows = ref<InventoryRow[]>([])
const stats = reactive<{
  warehouses: number | null
  skus: number | null
  inventoryRows: number | null
  pendingShipments: number | null
  reservedRows: number | null
  historyCount: number | null
}>({
  warehouses: null,
  skus: null,
  inventoryRows: null,
  pendingShipments: null,
  reservedRows: null,
  historyCount: null
})
const statusCounts = reactive({ pending: 0, finished: 0, cancelled: 0 })

const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})

const reservedSummary = computed(() => {
  const rows = inventoryRows.value
  const totalReserved = rows.reduce((sum, row) => sum + numberValue(row.reservedQuantity), 0)
  const totalAvailable = rows.reduce((sum, row) => sum + availableQuantity(row.quantity, row.reservedQuantity), 0)
  return { totalReserved, totalAvailable, count: rows.filter(row => numberValue(row.reservedQuantity) > 0).length }
})

const shipmentTotal = computed(() => statusCounts.pending + statusCounts.finished + statusCounts.cancelled)

const donutRef = ref<HTMLDivElement>()
const barRef = ref<HTMLDivElement>()
let donutChart: echarts.ECharts | null = null
let barChart: echarts.ECharts | null = null

function renderDonut() {
  if (!donutRef.value) return
  if (!donutChart) donutChart = echarts.init(donutRef.value)
  donutChart.setOption({
    tooltip: { trigger: 'item' },
    legend: {
      bottom: 0,
      itemWidth: 8,
      itemHeight: 8,
      icon: 'circle',
      textStyle: { color: '#64748b', fontSize: 11 }
    },
    series: [{
      type: 'pie',
      radius: ['58%', '78%'],
      center: ['50%', '44%'],
      avoidLabelOverlap: true,
      itemStyle: { borderColor: '#fff', borderWidth: 3, borderRadius: 3 },
      label: { show: false },
      emphasis: { label: { show: true, fontSize: 15, fontWeight: 700, color: '#0f172a', formatter: '{c}' } },
      data: [
        { value: statusCounts.pending, name: '待确认', itemStyle: { color: '#d97706' } },
        { value: statusCounts.finished, name: '已完成', itemStyle: { color: '#0d9488' } },
        { value: statusCounts.cancelled, name: '已取消', itemStyle: { color: '#cbd5e1' } }
      ]
    }]
  }, true)
}

function renderBar() {
  if (!barRef.value) return
  if (!barChart) barChart = echarts.init(barRef.value)
  const grouped = new Map<string, { name: string; quantity: number; reserved: number }>()
  for (const row of inventoryRows.value) {
    const key = row.warehouseId
    const name = meta.warehouseMap.get(key)?.warehouseName || '未知仓库'
    const current = grouped.get(key) || { name, quantity: 0, reserved: 0 }
    current.quantity += numberValue(row.quantity)
    current.reserved += numberValue(row.reservedQuantity)
    grouped.set(key, current)
  }
  const data = [...grouped.values()].sort((a, b) => b.quantity - a.quantity)
  barChart.setOption({
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    legend: {
      top: 0,
      right: 0,
      itemWidth: 8,
      itemHeight: 8,
      icon: 'circle',
      textStyle: { color: '#64748b', fontSize: 11 }
    },
    grid: { left: 8, right: 8, top: 34, bottom: 22, containLabel: true },
    xAxis: {
      type: 'category',
      data: data.map(item => item.name),
      axisLine: { lineStyle: { color: '#e6ebf0' } },
      axisTick: { show: false },
      axisLabel: { color: '#748196', fontSize: 10, interval: 0, rotate: data.length > 5 ? 18 : 0 }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: '#f0f3f6' } },
      axisLabel: { color: '#94a3b8', fontSize: 10 }
    },
    series: [
      {
        name: '现存库存',
        type: 'bar',
        barWidth: 16,
        itemStyle: { color: '#0d9488', borderRadius: [3, 3, 0, 0] },
        data: data.map(item => item.quantity)
      },
      {
        name: '预占库存',
        type: 'bar',
        barWidth: 16,
        itemStyle: { color: '#f0b46a', borderRadius: [3, 3, 0, 0] },
        data: data.map(item => item.reserved)
      }
    ]
  }, true)
}

async function load() {
  loading.value = true
  try {
    await meta.ensureBasics()
    const [warehouseRes, skuRes, inventoryRes, pendingRes, receiptRes, shipmentRes, historyRes,
      pendingCount, finishedCount, cancelledCount] = await Promise.all([
      listAllWarehouses(),
      listSkus({ pageNum: 1, pageSize: 1 }),
      listInventoryBoard({ pageNum: 1, pageSize: 1000 }),
      listShipments({ pageNum: 1, pageSize: 1, orderStatus: 0 }),
      listReceipts({ pageNum: 1, pageSize: 5 }),
      listShipments({ pageNum: 1, pageSize: 5 }),
      listHistory({ pageNum: 1, pageSize: 6 }),
      listShipments({ pageNum: 1, pageSize: 1, orderStatus: 0 }),
      listShipments({ pageNum: 1, pageSize: 1, orderStatus: 1 }),
      listShipments({ pageNum: 1, pageSize: 1, orderStatus: -1 })
    ])
    stats.warehouses = warehouseRes.data.length
    stats.skus = skuRes.total
    stats.inventoryRows = inventoryRes.total
    stats.pendingShipments = pendingRes.total
    stats.historyCount = historyRes.total
    inventoryRows.value = inventoryRes.rows
    stats.reservedRows = inventoryRes.rows.filter(row => numberValue(row.reservedQuantity) > 0).length
    recentReceipts.value = receiptRes.rows
    recentShipments.value = shipmentRes.rows
    recentHistory.value = historyRes.rows
    statusCounts.pending = pendingCount.total
    statusCounts.finished = finishedCount.total
    statusCounts.cancelled = cancelledCount.total
    await nextTick()
    renderDonut()
    renderBar()
  } finally {
    loading.value = false
  }
}

function resizeCharts() {
  donutChart?.resize()
  barChart?.resize()
}

onMounted(() => {
  load()
  window.addEventListener('resize', resizeCharts)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resizeCharts)
  donutChart?.dispose()
  barChart?.dispose()
})
</script>

<template>
  <div class="sf-page dashboard" v-loading="loading">
    <PageHeader
      :title="`${greeting}，${auth.displayName}`"
      subtitle="这是今天的仓储运营概览。指标来自真实业务接口，预占余量随出库单状态实时变化。"
    >
      <template #actions>
        <el-button @click="router.push('/inventory')">
          <el-icon><Box /></el-icon>查看库存
        </el-button>
        <el-button type="primary" @click="router.push({ path: '/shipments', query: { create: '1' } })">
          <el-icon><Plus /></el-icon>新建出库单
        </el-button>
      </template>
    </PageHeader>

    <div class="stat-grid">
      <StatCard label="仓库数量" :value="stats.warehouses === null ? '—' : formatNumber(stats.warehouses)" hint="已纳入统一库存视图" icon="OfficeBuilding" />
      <StatCard label="SKU 数量" :value="stats.skus === null ? '—' : formatNumber(stats.skus)" hint="物料规格主数据" icon="Goods" tone="blue" />
      <StatCard label="库存记录" :value="stats.inventoryRows === null ? '—' : formatNumber(stats.inventoryRows)" hint="仓库 × SKU 维度" icon="Box" tone="violet" />
      <StatCard label="待确认出库" :value="stats.pendingShipments === null ? '—' : formatNumber(stats.pendingShipments)" hint="已预占、等待核销" icon="Clock" tone="amber" />
      <StatCard label="预占库存行" :value="stats.reservedRows === null ? '—' : formatNumber(stats.reservedRows)" :hint="`预占 ${formatNumber(reservedSummary.totalReserved)} 件 · 可用 ${formatNumber(reservedSummary.totalAvailable)} 件`" icon="Lock" />
    </div>

    <div class="analysis-grid">
      <section class="sf-panel chart-panel">
        <div class="panel-head">
          <div>
            <h3>出库订单状态</h3>
            <p>按真实出库单状态聚合</p>
          </div>
          <span class="panel-badge">共 {{ formatNumber(shipmentTotal) }} 单</span>
        </div>
        <div ref="donutRef" class="chart chart-donut" />
      </section>

      <section class="sf-panel chart-panel">
        <div class="panel-head">
          <div>
            <h3>各仓库库存分布</h3>
            <p>现存库存与预占库存对比</p>
          </div>
          <span class="legend-note"><i class="dot teal" />现存 <i class="dot amber" />预占</span>
        </div>
        <div ref="barRef" class="chart chart-bar" />
      </section>

      <section class="sf-panel reservation-panel">
        <div class="reservation-head">
          <div>
            <div class="reservation-kicker">RESERVATION HEALTH</div>
            <h3>预占余量</h3>
          </div>
          <span class="health-pill">实时</span>
        </div>
        <div class="reservation-value">{{ formatNumber(reservedSummary.totalReserved) }}<span>件</span></div>
        <div class="reservation-sub">当前所有出库单占用的库存总量</div>
        <div class="reservation-bars">
          <div class="bar-line">
            <span>可用库存</span>
            <strong>{{ formatNumber(reservedSummary.totalAvailable) }}</strong>
          </div>
          <div class="bar-track"><span class="bar-fill" :style="{ width: `${Math.min(100, (reservedSummary.totalAvailable / Math.max(1, reservedSummary.totalAvailable + reservedSummary.totalReserved)) * 100)}%` }" /></div>
          <div class="bar-line muted">
            <span>预占库存</span>
            <strong>{{ formatNumber(reservedSummary.totalReserved) }}</strong>
          </div>
        </div>
        <div class="reservation-foot">
          <span class="pulse-dot" />
          <span>{{ reservedSummary.count }} 条库存记录存在预占</span>
        </div>
      </section>
    </div>

    <div class="activity-grid">
      <section class="sf-panel activity-panel">
        <div class="panel-head">
          <div>
            <h3>最近入库</h3>
            <p>最新完成的入库单</p>
          </div>
          <el-button link type="primary" @click="router.push('/receipts')">全部入库<el-icon><ArrowRight /></el-icon></el-button>
        </div>
        <div class="activity-list">
          <div v-for="row in recentReceipts" :key="row.id" class="activity-item">
            <span class="activity-icon inbound"><el-icon><Download /></el-icon></span>
            <div class="activity-main">
              <div class="activity-title">{{ row.orderNo }}</div>
              <div class="activity-meta">{{ receiptTypeLabel(row.optType) }} · {{ formatDate(row.createTime) }}</div>
            </div>
            <div class="activity-right">
              <strong>+{{ formatNumber(row.totalQuantity) }}</strong>
              <StatusPill :label="orderStatusLabel(row.orderStatus)" :type="orderStatusType(row.orderStatus)" />
            </div>
          </div>
          <div v-if="!recentReceipts.length" class="sf-empty">暂无入库单</div>
        </div>
      </section>

      <section class="sf-panel activity-panel">
        <div class="panel-head">
          <div>
            <h3>最近出库</h3>
            <p>含预占、核销与释放状态</p>
          </div>
          <el-button link type="primary" @click="router.push('/shipments')">全部出库<el-icon><ArrowRight /></el-icon></el-button>
        </div>
        <div class="activity-list">
          <div v-for="row in recentShipments" :key="row.id" class="activity-item">
            <span class="activity-icon outbound"><el-icon><Upload /></el-icon></span>
            <div class="activity-main">
              <div class="activity-title">{{ row.orderNo }}</div>
              <div class="activity-meta">{{ shipmentTypeLabel(row.optType) }} · {{ formatDate(row.createTime) }}</div>
            </div>
            <div class="activity-right">
              <strong>-{{ formatNumber(row.totalQuantity) }}</strong>
              <StatusPill :label="orderStatusLabel(row.orderStatus, '已取消')" :type="orderStatusType(row.orderStatus)" />
            </div>
          </div>
          <div v-if="!recentShipments.length" class="sf-empty">暂无出库单</div>
        </div>
      </section>

      <section class="sf-panel activity-panel">
        <div class="panel-head">
          <div>
            <h3>最近库存流水</h3>
            <p>每一次库存变化都有记录</p>
          </div>
          <el-button link type="primary" @click="router.push('/history')">查看流水<el-icon><ArrowRight /></el-icon></el-button>
        </div>
        <div class="history-list">
          <div v-for="row in recentHistory" :key="row.id" class="history-item">
            <span class="history-dot" />
            <div class="activity-main">
              <div class="activity-title">{{ row.item?.itemName }} <span class="sf-muted">{{ row.itemSku?.skuName }}</span></div>
              <div class="activity-meta">{{ row.orderNo }} · {{ formatDate(row.createTime) }}</div>
            </div>
            <div class="history-flow">
              <span>{{ formatNumber(row.beforeQuantity) }}</span>
              <el-icon :size="12"><Right /></el-icon>
              <strong>{{ formatNumber(row.afterQuantity) }}</strong>
            </div>
          </div>
          <div v-if="!recentHistory.length" class="sf-empty">暂无库存流水</div>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.stat-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
}

.analysis-grid {
  display: grid;
  grid-template-columns: 1fr 1.45fr 0.9fr;
  gap: 14px;
  margin-top: 14px;
}

.chart-panel {
  min-height: 300px;
  padding: 18px 20px 8px;
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.panel-head h3 {
  color: var(--sf-ink);
  font-size: 14px;
  font-weight: 700;
}

.panel-head p {
  margin-top: 4px;
  color: var(--sf-muted);
  font-size: 11px;
}

.panel-badge {
  padding: 4px 9px;
  border: 1px solid var(--sf-border);
  border-radius: 999px;
  color: var(--sf-muted);
  font-size: 10px;
  font-weight: 600;
}

.legend-note {
  color: var(--sf-muted);
  font-size: 10px;
}

.dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  margin: 0 4px 0 8px;
  border-radius: 50%;
}

.dot.teal { background: #0d9488; }
.dot.amber { background: #f0b46a; }

.chart {
  width: 100%;
}

.chart-donut {
  height: 236px;
}

.chart-bar {
  height: 236px;
}

.reservation-panel {
  display: flex;
  min-height: 300px;
  flex-direction: column;
  padding: 20px;
  background: #0f1c2b;
  border-color: #0f1c2b;
  color: #e7eef7;
}

.reservation-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.reservation-kicker {
  color: #5f7b83;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 1.5px;
}

.reservation-head h3 {
  margin-top: 7px;
  font-size: 14px;
  font-weight: 600;
}

.health-pill {
  padding: 4px 9px;
  border: 1px solid rgba(45, 212, 191, 0.24);
  border-radius: 999px;
  background: rgba(45, 212, 191, 0.08);
  color: #5eead4;
  font-size: 10px;
  font-weight: 600;
}

.reservation-value {
  margin-top: 29px;
  font-size: 39px;
  font-weight: 700;
  letter-spacing: -1.6px;
  line-height: 1;
}

.reservation-value span {
  margin-left: 5px;
  color: #8fa3b7;
  font-size: 12px;
  font-weight: 500;
}

.reservation-sub {
  margin-top: 9px;
  color: #7f93a8;
  font-size: 11px;
}

.reservation-bars {
  margin-top: auto;
  padding-top: 25px;
}

.bar-line {
  display: flex;
  justify-content: space-between;
  color: #9fb0c3;
  font-size: 10px;
}

.bar-line strong {
  color: #dbe7f3;
  font-size: 11px;
}

.bar-line.muted {
  margin-top: 10px;
}

.bar-track {
  height: 5px;
  margin-top: 7px;
  overflow: hidden;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.16);
}

.bar-fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: #2dd4bf;
}

.reservation-foot {
  display: flex;
  align-items: center;
  margin-top: 20px;
  padding-top: 15px;
  border-top: 1px solid rgba(148, 163, 184, 0.13);
  color: #7f93a8;
  font-size: 10px;
}

.pulse-dot {
  width: 6px;
  height: 6px;
  margin-right: 7px;
  border-radius: 50%;
  background: #2dd4bf;
  box-shadow: 0 0 0 3px rgba(45, 212, 191, 0.1);
}

.activity-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
  margin-top: 14px;
}

.activity-panel {
  padding: 18px 20px 8px;
  min-height: 250px;
}

.activity-list,
.history-list {
  margin-top: 12px;
}

.activity-item,
.history-item {
  display: flex;
  align-items: center;
  gap: 11px;
  min-height: 56px;
  padding: 9px 0;
  border-bottom: 1px solid #f1f4f7;
}

.activity-item:last-child,
.history-item:last-child {
  border-bottom: 0;
}

.activity-icon {
  display: grid;
  width: 30px;
  height: 30px;
  flex: none;
  place-items: center;
  border-radius: 8px;
}

.activity-icon.inbound { background: #e8f7f2; color: #0f766e; }
.activity-icon.outbound { background: #fff4e5; color: #b45309; }

.activity-main {
  min-width: 0;
  flex: 1;
}

.activity-title {
  overflow: hidden;
  color: var(--sf-ink);
  font-size: 12px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.activity-meta {
  overflow: hidden;
  margin-top: 4px;
  color: var(--sf-muted);
  font-size: 10px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.activity-right {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
}

.activity-right strong {
  color: #334155;
  font-size: 12px;
  font-weight: 700;
}

.history-dot {
  width: 6px;
  height: 6px;
  flex: none;
  border-radius: 50%;
  background: #0d9488;
}

.history-flow {
  display: flex;
  align-items: center;
  gap: 4px;
  color: #94a3b8;
  font-size: 10px;
}

.history-flow strong {
  color: var(--sf-ink);
  font-size: 11px;
}

@media (max-width: 1280px) {
  .stat-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .analysis-grid { grid-template-columns: 1fr 1fr; }
  .reservation-panel { grid-column: span 2; min-height: 250px; }
  .activity-grid { grid-template-columns: 1fr 1fr; }
}

@media (max-width: 860px) {
  .stat-grid,
  .analysis-grid,
  .activity-grid { grid-template-columns: 1fr; }
  .reservation-panel { grid-column: auto; }
}
</style>
