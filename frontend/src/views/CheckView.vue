<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import OrderDetailDrawer from '@/components/OrderDetailDrawer.vue'
import { getCheck, listChecks, listInventoryNoPage, submitCheck } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { CheckOrder } from '@/types'
import { formatDate, formatNumber, makeOrderNo, numberValue } from '@/utils/format'
import { orderStatusLabel, orderStatusType } from '@/utils/labels'

interface CheckRow {
  inventoryId: string
  skuId: string
  itemName: string
  skuName: string
  skuCode: string
  book: number
  reserved: number
  target: number
  selected: boolean
}

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<CheckOrder[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const detailVisible = ref(false)
const detailOrder = ref<CheckOrder | null>(null)
const checkRows = ref<CheckRow[]>([])
const rowKeyword = ref('')
const loadingRows = ref(false)

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  orderNo: '',
  orderStatus: undefined as number | undefined,
  warehouseId: ''
})

const form = reactive({
  orderNo: '',
  warehouseId: '',
  remark: ''
})

const rules: FormRules = {
  orderNo: [{ required: true, message: '请输入盘库单号', trigger: 'blur' }],
  warehouseId: [{ required: true, message: '请选择盘库仓库', trigger: 'change' }]
}

const statusOptions = [
  { value: 0, label: '待盘库' },
  { value: 1, label: '已完成' },
  { value: -1, label: '作废' }
]

const filteredRows = computed(() => {
  const keyword = rowKeyword.value.trim().toLowerCase()
  if (!keyword) return checkRows.value
  return checkRows.value.filter(row =>
    row.itemName.toLowerCase().includes(keyword)
    || row.skuName.toLowerCase().includes(keyword)
    || row.skuCode.toLowerCase().includes(keyword)
  )
})

const selectedRows = computed(() => checkRows.value.filter(row => row.selected))
const invalidRows = computed(() => selectedRows.value.filter(row => row.target < row.reserved))
const allSelected = computed(() => filteredRows.value.length > 0 && filteredRows.value.every(row => row.selected))

async function load() {
  loading.value = true
  try {
    const res = await listChecks(query)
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
  Object.assign(query, { pageNum: 1, orderNo: '', orderStatus: undefined, warehouseId: '' })
  load()
}

async function loadCheckRows(warehouseId: string) {
  checkRows.value = []
  if (!warehouseId) return
  loadingRows.value = true
  try {
    const res = await listInventoryNoPage({ warehouseId })
    checkRows.value = (res.data || []).map(row => ({
      inventoryId: row.id,
      skuId: row.skuId,
      itemName: row.item?.itemName || '未命名物料',
      skuName: row.itemSku?.skuName || '—',
      skuCode: row.itemSku?.skuCode || '',
      book: numberValue(row.quantity),
      reserved: numberValue(row.reservedQuantity),
      target: numberValue(row.quantity),
      selected: true
    }))
  } finally {
    loadingRows.value = false
  }
}

async function openCreate() {
  await meta.ensureWarehouses()
  Object.assign(form, {
    orderNo: makeOrderNo('PK'),
    warehouseId: meta.warehouses[0]?.id || '',
    remark: ''
  })
  rowKeyword.value = ''
  await loadCheckRows(form.warehouseId)
  dialogVisible.value = true
}

function toggleAll() {
  const value = !allSelected.value
  filteredRows.value.forEach(row => { row.selected = value })
}

function diff(row: CheckRow) {
  return row.target - row.book
}

function lineInvalid(row: CheckRow) {
  return row.selected && row.target < row.reserved
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (!selectedRows.value.length) {
    ElMessage.warning('请至少选择一个盘点 SKU')
    return
  }
  if (invalidRows.value.length) {
    ElMessage.warning('实盘数量不能低于该 SKU 的预占库存')
    return
  }
  saving.value = true
  try {
    await submitCheck({
      orderNo: form.orderNo.trim(),
      warehouseId: form.warehouseId,
      remark: form.remark.trim() || undefined,
      details: selectedRows.value.map(row => ({
        skuId: row.skuId,
        warehouseId: form.warehouseId,
        quantity: row.book,
        checkQuantity: row.target
      }))
    })
    ElMessage.success('盘库完成，库存与流水已同步更新')
    dialogVisible.value = false
    await load()
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function openDetail(row: CheckOrder) {
  const res = await getCheck(row.id)
  detailOrder.value = res.data
  detailVisible.value = true
}

watch(() => form.warehouseId, (value, oldValue) => {
  if (dialogVisible.value && value && value !== oldValue) loadCheckRows(value)
})

onMounted(async () => {
  await meta.ensureWarehouses()
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="盘库管理"
      subtitle="盘库用于校正账面库存。实盘数量不能低于该 SKU 当前预占库存，差额将写入库存流水。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建盘库单</el-button>
      </template>
    </PageHeader>

    <div class="rule-strip">
      <el-icon><DocumentChecked /></el-icon>
      <span><b>盘库约束</b>：实盘数量 ≥ 预占库存。预占中的库存不能被盘点调低，避免破坏已承诺的出库单。</span>
    </div>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.orderNo" placeholder="盘库单号" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="query.orderStatus" placeholder="盘库状态" clearable @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.warehouseId" placeholder="全部仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 张盘库单</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无盘库单">
        <el-table-column label="盘库单号" min-width="190">
          <template #default="{ row }"><span class="sf-strong sf-mono">{{ row.orderNo }}</span></template>
        </el-table-column>
        <el-table-column label="仓库" width="150">
          <template #default="{ row }">{{ meta.warehouseMap.get(row.warehouseId)?.warehouseName || '—' }}</template>
        </el-table-column>
        <el-table-column label="实盘汇总" width="120" align="right">
          <template #default="{ row }"><span class="qty">{{ formatNumber(row.totalQuantity) }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="100" align="center">
          <template #default="{ row }">
            <StatusPill :label="orderStatusLabel(row.orderStatus)" :type="orderStatusType(row.orderStatus)" />
          </template>
        </el-table-column>
        <el-table-column label="操作人" width="100">
          <template #default="{ row }"><span class="sf-muted">{{ row.createBy || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }"><span class="sf-muted">{{ formatDate(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="备注" min-width="150">
          <template #default="{ row }"><span class="sf-muted">{{ row.remark || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="90" align="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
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

    <el-dialog v-model="dialogVisible" title="新建盘库单" width="860px" destroy-on-close top="3vh">
      <div class="dialog-tip">
        <el-icon><InfoFilled /></el-icon>
        <span>默认全部 SKU 选中并填入账面数量。调整实盘数量后提交，差额会写入库存流水；低于预占库存将无法提交。</span>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="盘库单号" prop="orderNo">
            <el-input v-model="form.orderNo" maxlength="22" />
          </el-form-item>
          <el-form-item label="盘库仓库" prop="warehouseId">
            <el-select v-model="form.warehouseId" style="width: 100%">
              <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="form.remark" maxlength="200" placeholder="可选" />
          </el-form-item>
        </div>
      </el-form>

      <div class="check-toolbar">
        <div class="check-toolbar-left">
          <el-checkbox :model-value="allSelected" :indeterminate="selectedRows.length > 0 && !allSelected" @change="toggleAll">全选</el-checkbox>
          <span class="selected-count">已选 {{ selectedRows.length }} / {{ checkRows.length }}</span>
        </div>
        <el-input v-model="rowKeyword" size="small" placeholder="筛选商品或 SKU" clearable style="width: 190px">
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
      </div>

      <div class="check-table" v-loading="loadingRows">
        <div class="check-row check-row-head">
          <span />
          <span>商品 / SKU</span>
          <span>账面</span>
          <span>预占</span>
          <span>实盘数量</span>
          <span>盈亏</span>
        </div>
        <div v-for="row in filteredRows" :key="row.inventoryId" class="check-row" :class="{ invalid: lineInvalid(row) }">
          <el-checkbox v-model="row.selected" />
          <div class="check-product">
            <div class="product-name">{{ row.itemName }}</div>
            <div class="product-sku">{{ row.skuName }}<span v-if="row.skuCode"> · {{ row.skuCode }}</span></div>
          </div>
          <span class="book-qty">{{ formatNumber(row.book) }}</span>
          <span class="reserved-qty">{{ formatNumber(row.reserved) }}</span>
          <el-input-number v-model="row.target" :min="0" :precision="2" :controls="false" :disabled="!row.selected" style="width: 100%" />
          <span
            class="diff"
            :class="{ plus: diff(row) > 0, minus: diff(row) < 0, zero: diff(row) === 0 }"
          >{{ diff(row) > 0 ? '+' : '' }}{{ formatNumber(diff(row)) }}</span>
        </div>
        <div v-if="!filteredRows.length" class="sf-empty">该仓库暂无可盘点库存</div>
      </div>
      <div v-if="invalidRows.length" class="invalid-tip">
        有 {{ invalidRows.length }} 个 SKU 的实盘数量低于预占库存，请调整后再提交。
      </div>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="invalidRows.length > 0" @click="submit">提交盘库</el-button>
      </template>
    </el-dialog>

    <OrderDetailDrawer v-model="detailVisible" :order="detailOrder" kind="check" />
  </div>
</template>

<style scoped>
.rule-strip {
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

.rule-strip b {
  color: #334e68;
  font-weight: 700;
}

.result-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.qty {
  color: var(--sf-ink);
  font-family: Consolas, monospace;
  font-size: 13px;
  font-weight: 700;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.dialog-tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 14px;
  padding: 11px 13px;
  border: 1px solid #dfe9f1;
  border-radius: 8px;
  background: #f7fafc;
  color: #62758a;
  font-size: 11px;
  line-height: 1.6;
}

.check-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 4px 0 8px;
  padding-top: 12px;
  border-top: 1px solid var(--sf-border);
}

.check-toolbar-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.selected-count {
  color: var(--sf-muted);
  font-size: 11px;
}

.check-table {
  max-height: 330px;
  overflow-y: auto;
  border: 1px solid var(--sf-border);
  border-radius: 9px;
}

.check-row {
  display: grid;
  grid-template-columns: 28px 1.65fr 0.6fr 0.6fr 0.9fr 0.7fr;
  gap: 8px;
  align-items: center;
  min-height: 50px;
  padding: 6px 10px;
  border-bottom: 1px solid #f0f3f6;
}

.check-row:last-child {
  border-bottom: 0;
}

.check-row-head {
  position: sticky;
  z-index: 1;
  top: 0;
  min-height: 34px;
  background: #f8fafb;
  color: var(--sf-muted);
  font-size: 10px;
  font-weight: 600;
}

.check-row.invalid {
  background: #fff8f6;
}

.check-product {
  min-width: 0;
}

.product-name {
  overflow: hidden;
  color: var(--sf-ink);
  font-size: 11px;
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.product-sku {
  overflow: hidden;
  margin-top: 3px;
  color: var(--sf-muted);
  font-size: 9px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.book-qty,
.reserved-qty,
.diff {
  font-family: Consolas, monospace;
  font-size: 11px;
  text-align: right;
}

.book-qty { color: #334155; }
.reserved-qty { color: #b45309; }

.diff.plus { color: #0f766e; font-weight: 700; }
.diff.minus { color: #b91c1c; font-weight: 700; }
.diff.zero { color: #a1adb9; }

.invalid-tip {
  margin-top: 10px;
  padding: 9px 11px;
  border-radius: 7px;
  background: #fff1f0;
  color: #b91c1c;
  font-size: 11px;
}

@media (max-width: 760px) {
  .form-grid { grid-template-columns: 1fr; }
  .check-row { grid-template-columns: 24px 1.4fr 0.5fr 0.5fr 0.8fr 0.6fr; }
}
</style>
