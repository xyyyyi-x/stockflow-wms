<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import OrderDetailDrawer from '@/components/OrderDetailDrawer.vue'
import { addShipment, cancelShipment, confirmShipment, getShipment, listInventoryNoPage, listShipments } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { ShipmentOrder, SkuOption } from '@/types'
import { availableQuantity, formatDate, formatMoney, formatNumber, makeOrderNo, numberValue } from '@/utils/format'
import {
  orderStatusLabel,
  orderStatusType,
  reservationLabel,
  reservationType,
  shipmentTypeLabel
} from '@/utils/labels'

interface ShipmentLine {
  skuId: string
  quantity: number | undefined
  amount: number | undefined
}

const route = useRoute()
const router = useRouter()
const meta = useMetaStore()
const loading = ref(false)
const rows = ref<ShipmentOrder[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const detailVisible = ref(false)
const detailOrder = ref<ShipmentOrder | null>(null)
const availableMap = ref<Map<string, number>>(new Map())
const stats = reactive({ pending: 0, finished: 0, cancelled: 0 })

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  orderNo: '',
  bizOrderNo: '',
  orderStatus: undefined as number | undefined,
  optType: undefined as number | undefined,
  warehouseId: ''
})

const form = reactive({
  orderNo: '',
  bizOrderNo: '',
  optType: 2 as number,
  merchantId: '',
  warehouseId: '',
  remark: '',
  details: [{ skuId: '', quantity: 1, amount: undefined }] as ShipmentLine[]
})

const rules: FormRules = {
  orderNo: [{ required: true, message: '请输入出库单号', trigger: 'blur' }],
  warehouseId: [{ required: true, message: '请选择出库仓库', trigger: 'change' }],
  optType: [{ required: true, message: '请选择出库类型', trigger: 'change' }]
}

const typeOptions = [
  { value: 1, label: '退货出库' },
  { value: 2, label: '销售出库' },
  { value: 3, label: '生产出库' }
]

const statusOptions = [
  { value: 0, label: '待确认' },
  { value: 1, label: '已完成' },
  { value: -1, label: '已取消' }
]

async function load() {
  loading.value = true
  try {
    const res = await listShipments(query)
    rows.value = res.rows
    total.value = res.total
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  const [pending, finished, cancelled] = await Promise.all([
    listShipments({ pageNum: 1, pageSize: 1, orderStatus: 0 }),
    listShipments({ pageNum: 1, pageSize: 1, orderStatus: 1 }),
    listShipments({ pageNum: 1, pageSize: 1, orderStatus: -1 })
  ])
  stats.pending = pending.total
  stats.finished = finished.total
  stats.cancelled = cancelled.total
}

async function refreshAll() {
  await Promise.all([load(), loadStats()])
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  Object.assign(query, {
    pageNum: 1,
    orderNo: '',
    bizOrderNo: '',
    orderStatus: undefined,
    optType: undefined,
    warehouseId: ''
  })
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
  await Promise.all([meta.ensureWarehouses(), meta.ensureSkus(), meta.ensureMerchants()])
  Object.assign(form, {
    orderNo: makeOrderNo('CK'),
    bizOrderNo: '',
    optType: 2,
    merchantId: meta.customerOptions[0]?.id || '',
    warehouseId: meta.warehouses[0]?.id || '',
    remark: '',
    details: [{ skuId: '', quantity: 1, amount: undefined }]
  })
  await loadAvailable(form.warehouseId)
  dialogVisible.value = true
}

async function onWarehouseChange() {
  await loadAvailable(form.warehouseId)
}

function addLine() {
  form.details.push({ skuId: '', quantity: 1, amount: undefined })
}

function removeLine(index: number) {
  if (form.details.length <= 1) {
    ElMessage.warning('至少保留一条出库明细')
    return
  }
  form.details.splice(index, 1)
}

function skuLabel(sku: SkuOption) {
  return `${sku.itemName} · ${sku.skuName}${sku.skuCode ? ` (${sku.skuCode})` : ''}`
}

function skuOptionsForLine(line: ShipmentLine): SkuOption[] {
  const selected = new Set(form.details.filter(item => item !== line && item.skuId).map(item => item.skuId))
  return meta.skuOptions.filter(sku => !selected.has(sku.id))
}

function availableFor(skuId: string): number | null {
  if (!skuId) return null
  return availableMap.value.get(skuId) ?? 0
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (!form.details.length) {
    ElMessage.warning('请添加出库明细')
    return
  }
  if (form.details.some(line => !line.skuId || !line.quantity || line.quantity <= 0)) {
    ElMessage.warning('请完整填写每条明细的 SKU 与数量')
    return
  }
  if (new Set(form.details.map(line => line.skuId)).size !== form.details.length) {
    ElMessage.warning('同一出库单不能包含重复 SKU')
    return
  }

  saving.value = true
  try {
    await addShipment({
      orderNo: form.orderNo.trim(),
      bizOrderNo: form.bizOrderNo.trim() || null,
      optType: form.optType,
      merchantId: form.merchantId || null,
      warehouseId: form.warehouseId,
      remark: form.remark.trim() || null,
      details: form.details.map(line => ({
        skuId: line.skuId,
        warehouseId: form.warehouseId,
        quantity: line.quantity,
        amount: line.amount ?? null
      }))
    })
    ElMessage.success('出库单已创建，库存已预占')
    dialogVisible.value = false
    await refreshAll()
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function openDetail(row: ShipmentOrder) {
  const res = await getShipment(row.id)
  detailOrder.value = res.data
  detailVisible.value = true
}

async function handleConfirm(row: ShipmentOrder) {
  try {
    await ElMessageBox.confirm(
      `确认出库单「${row.orderNo}」出库吗？系统将核销预占并扣减库存。`,
      '确认出库',
      { confirmButtonText: '确认出库', cancelButtonText: '取消', type: 'warning' }
    )
    await confirmShipment(row.id)
    ElMessage.success('出库完成，预占已核销')
    await refreshAll()
  } catch {
    // 取消操作或业务校验失败
  }
}

async function handleCancel(row: ShipmentOrder) {
  try {
    await ElMessageBox.confirm(
      `取消出库单「${row.orderNo}」吗？系统将释放预占库存，单据保留为已取消。`,
      '取消出库',
      { confirmButtonText: '取消出库单', cancelButtonText: '保留单据', type: 'warning' }
    )
    await cancelShipment(row.id)
    ElMessage.success('出库单已取消，预占库存已释放')
    await refreshAll()
  } catch {
    // 取消操作或业务校验失败
  }
}

watch(() => form.warehouseId, (value, oldValue) => {
  if (dialogVisible.value && value && value !== oldValue) onWarehouseChange()
})

onMounted(async () => {
  await Promise.all([meta.ensureWarehouses(), meta.ensureMerchants()])
  await refreshAll()
  if (route.query.create === '1') {
    await openCreate()
    router.replace({ path: '/shipments' })
  }
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="出库管理"
      subtitle="创建出库单即预占库存；确认出库核销预占并扣减库存；取消出库释放预占并保留作废记录。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建出库单</el-button>
      </template>
    </PageHeader>

    <div class="shipment-stats">
      <div class="ship-stat pending">
        <span class="stat-label">待确认出库</span>
        <strong>{{ formatNumber(stats.pending) }}</strong>
        <span class="stat-note">已预占库存，等待核销</span>
      </div>
      <div class="ship-stat finished">
        <span class="stat-label">已完成出库</span>
        <strong>{{ formatNumber(stats.finished) }}</strong>
        <span class="stat-note">预占已核销，库存已扣减</span>
      </div>
      <div class="ship-stat cancelled">
        <span class="stat-label">已取消出库</span>
        <strong>{{ formatNumber(stats.cancelled) }}</strong>
        <span class="stat-note">预占已释放，单据保留</span>
      </div>
    </div>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.orderNo" placeholder="出库单号" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.bizOrderNo" placeholder="业务单号" clearable @keyup.enter="search" />
      <el-select v-model="query.orderStatus" placeholder="出库状态" clearable @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.optType" placeholder="出库类型" clearable @change="search">
        <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.warehouseId" placeholder="全部仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 张出库单</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无出库单">
        <el-table-column label="单号 / 业务单号" min-width="205">
          <template #default="{ row }">
            <div class="sf-strong sf-mono">{{ row.orderNo }}</div>
            <div class="sf-muted cell-sub">{{ row.bizOrderNo || '无业务单号' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="135">
          <template #default="{ row }">{{ meta.warehouseMap.get(row.warehouseId)?.warehouseName || '—' }}</template>
        </el-table-column>
        <el-table-column label="客户" min-width="150">
          <template #default="{ row }">
            <span class="sf-muted">{{ row.merchantId ? (meta.merchantMap.get(row.merchantId)?.merchantName || '—') : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="数量 / 金额" width="135" align="right">
          <template #default="{ row }">
            <div class="amount-main">-{{ formatNumber(row.totalQuantity) }}</div>
            <div class="sf-muted cell-sub">{{ formatMoney(row.totalAmount) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="出库类型" width="100">
          <template #default="{ row }">{{ shipmentTypeLabel(row.optType) }}</template>
        </el-table-column>
        <el-table-column label="订单状态" width="95" align="center">
          <template #default="{ row }">
            <StatusPill :label="orderStatusLabel(row.orderStatus, '已取消')" :type="orderStatusType(row.orderStatus)" />
          </template>
        </el-table-column>
        <el-table-column label="预占状态" width="95" align="center">
          <template #default="{ row }">
            <StatusPill :label="reservationLabel(row.orderStatus)" :type="reservationType(row.orderStatus)" />
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="160">
          <template #default="{ row }"><span class="sf-muted">{{ formatDate(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="165" align="right">
          <template #default="{ row }">
            <div class="sf-table-actions">
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <template v-if="row.orderStatus === 0">
                <el-button link type="success" @click="handleConfirm(row)">确认</el-button>
                <el-button link type="warning" @click="handleCancel(row)">取消</el-button>
              </template>
            </div>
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

    <el-dialog v-model="dialogVisible" title="新建出库单" width="800px" destroy-on-close top="4vh">
      <div class="dialog-tip">
        <el-icon><Lock /></el-icon>
        <span>提交即预占库存。若任一 SKU 可用库存不足，整单回滚并提示库存不足；预占后单据不可修改。</span>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="出库单号" prop="orderNo">
            <el-input v-model="form.orderNo" maxlength="22" />
          </el-form-item>
          <el-form-item label="业务单号">
            <el-input v-model="form.bizOrderNo" maxlength="50" placeholder="销售单、生产单等" />
          </el-form-item>
          <el-form-item label="出库类型" prop="optType">
            <el-select v-model="form.optType" style="width: 100%">
              <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="出库仓库" prop="warehouseId">
            <el-select v-model="form.warehouseId" style="width: 100%">
              <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="客户">
            <el-select v-model="form.merchantId" clearable style="width: 100%" placeholder="可选">
              <el-option v-for="item in meta.customerOptions" :key="item.id" :label="item.merchantName" :value="item.id" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="200" placeholder="可选" />
        </el-form-item>

        <div class="line-head">
          <span>出库明细</span>
          <el-button size="small" @click="addLine"><el-icon><Plus /></el-icon>添加明细</el-button>
        </div>
        <div class="line-table">
          <div class="line-row line-row-head">
            <span>SKU *</span>
            <span>数量 *</span>
            <span>金额</span>
            <span />
          </div>
          <div v-for="(line, index) in form.details" :key="index" class="line-row">
            <div class="sku-cell">
              <el-select v-model="line.skuId" filterable placeholder="搜索商品或 SKU" style="width: 100%">
                <el-option v-for="sku in skuOptionsForLine(line)" :key="sku.id" :label="skuLabel(sku)" :value="sku.id" />
              </el-select>
              <div v-if="line.skuId" class="available-note">
                可用库存 <b :class="{ 'is-zero': availableFor(line.skuId) === 0 }">{{ formatNumber(availableFor(line.skuId) || 0) }}</b>
              </div>
            </div>
            <el-input-number v-model="line.quantity" :min="0.01" :precision="2" :controls="false" style="width: 100%" />
            <el-input-number v-model="line.amount" :min="0" :precision="2" :controls="false" placeholder="可选" style="width: 100%" />
            <el-button link type="danger" @click="removeLine(index)"><el-icon><Delete /></el-icon></el-button>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">创建并预占</el-button>
      </template>
    </el-dialog>

    <OrderDetailDrawer v-model="detailVisible" :order="detailOrder" kind="shipment" />
  </div>
</template>

<style scoped>
.shipment-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}

.ship-stat {
  padding: 15px 17px;
  border: 1px solid var(--sf-border);
  border-radius: 10px;
  background: #fff;
}

.stat-label {
  color: var(--sf-muted);
  font-size: 11px;
  font-weight: 600;
}

.ship-stat strong {
  display: block;
  margin-top: 6px;
  color: var(--sf-ink);
  font-size: 25px;
  font-weight: 750;
  letter-spacing: -0.6px;
}

.ship-stat.pending strong { color: #b45309; }
.ship-stat.finished strong { color: #0f766e; }
.ship-stat.cancelled strong { color: #64748b; }

.stat-note {
  display: block;
  margin-top: 4px;
  color: #98a4b2;
  font-size: 10px;
}

.result-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.amount-main {
  color: #b45309;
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
  border: 1px solid #f1dfc0;
  border-radius: 8px;
  background: #fffaf1;
  color: #806a48;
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
  grid-template-columns: 1.8fr 0.8fr 0.8fr 30px;
  gap: 9px;
  align-items: start;
  padding: 8px 10px;
  border-bottom: 1px solid #f0f3f6;
}

.line-row:last-child {
  border-bottom: 0;
}

.line-row-head {
  align-items: center;
  padding-top: 9px;
  padding-bottom: 9px;
  background: #f8fafb;
  color: var(--sf-muted);
  font-size: 10px;
  font-weight: 600;
}

.sku-cell {
  min-width: 0;
}

.available-note {
  margin-top: 5px;
  color: #8a97a6;
  font-size: 10px;
}

.available-note b {
  color: #0f766e;
  font-weight: 700;
}

.available-note b.is-zero {
  color: #b91c1c;
}

@media (max-width: 760px) {
  .form-grid,
  .shipment-stats { grid-template-columns: 1fr; }
}
</style>
