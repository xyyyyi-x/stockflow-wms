<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import OrderDetailDrawer from '@/components/OrderDetailDrawer.vue'
import { getMovement, listInventoryNoPage, listMovements, moveInventory } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { MovementOrder, SkuOption } from '@/types'
import { availableQuantity, formatDate, formatNumber, makeOrderNo } from '@/utils/format'
import { orderStatusLabel, orderStatusType } from '@/utils/labels'

interface MoveLine {
  skuId: string
  quantity: number | undefined
  amount: number | undefined
}

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<MovementOrder[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const detailVisible = ref(false)
const detailOrder = ref<MovementOrder | null>(null)
const availableMap = ref<Map<string, number>>(new Map())

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  orderNo: '',
  orderStatus: undefined as number | undefined,
  sourceWarehouseId: ''
})

const form = reactive({
  orderNo: '',
  sourceWarehouseId: '',
  targetWarehouseId: '',
  remark: '',
  details: [{ skuId: '', quantity: 1, amount: undefined }] as MoveLine[]
})

const rules: FormRules = {
  orderNo: [{ required: true, message: '请输入移库单号', trigger: 'blur' }],
  sourceWarehouseId: [{ required: true, message: '请选择源仓库', trigger: 'change' }],
  targetWarehouseId: [{
    required: true,
    message: '请选择目标仓库',
    trigger: 'change'
  }, {
    validator: (_rule, value, callback) => {
      if (value && value === form.sourceWarehouseId) callback(new Error('源仓库与目标仓库不能相同'))
      else callback()
    },
    trigger: 'change'
  }]
}

const statusOptions = [
  { value: 0, label: '待移库' },
  { value: 1, label: '已完成' },
  { value: -1, label: '作废' }
]

async function load() {
  loading.value = true
  try {
    const res = await listMovements(query)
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
  Object.assign(query, { pageNum: 1, orderNo: '', orderStatus: undefined, sourceWarehouseId: '' })
  load()
}

async function loadAvailable(warehouseId: string) {
  if (!warehouseId) {
    availableMap.value = new Map()
    return
  }
  const res = await listInventoryNoPage({ warehouseId })
  const map = new Map<string, number>()
  for (const row of res.data || []) {
    map.set(row.skuId, availableQuantity(row.quantity, row.reservedQuantity))
  }
  availableMap.value = map
}

async function openCreate() {
  await Promise.all([meta.ensureWarehouses(), meta.ensureSkus()])
  Object.assign(form, {
    orderNo: makeOrderNo('YK'),
    sourceWarehouseId: meta.warehouses[0]?.id || '',
    targetWarehouseId: meta.warehouses[1]?.id || '',
    remark: '',
    details: [{ skuId: '', quantity: 1, amount: undefined }]
  })
  await loadAvailable(form.sourceWarehouseId)
  dialogVisible.value = true
}

function addLine() {
  form.details.push({ skuId: '', quantity: 1, amount: undefined })
}

function removeLine(index: number) {
  if (form.details.length <= 1) {
    ElMessage.warning('至少保留一条移库明细')
    return
  }
  form.details.splice(index, 1)
}

function skuLabel(sku: SkuOption) {
  return `${sku.itemName} · ${sku.skuName}${sku.skuCode ? ` (${sku.skuCode})` : ''}`
}

function skuOptionsForLine(line: MoveLine): SkuOption[] {
  const selected = new Set(form.details.filter(item => item !== line && item.skuId).map(item => item.skuId))
  return meta.skuOptions.filter(sku => !selected.has(sku.id))
}

function availableFor(skuId: string): number {
  return skuId ? (availableMap.value.get(skuId) ?? 0) : 0
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (!form.details.length || form.details.some(line => !line.skuId || !line.quantity || line.quantity <= 0)) {
    ElMessage.warning('请完整填写移库明细')
    return
  }
  saving.value = true
  try {
    await moveInventory({
      orderNo: form.orderNo.trim(),
      sourceWarehouseId: form.sourceWarehouseId,
      targetWarehouseId: form.targetWarehouseId,
      remark: form.remark.trim() || null,
      details: form.details.map(line => ({
        skuId: line.skuId,
        sourceWarehouseId: form.sourceWarehouseId,
        targetWarehouseId: form.targetWarehouseId,
        quantity: line.quantity,
        amount: line.amount ?? null
      }))
    })
    ElMessage.success('移库完成，源仓与目标仓库存已同步更新')
    dialogVisible.value = false
    await load()
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function openDetail(row: MovementOrder) {
  const res = await getMovement(row.id)
  detailOrder.value = res.data
  detailVisible.value = true
}

watch(() => form.sourceWarehouseId, (value, oldValue) => {
  if (dialogVisible.value && value && value !== oldValue) loadAvailable(value)
})

onMounted(async () => {
  await meta.ensureWarehouses()
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="移库管理"
      subtitle="移库只能扣减未预占库存。源仓可用库存不足时，整笔移库事务回滚。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建移库单</el-button>
      </template>
    </PageHeader>

    <div class="rule-strip">
      <el-icon><Switch /></el-icon>
      <span><b>移库规则</b>：源仓可移数量 = 现存库存 − 预占库存。已被出库单预占的数量不能移走。</span>
    </div>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.orderNo" placeholder="移库单号" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-select v-model="query.orderStatus" placeholder="移库状态" clearable @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.sourceWarehouseId" placeholder="源仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 张移库单</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无移库单">
        <el-table-column label="移库单号" min-width="190">
          <template #default="{ row }"><span class="sf-strong sf-mono">{{ row.orderNo }}</span></template>
        </el-table-column>
        <el-table-column label="移库路径" min-width="260">
          <template #default="{ row }">
            <div class="route">
              <span class="route-node source">{{ meta.warehouseMap.get(row.sourceWarehouseId)?.warehouseName || '—' }}</span>
              <span class="route-arrow"><el-icon><Right /></el-icon></span>
              <span class="route-node target">{{ meta.warehouseMap.get(row.targetWarehouseId)?.warehouseName || '—' }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="移库数量" width="120" align="right">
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

    <el-dialog v-model="dialogVisible" title="新建移库单" width="780px" destroy-on-close top="5vh">
      <div class="dialog-tip">
        <el-icon><InfoFilled /></el-icon>
        <span>提交即执行移库：源仓扣减未预占库存，目标仓增加库存，并生成两条库存流水。源仓可用不足时整单回滚。</span>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="移库单号" prop="orderNo">
            <el-input v-model="form.orderNo" maxlength="22" />
          </el-form-item>
          <el-form-item label="源仓库" prop="sourceWarehouseId">
            <el-select v-model="form.sourceWarehouseId" style="width: 100%">
              <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="目标仓库" prop="targetWarehouseId">
            <el-select v-model="form.targetWarehouseId" style="width: 100%">
              <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" :disabled="item.id === form.sourceWarehouseId" />
            </el-select>
          </el-form-item>
          <el-form-item label="备注">
            <el-input v-model="form.remark" maxlength="200" placeholder="可选" />
          </el-form-item>
        </div>

        <div class="line-head">
          <span>移库明细</span>
          <el-button size="small" @click="addLine"><el-icon><Plus /></el-icon>添加明细</el-button>
        </div>
        <div class="line-table">
          <div class="line-row line-row-head">
            <span>SKU *</span>
            <span>数量 *</span>
            <span>可移库存</span>
            <span />
          </div>
          <div v-for="(line, index) in form.details" :key="index" class="line-row">
            <el-select v-model="line.skuId" filterable placeholder="搜索商品或 SKU" style="width: 100%">
              <el-option v-for="sku in skuOptionsForLine(line)" :key="sku.id" :label="skuLabel(sku)" :value="sku.id" />
            </el-select>
            <el-input-number v-model="line.quantity" :min="0.01" :precision="2" :controls="false" style="width: 100%" />
            <div class="available-cell">
              <span :class="{ zero: availableFor(line.skuId) <= 0 }">{{ line.skuId ? formatNumber(availableFor(line.skuId)) : '—' }}</span>
            </div>
            <el-button link type="danger" @click="removeLine(index)"><el-icon><Delete /></el-icon></el-button>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">提交移库</el-button>
      </template>
    </el-dialog>

    <OrderDetailDrawer v-model="detailVisible" :order="detailOrder" kind="movement" />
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

.route {
  display: flex;
  align-items: center;
  gap: 8px;
}

.route-node {
  padding: 4px 8px;
  border-radius: 5px;
  font-size: 11px;
  font-weight: 600;
}

.route-node.source {
  background: #f1f5f9;
  color: #52677f;
}

.route-node.target {
  background: #e8f7f2;
  color: #0f766e;
}

.route-arrow {
  color: #a5b2c0;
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
  margin-bottom: 16px;
  padding: 11px 13px;
  border: 1px solid #dfe9f1;
  border-radius: 8px;
  background: #f7fafc;
  color: #62758a;
  font-size: 11px;
  line-height: 1.6;
}

.line-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 4px 0 10px;
  padding-top: 14px;
  border-top: 1px solid var(--sf-border);
  color: var(--sf-ink);
  font-size: 13px;
  font-weight: 700;
}

.line-table {
  overflow: hidden;
  border: 1px solid var(--sf-border);
  border-radius: 9px;
}

.line-row {
  display: grid;
  grid-template-columns: 1.8fr 0.8fr 0.7fr 30px;
  gap: 9px;
  align-items: center;
  padding: 8px 10px;
  border-bottom: 1px solid #f0f3f6;
}

.line-row:last-child {
  border-bottom: 0;
}

.line-row-head {
  padding-top: 9px;
  padding-bottom: 9px;
  background: #f8fafb;
  color: var(--sf-muted);
  font-size: 10px;
  font-weight: 600;
}

.available-cell {
  color: #0f766e;
  font-family: Consolas, monospace;
  font-size: 12px;
  font-weight: 700;
}

.available-cell .zero {
  color: #b91c1c;
}

@media (max-width: 760px) {
  .form-grid { grid-template-columns: 1fr; }
}
</style>
