<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import StatusPill from '@/components/StatusPill.vue'
import OrderDetailDrawer from '@/components/OrderDetailDrawer.vue'
import { getReceipt, listReceipts, warehousing } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { ReceiptOrder, SkuOption } from '@/types'
import { formatDate, formatMoney, formatNumber, makeOrderNo } from '@/utils/format'
import { orderStatusLabel, orderStatusType, receiptTypeLabel } from '@/utils/labels'

interface ReceiptLine {
  skuId: string
  quantity: number | undefined
  amount: number | undefined
}

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<ReceiptOrder[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const detailVisible = ref(false)
const detailOrder = ref<ReceiptOrder | null>(null)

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
  details: [] as ReceiptLine[]
})

const rules: FormRules = {
  orderNo: [{ required: true, message: '请输入入库单号', trigger: 'blur' }],
  warehouseId: [{ required: true, message: '请选择入库仓库', trigger: 'change' }],
  optType: [{ required: true, message: '请选择入库类型', trigger: 'change' }]
}

const typeOptions = [
  { value: 1, label: '生产入库' },
  { value: 2, label: '采购入库' },
  { value: 3, label: '退货入库' },
  { value: 4, label: '归还入库' }
]

const statusOptions = [
  { value: 0, label: '待入库' },
  { value: 1, label: '已完成' },
  { value: -1, label: '作废' }
]

async function load() {
  loading.value = true
  try {
    const res = await listReceipts(query)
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

async function openCreate() {
  await Promise.all([meta.ensureWarehouses(), meta.ensureSkus(), meta.ensureMerchants()])
  Object.assign(form, {
    orderNo: makeOrderNo('RK'),
    bizOrderNo: '',
    optType: 2,
    merchantId: meta.supplierOptions[0]?.id || '',
    warehouseId: meta.warehouses[0]?.id || '',
    remark: '',
    details: [{ skuId: '', quantity: 1, amount: undefined }]
  })
  dialogVisible.value = true
}

function addLine() {
  form.details.push({ skuId: '', quantity: 1, amount: undefined })
}

function removeLine(index: number) {
  if (form.details.length <= 1) {
    ElMessage.warning('至少保留一条入库明细')
    return
  }
  form.details.splice(index, 1)
}

function skuLabel(sku: SkuOption) {
  return `${sku.itemName} · ${sku.skuName}${sku.skuCode ? ` (${sku.skuCode})` : ''}`
}

function skuOptionsForLine(line: ReceiptLine): SkuOption[] {
  const selected = new Set(form.details.filter(item => item !== line && item.skuId).map(item => item.skuId))
  return meta.skuOptions.filter(sku => !selected.has(sku.id))
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (!form.details.length) {
    ElMessage.warning('请添加入库明细')
    return
  }
  if (form.details.some(line => !line.skuId || !line.quantity || line.quantity <= 0)) {
    ElMessage.warning('请完整填写每条明细的 SKU 与数量')
    return
  }
  if (new Set(form.details.map(line => line.skuId)).size !== form.details.length) {
    ElMessage.warning('同一入库单不能包含重复 SKU')
    return
  }

  saving.value = true
  try {
    await warehousing({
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
    ElMessage.success('入库完成，库存与流水已同步更新')
    dialogVisible.value = false
    await load()
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function openDetail(row: ReceiptOrder) {
  const res = await getReceipt(row.id)
  detailOrder.value = res.data
  detailVisible.value = true
}

onMounted(async () => {
  await Promise.all([meta.ensureWarehouses(), meta.ensureMerchants()])
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="入库管理"
      subtitle="入库单提交后立即完成入库，库存增加并生成库存流水。数据链路与后端原子入库逻辑一致。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建入库单</el-button>
      </template>
    </PageHeader>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.orderNo" placeholder="入库单号" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.bizOrderNo" placeholder="业务单号" clearable @keyup.enter="search" />
      <el-select v-model="query.orderStatus" placeholder="入库状态" clearable @change="search">
        <el-option v-for="item in statusOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.optType" placeholder="入库类型" clearable @change="search">
        <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-select v-model="query.warehouseId" placeholder="全部仓库" clearable @change="search">
        <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 张入库单</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无入库单">
        <el-table-column label="单号 / 业务单号" min-width="205">
          <template #default="{ row }">
            <div class="sf-strong sf-mono">{{ row.orderNo }}</div>
            <div class="sf-muted cell-sub">{{ row.bizOrderNo || '无业务单号' }}</div>
          </template>
        </el-table-column>
        <el-table-column label="仓库" width="140">
          <template #default="{ row }">{{ meta.warehouseMap.get(row.warehouseId)?.warehouseName || '—' }}</template>
        </el-table-column>
        <el-table-column label="入库类型" width="110">
          <template #default="{ row }">{{ receiptTypeLabel(row.optType) }}</template>
        </el-table-column>
        <el-table-column label="供应商" min-width="160">
          <template #default="{ row }">
            <span class="sf-muted">{{ row.merchantId ? (meta.merchantMap.get(row.merchantId)?.merchantName || '—') : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="数量 / 金额" width="145" align="right">
          <template #default="{ row }">
            <div class="amount-main">+{{ formatNumber(row.totalQuantity) }}</div>
            <div class="sf-muted cell-sub">{{ formatMoney(row.totalAmount) }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="95" align="center">
          <template #default="{ row }">
            <StatusPill :label="orderStatusLabel(row.orderStatus)" :type="orderStatusType(row.orderStatus)" />
          </template>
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

    <el-dialog v-model="dialogVisible" title="新建入库单" width="780px" destroy-on-close top="4vh">
      <div class="dialog-tip">
        <el-icon><InfoFilled /></el-icon>
        <span>提交即执行入库：库存增加、库存流水写入，单据状态直接完成。请确认仓库与明细数量。</span>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="入库单号" prop="orderNo">
            <el-input v-model="form.orderNo" maxlength="22" />
          </el-form-item>
          <el-form-item label="业务单号">
            <el-input v-model="form.bizOrderNo" maxlength="50" placeholder="采购单、生产单等" />
          </el-form-item>
          <el-form-item label="入库类型" prop="optType">
            <el-select v-model="form.optType" style="width: 100%">
              <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="入库仓库" prop="warehouseId">
            <el-select v-model="form.warehouseId" style="width: 100%">
              <el-option v-for="item in meta.warehouses" :key="item.id" :label="item.warehouseName" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="供应商">
            <el-select v-model="form.merchantId" clearable style="width: 100%" placeholder="可选">
              <el-option v-for="item in meta.supplierOptions" :key="item.id" :label="item.merchantName" :value="item.id" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="form.remark" maxlength="200" placeholder="可选" />
        </el-form-item>

        <div class="line-head">
          <span>入库明细</span>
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
            <el-select v-model="line.skuId" filterable placeholder="搜索商品或 SKU" style="width: 100%">
              <el-option v-for="sku in skuOptionsForLine(line)" :key="sku.id" :label="skuLabel(sku)" :value="sku.id" />
            </el-select>
            <el-input-number v-model="line.quantity" :min="0.01" :precision="2" :controls="false" style="width: 100%" />
            <el-input-number v-model="line.amount" :min="0" :precision="2" :controls="false" placeholder="可选" style="width: 100%" />
            <el-button link type="danger" @click="removeLine(index)"><el-icon><Delete /></el-icon></el-button>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">提交入库</el-button>
      </template>
    </el-dialog>

    <OrderDetailDrawer v-model="detailVisible" :order="detailOrder" kind="receipt" />
  </div>
</template>

<style scoped>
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
  color: #0f766e;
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
  border: 1px solid #dcebe8;
  border-radius: 8px;
  background: #f5fbfa;
  color: #5c7772;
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

@media (max-width: 760px) {
  .form-grid { grid-template-columns: 1fr; }
}
</style>
