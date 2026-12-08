<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import { useMetaStore } from '@/stores/meta'
import { listInventoryBoard, listInventoryNoPage } from '@/api/wms'
import type { InventoryRow } from '@/types'
import { availableQuantity, formatNumber, numberValue } from '@/utils/format'
import { inventoryStatus } from '@/utils/labels'

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<InventoryRow[]>([])
const total = ref(0)

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  warehouseId: '',
  itemName: '',
  skuCode: ''
})

const summary = reactive({
  quantity: 0,
  reserved: 0,
  available: 0,
  reservedRows: 0
})

async function loadSummary() {
  const res = await listInventoryNoPage({
    warehouseId: query.warehouseId || undefined,
    itemName: query.itemName || undefined,
    skuCode: query.skuCode || undefined
  })
  const data = res.data || []
  summary.quantity = data.reduce((sum, row) => sum + numberValue(row.quantity), 0)
  summary.reserved = data.reduce((sum, row) => sum + numberValue(row.reservedQuantity), 0)
  summary.available = data.reduce((sum, row) => sum + availableQuantity(row.quantity, row.reservedQuantity), 0)
  summary.reservedRows = data.filter(row => numberValue(row.reservedQuantity) > 0).length
}

async function load() {
  loading.value = true
  try {
    const [board] = await Promise.all([
      listInventoryBoard(query),
      loadSummary()
    ])
    rows.value = board.rows
    total.value = board.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.warehouseId = ''
  query.itemName = ''
  query.skuCode = ''
  query.pageNum = 1
  load()
}

function reservationPercent(row: InventoryRow) {
  const quantity = numberValue(row.quantity)
  if (quantity <= 0) return 0
  return Math.min(100, Math.round((numberValue(row.reservedQuantity) / quantity) * 100))
}

onMounted(async () => {
  await meta.ensureWarehouses()
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="库存查询"
      subtitle="按仓库与 SKU 查看现存、预占和可用库存。可用库存 = 现存库存 − 预占库存。"
    >
      <template #actions>
        <el-button @click="load"><el-icon><Refresh /></el-icon>刷新数据</el-button>
      </template>
    </PageHeader>

    <div class="formula-strip">
      <div class="formula-text">
        <span class="formula-icon"><el-icon><Lock /></el-icon></span>
        <div>
          <strong>预占库存是出库承诺，不是实际出库。</strong>
          <p>创建出库单即占用可用库存；确认出库后核销，取消出库后释放。</p>
        </div>
      </div>
      <div class="formula">
        <span>可用库存</span>
        <b>=</b>
        <span>现存库存</span>
        <b>−</b>
        <span>预占库存</span>
      </div>
    </div>

    <div class="summary-grid">
      <div class="summary-card">
        <div class="summary-label">现存库存</div>
        <div class="summary-value">{{ formatNumber(summary.quantity) }}</div>
        <div class="summary-unit">件 · 当前筛选范围</div>
      </div>
      <div class="summary-card reserved">
        <div class="summary-label">预占库存</div>
        <div class="summary-value">{{ formatNumber(summary.reserved) }}</div>
        <div class="summary-unit">件 · {{ summary.reservedRows }} 条记录</div>
      </div>
      <div class="summary-card available">
        <div class="summary-label">可用库存</div>
        <div class="summary-value">{{ formatNumber(summary.available) }}</div>
        <div class="summary-unit">件 · 可承诺数量</div>
      </div>
    </div>

    <div class="sf-panel sf-filter-bar">
      <el-select v-model="query.warehouseId" placeholder="全部仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-input v-model="query.itemName" placeholder="商品名称" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.skuCode" placeholder="规格编号" clearable @keyup.enter="search" />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 条库存记录</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无库存">
        <el-table-column label="仓库" width="140">
          <template #default="{ row }">
            <span class="warehouse-name">{{ meta.warehouseMap.get(row.warehouseId)?.warehouseName || '未知仓库' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="商品信息" min-width="200">
          <template #default="{ row }">
            <div class="sf-strong">{{ row.item?.itemName || '—' }}</div>
            <div class="sf-muted cell-sub">{{ row.item?.itemCode || '未设置商品编号' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="规格信息" min-width="170">
          <template #default="{ row }">
            <div>{{ row.itemSku?.skuName || '—' }}</div>
            <div class="sf-muted cell-sub sf-mono">{{ row.itemSku?.skuCode || '—' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="现存库存" width="110" align="right">
          <template #default="{ row }">
            <span class="qty-main">{{ formatNumber(row.quantity) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="预占库存" width="110" align="right">
          <template #default="{ row }">
            <span :class="numberValue(row.reservedQuantity) > 0 ? 'qty-reserved' : 'qty-zero'">
              {{ formatNumber(row.reservedQuantity) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="可用库存" width="110" align="right">
          <template #default="{ row }">
            <span class="qty-available">{{ formatNumber(availableQuantity(row.quantity, row.reservedQuantity)) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="预占比例" width="150">
          <template #default="{ row }">
            <div class="ratio-wrap">
              <div class="ratio-track">
                <span class="ratio-fill" :style="{ width: `${reservationPercent(row)}%` }" />
              </div>
              <span class="ratio-text">{{ reservationPercent(row) }}%</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="库存状态" width="110" align="center">
          <template #default="{ row }">
            <StatusPill :label="inventoryStatus(row).label" :type="inventoryStatus(row).type" />
          </template>
        </el-table-column>
      </el-table>
      <el-pagination
        v-model:current-page="query.pageNum"
        v-model:page-size="query.pageSize"
        :total="total"
        :page-sizes="[10, 20, 50]"
        layout="total, sizes, prev, pager, next"
        @current-change="load"
        @size-change="search"
      />
    </div>
  </div>
</template>

<style scoped>
.formula-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 14px;
  padding: 15px 18px;
  border: 1px solid #dcebe8;
  border-radius: 10px;
  background: #f6fbfa;
}

.formula-text {
  display: flex;
  align-items: flex-start;
  gap: 11px;
}

.formula-icon {
  display: grid;
  width: 30px;
  height: 30px;
  flex: none;
  place-items: center;
  border-radius: 8px;
  background: #dff3ef;
  color: #0f766e;
}

.formula-text strong {
  color: #23423f;
  font-size: 12px;
  font-weight: 700;
}

.formula-text p {
  margin-top: 4px;
  color: #748b87;
  font-size: 11px;
}

.formula {
  display: flex;
  align-items: center;
  gap: 7px;
  flex: none;
  color: #55706c;
  font-size: 11px;
}

.formula b {
  color: #9bb1ad;
  font-weight: 500;
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.summary-card {
  padding: 15px 17px;
  border: 1px solid var(--sf-border);
  border-radius: 10px;
  background: #fff;
}

.summary-label {
  color: var(--sf-muted);
  font-size: 11px;
  font-weight: 600;
}

.summary-value {
  margin-top: 7px;
  color: var(--sf-ink);
  font-size: 25px;
  font-weight: 750;
  letter-spacing: -0.7px;
}

.summary-unit {
  margin-top: 4px;
  color: #97a3b2;
  font-size: 10px;
}

.summary-card.reserved .summary-value { color: #b45309; }
.summary-card.available .summary-value { color: #0f766e; }

.result-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.warehouse-name {
  color: #35506c;
  font-size: 12px;
  font-weight: 600;
}

.qty-main,
.qty-available,
.qty-reserved,
.qty-zero {
  font-family: Consolas, "SFMono-Regular", monospace;
  font-size: 13px;
  font-weight: 700;
}

.qty-main { color: var(--sf-ink); }
.qty-available { color: #0f766e; }
.qty-reserved { color: #b45309; }
.qty-zero { color: #b6c0cc; font-weight: 500; }

.ratio-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
}

.ratio-track {
  height: 4px;
  flex: 1;
  overflow: hidden;
  border-radius: 999px;
  background: #eef2f5;
}

.ratio-fill {
  display: block;
  height: 100%;
  border-radius: 999px;
  background: #e6a24d;
}

.ratio-text {
  width: 30px;
  color: #8b98a8;
  font-size: 10px;
  text-align: right;
}

@media (max-width: 900px) {
  .formula-strip { align-items: flex-start; flex-direction: column; }
  .summary-grid { grid-template-columns: 1fr; }
}
</style>
