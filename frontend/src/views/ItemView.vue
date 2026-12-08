<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import { addItem, deleteItem, getItem, listAllSkus, listItems, updateItem } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { Item, Sku } from '@/types'
import { formatDate, formatMoney } from '@/utils/format'

interface SkuFormRow {
  id?: string
  skuName: string
  skuCode: string
  costPrice: number | undefined
  sellingPrice: number | undefined
}

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<Item[]>([])
const total = ref(0)
const skuTotal = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const editing = ref(false)
const formRef = ref<FormInstance>()
const allSkuRows = ref<Sku[]>([])

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  itemName: '',
  itemCode: '',
  itemCategory: ''
})

const form = reactive({
  id: '',
  itemName: '',
  itemCode: '',
  itemCategory: '',
  unit: '件',
  itemBrand: '' as string,
  remark: '',
  skus: [] as SkuFormRow[]
})

const rules: FormRules = {
  itemName: [{ required: true, message: '请输入物料名称', trigger: 'blur' }],
  itemCategory: [{ required: true, message: '请选择物料分类', trigger: 'change' }]
}

const skusByItem = computed(() => {
  const map = new Map<string, Sku[]>()
  for (const sku of allSkuRows.value) {
    const list = map.get(sku.itemId) || []
    list.push(sku)
    map.set(sku.itemId, list)
  }
  return map
})

const categoryOptions = computed(() => meta.categories.map(category => ({
  value: category.id,
  label: category.categoryName
})))

const skuCountLabel = computed(() => `${skuTotal.value} 个 SKU`)

async function load() {
  loading.value = true
  try {
    const [itemRes, skuRes] = await Promise.all([
      listItems(query),
      listAllSkus()
    ])
    rows.value = itemRes.rows
    total.value = itemRes.total
    allSkuRows.value = skuRes.data || []
    skuTotal.value = allSkuRows.value.length
  } finally {
    loading.value = false
  }
}

function search() {
  query.pageNum = 1
  load()
}

function reset() {
  query.itemName = ''
  query.itemCode = ''
  query.itemCategory = ''
  query.pageNum = 1
  load()
}

function skuListFor(itemId: string) {
  return skusByItem.value.get(itemId) || []
}

function openCreate() {
  editing.value = false
  Object.assign(form, {
    id: '',
    itemName: '',
    itemCode: '',
    itemCategory: meta.categories[0]?.id || '',
    unit: '件',
    itemBrand: '',
    remark: '',
    skus: [{ skuName: '', skuCode: '', costPrice: undefined, sellingPrice: undefined }]
  })
  dialogVisible.value = true
}

async function openEdit(row: Item) {
  editing.value = true
  const detail = await getItem(row.id)
  const skuRows = (await listAllSkus()).data.filter(sku => sku.itemId === row.id)
  Object.assign(form, {
    id: row.id,
    itemName: detail.data.itemName,
    itemCode: detail.data.itemCode || '',
    itemCategory: detail.data.itemCategory,
    unit: detail.data.unit || '件',
    itemBrand: detail.data.itemBrand || '',
    remark: detail.data.remark || '',
    skus: skuRows.map(sku => ({
      id: sku.id,
      skuName: sku.skuName,
      skuCode: sku.skuCode || '',
      costPrice: sku.costPrice === null || sku.costPrice === undefined ? undefined : Number(sku.costPrice),
      sellingPrice: sku.sellingPrice === null || sku.sellingPrice === undefined ? undefined : Number(sku.sellingPrice)
    }))
  })
  dialogVisible.value = true
}

function addSkuRow() {
  form.skus.push({ skuName: '', skuCode: '', costPrice: undefined, sellingPrice: undefined })
}

function removeSkuRow(index: number) {
  if (form.skus.length <= 1) {
    ElMessage.warning('至少保留一个 SKU')
    return
  }
  form.skus.splice(index, 1)
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  if (!form.skus.length) {
    ElMessage.warning('请至少添加一个 SKU')
    return
  }
  if (form.skus.some(sku => !sku.skuName.trim())) {
    ElMessage.warning('请填写每个 SKU 的规格名称')
    return
  }
  if (new Set(form.skus.map(sku => sku.skuName.trim())).size !== form.skus.length) {
    ElMessage.warning('同一物料下的 SKU 名称不能重复')
    return
  }

  saving.value = true
  try {
    const payload = {
      id: editing.value ? form.id : undefined,
      itemName: form.itemName.trim(),
      itemCode: form.itemCode.trim() || null,
      itemCategory: form.itemCategory,
      unit: form.unit.trim() || null,
      itemBrand: form.itemBrand || null,
      remark: form.remark.trim() || null,
      sku: form.skus.map(sku => ({
        id: sku.id,
        itemId: form.id || undefined,
        skuName: sku.skuName.trim(),
        skuCode: sku.skuCode.trim() || null,
        costPrice: sku.costPrice ?? null,
        sellingPrice: sku.sellingPrice ?? null
      }))
    }
    if (editing.value) await updateItem(payload)
    else await addItem(payload)
    ElMessage.success(editing.value ? '物料已更新' : '物料已创建')
    dialogVisible.value = false
    await Promise.all([load(), meta.ensureItems(true), meta.ensureSkus(true)])
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function remove(row: Item) {
  try {
    await ElMessageBox.confirm(
      `删除物料「${row.itemName}」会同时删除其 SKU。存在库存或单据引用时后端会拒绝。确定继续吗？`,
      '删除物料',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }
    )
    await deleteItem(row.id)
    ElMessage.success('物料已删除')
    await Promise.all([load(), meta.ensureItems(true), meta.ensureSkus(true)])
  } catch {
    // 用户取消或业务校验失败
  }
}

onMounted(async () => {
  await Promise.all([meta.ensureCategories(), meta.ensureBrands()])
  await load()
})
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="物料与 SKU"
      subtitle="维护商品主数据与规格。SKU 是库存、预占与流水的实际业务对象。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建物料</el-button>
      </template>
    </PageHeader>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.itemName" placeholder="物料名称" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.itemCode" placeholder="物料编号" clearable @keyup.enter="search" />
      <el-select v-model="query.itemCategory" placeholder="物料分类" clearable>
        <el-option v-for="item in categoryOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <div class="summary-chips">
        <span><b>{{ total }}</b> 种物料</span>
        <span><b>{{ skuCountLabel }}</b></span>
      </div>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无物料">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="sku-expand">
              <div class="expand-head">
                <span>规格明细</span>
                <span class="sf-muted">{{ skuListFor(row.id).length }} 个 SKU</span>
              </div>
              <el-table :data="skuListFor(row.id)" size="small" empty-text="暂无 SKU">
                <el-table-column label="规格名称" prop="skuName" min-width="160" />
                <el-table-column label="规格编号" width="150">
                  <template #default="{ row: sku }"><span class="sf-mono">{{ sku.skuCode || '—' }}</span></template>
                </el-table-column>
                <el-table-column label="成本价" width="130" align="right">
                  <template #default="{ row: sku }">{{ formatMoney(sku.costPrice) }}</template>
                </el-table-column>
                <el-table-column label="销售价" width="130" align="right">
                  <template #default="{ row: sku }">{{ formatMoney(sku.sellingPrice) }}</template>
                </el-table-column>
              </el-table>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="物料信息" min-width="230">
          <template #default="{ row }">
            <div class="item-cell">
              <span class="item-avatar">{{ row.itemName.slice(0, 1) }}</span>
              <div>
                <div class="sf-strong">{{ row.itemName }}</div>
                <div class="sf-muted cell-sub">{{ row.itemCode || '未设置物料编号' }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="分类" width="130">
          <template #default="{ row }">
            <span class="category-tag">{{ meta.categoryMap.get(row.itemCategory)?.categoryName || '未分类' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="品牌" width="120">
          <template #default="{ row }">
            <span class="sf-muted">{{ row.itemBrand ? (meta.brandMap.get(row.itemBrand)?.brandName || '—') : '—' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="单位" width="80" align="center">
          <template #default="{ row }">{{ row.unit || '—' }}</template>
        </el-table-column>
        <el-table-column label="SKU" width="90" align="center">
          <template #default="{ row }">
            <span class="sku-count">{{ skuListFor(row.id).length }}</span>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }"><span class="sf-muted">{{ formatDate(row.createTime) }}</span></template>
        </el-table-column>
        <el-table-column label="操作" width="130" align="right">
          <template #default="{ row }">
            <div class="sf-table-actions">
              <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
              <el-button link type="danger" @click="remove(row)">删除</el-button>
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

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑物料' : '新建物料'" width="720px" destroy-on-close top="5vh">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="物料名称" prop="itemName">
            <el-input v-model="form.itemName" maxlength="60" placeholder="例如：工业级扫码枪" />
          </el-form-item>
          <el-form-item label="物料编号">
            <el-input v-model="form.itemCode" maxlength="40" placeholder="可选，例如 MAT-001" />
          </el-form-item>
          <el-form-item label="物料分类" prop="itemCategory">
            <el-select v-model="form.itemCategory" placeholder="请选择分类" style="width: 100%">
              <el-option v-for="item in categoryOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="品牌">
            <el-select v-model="form.itemBrand" placeholder="可选" clearable style="width: 100%">
              <el-option v-for="brand in meta.brands" :key="brand.id" :label="brand.brandName" :value="brand.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="计量单位">
            <el-input v-model="form.unit" maxlength="10" placeholder="件" />
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit placeholder="物料说明" />
        </el-form-item>

        <div class="sku-editor-head">
          <div>
            <span class="editor-title">SKU 规格</span>
            <span class="sf-muted editor-note">至少一个规格；名称在同一物料下不可重复</span>
          </div>
          <el-button size="small" @click="addSkuRow"><el-icon><Plus /></el-icon>添加规格</el-button>
        </div>

        <div class="sku-editor">
          <div class="sku-row sku-row-head">
            <span>规格名称 *</span>
            <span>规格编号</span>
            <span>成本价</span>
            <span>销售价</span>
            <span />
          </div>
          <div v-for="(sku, index) in form.skus" :key="index" class="sku-row">
            <el-input v-model="sku.skuName" maxlength="40" placeholder="例如：标准版" />
            <el-input v-model="sku.skuCode" maxlength="40" placeholder="可选" />
            <el-input-number v-model="sku.costPrice" :min="0" :precision="2" :controls="false" placeholder="0.00" />
            <el-input-number v-model="sku.sellingPrice" :min="0" :precision="2" :controls="false" placeholder="0.00" />
            <el-button link type="danger" @click="removeSkuRow(index)"><el-icon><Delete /></el-icon></el-button>
          </div>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存物料</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.summary-chips {
  display: flex;
  gap: 15px;
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.summary-chips b {
  color: var(--sf-ink);
  font-weight: 700;
}

.item-cell {
  display: flex;
  align-items: center;
  gap: 11px;
}

.item-avatar {
  display: grid;
  width: 33px;
  height: 33px;
  flex: none;
  place-items: center;
  border-radius: 8px;
  background: #eef3f8;
  color: #35506c;
  font-size: 12px;
  font-weight: 700;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.category-tag {
  display: inline-block;
  padding: 3px 8px;
  border-radius: 5px;
  background: #f2f6f9;
  color: #52677f;
  font-size: 11px;
}

.sku-count {
  display: inline-grid;
  min-width: 24px;
  height: 22px;
  place-items: center;
  border-radius: 6px;
  background: #e8f7f2;
  color: #0f766e;
  font-size: 11px;
  font-weight: 700;
}

.sku-expand {
  padding: 8px 48px 18px;
  background: #fafcfd;
}

.expand-head {
  display: flex;
  justify-content: space-between;
  padding: 8px 0 10px;
  color: var(--sf-ink);
  font-size: 12px;
  font-weight: 600;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.sku-editor-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 6px 0 10px;
  padding-top: 14px;
  border-top: 1px solid var(--sf-border);
}

.editor-title {
  color: var(--sf-ink);
  font-size: 13px;
  font-weight: 700;
}

.editor-note {
  margin-left: 8px;
  font-size: 10px;
}

.sku-editor {
  overflow: hidden;
  border: 1px solid var(--sf-border);
  border-radius: 9px;
}

.sku-row {
  display: grid;
  grid-template-columns: 1.3fr 1fr 0.8fr 0.8fr 30px;
  gap: 9px;
  align-items: center;
  padding: 8px 10px;
  border-bottom: 1px solid #f0f3f6;
}

.sku-row:last-child {
  border-bottom: 0;
}

.sku-row-head {
  padding-top: 9px;
  padding-bottom: 9px;
  background: #f8fafb;
  color: var(--sf-muted);
  font-size: 10px;
  font-weight: 600;
}

:deep(.sku-row .el-input-number) {
  width: 100%;
}
</style>
