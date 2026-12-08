<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import { listHistory } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { InventoryHistory } from '@/types'
import { formatDate, formatMoney, formatNumber, numberValue } from '@/utils/format'
import { orderTypeLabel, orderTypeType } from '@/utils/labels'

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<InventoryHistory[]>([])
const total = ref(0)
const dateRange = ref<[string, string] | null>(null)

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  orderType: undefined as number | undefined,
  warehouseId: '',
  orderNo: '',
  itemName: ''
})

const typeOptions = [
  { value: 1, label: '入库' },
  { value: 2, label: '出库' },
  { value: 3, label: '移库' },
  { value: 4, label: '盘库' }
]

async function load() {
  loading.value = true
  try {
    const res = await listHistory({
      ...query,
      startTime: dateRange.value ? `${dateRange.value[0]} 00:00:00` : undefined,
      endTime: dateRange.value ? `${dateRange.value[1]} 23:59:59` : undefined
    })
    rows.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  Object.assign(query, { pageNum: 1, orderType: undefined, warehouseId: '', orderNo: '', itemName: '' })
  dateRange.value = null
  load()
}

function changeClass(value: unknown) {
  const number = numberValue(value)
  return number > 0 ? 'change-plus' : number < 0 ? 'change-minus' : 'change-zero'
}

onMounted(async () => {
  await meta.ensureWarehouses()
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="库存流水"
      subtitle="库存变化的完整审计轨迹。入库、出库、移库、盘库的每一次数量变化都会在这里留下记录。"
    >
      <template #actions>
        <el-button @click="load"><el-icon><Refresh /></el-icon>刷新流水</el-button>
      </template>
    </PageHeader>

    <div class="audit-note">
      <el-icon><DataLine /></el-icon>
      <span>流水由后端业务事务写入，前端只读。操作前数量与操作后数量可用于核对库存变化。</span>
    </div>

    <div class="sf-panel sf-filter-bar">
      <el-select v-model="query.orderType" placeholder="业务类型" clearable @change="search">
        <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.warehouseId" placeholder="全部仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-input v-model="query.orderNo" placeholder="操作单号" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.itemName" placeholder="商品名称" clearable @keyup.enter="search" />
      <el-date-picker
        v-model="dateRange"
        type="daterange"
        value-format="YYYY-MM-DD"
        start-placeholder="开始日期"
        end-placeholder="结束日期"
        range-separator="至"
        style="width: 255px"
        @change="search"
      />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 条流水</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无库存流水">
        <el-table-column label="操作时间" width="160">
          <template #default="{ row }"><span class="time-cell">{{ formatDate(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="业务类型" width="90" align="center">
          <template #default="{ row }">
            <StatusPill :label="orderTypeLabel(row.orderType)" :type="orderTypeType(row.orderType)" />
          </template>
        </el-table-column>
        <el-table-column label="操作单号" min-width="175">
          <template #default="{ row }"><span class="sf-mono order-no">{{ row.orderNo }}</span></template>
        </el-table-column>
        <el-table-column label="商品 / 规格" min-width="190">
          <template #default="{ row }">
            <div class="sf-strong">{{ row.item?.itemName || '—' }}</div>
            <div class="sf-muted cell-sub">{{ row.itemSku?.skuName || '—' }}<span v-if="row.itemSku?.skuCode"> · {{ row.itemSku.skuCode }}</span></div>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="135">
          <template #default="{ row }">{{ meta.warehouseMap.get(row.warehouseId)?.warehouseName || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作前" width="85" align="right">
          <template #default="{ row }"><span class="qty-before">{{ formatNumber(row.beforeQuantity) }}</span></template>
        </el-table-column>
        <el-table-column label="变化" width="85" align="right">
          <template #default="{ row }">
            <span class="qty-change" :class="changeClass(row.quantity)">
              {{ numberValue(row.quantity) > 0 ? '+' : '' }}{{ formatNumber(row.quantity) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="操作后" width="85" align="right">
          <template #default="{ row }"><span class="qty-after">{{ formatNumber(row.afterQuantity) }}</span></template>
        </el-table-column>
        <el-table-column label="金额" width="100" align="right">
          <template #default="{ row }"><span class="sf-muted">{{ formatMoney(row.amount) }}</span></template>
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
.audit-note {
  display: flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 14px;
  padding: 12px 15px;
  border: 1px solid #dfe9f1;
  border-radius: 9px;
  background: #f7fafc;
  color: #62758a;
  font-size: 11px;
}

.result-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.time-cell {
  color: #64748b;
  font-size: 11px;
}

.order-no {
  color: #35506c;
  font-size: 11px;
  font-weight: 600;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.qty-before,
.qty-after,
.qty-change {
  font-family: Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
}

.qty-before,
.qty-after { color: #52677f; }

.change-plus { color: #0f766e; }
.change-minus { color: #b91c1c; }
.change-zero { color: #94a3b8; }
</style>
