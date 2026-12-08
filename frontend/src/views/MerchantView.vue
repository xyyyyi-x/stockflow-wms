<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import { addMerchant, deleteMerchant, listMerchants, updateMerchant } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { Merchant } from '@/types'
import { formatDate } from '@/utils/format'
import { merchantTypeLabel } from '@/utils/labels'

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<Merchant[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const editing = ref(false)
const formRef = ref<FormInstance>()

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  merchantName: '',
  merchantCode: '',
  merchantType: undefined as number | undefined
})

const form = reactive({
  id: '',
  merchantCode: '',
  merchantName: '',
  merchantType: 1,
  merchantLevel: '',
  contactPerson: '',
  mobile: '',
  tel: '',
  email: '',
  address: '',
  remark: ''
})

const rules: FormRules = {
  merchantCode: [{ required: true, message: '请输入往来单位编号', trigger: 'blur' }],
  merchantName: [{ required: true, message: '请输入往来单位名称', trigger: 'blur' }],
  merchantType: [{ required: true, message: '请选择企业类型', trigger: 'change' }]
}

const typeOptions = [
  { value: 1, label: '客户' },
  { value: 2, label: '供应商' },
  { value: 3, label: '客户 / 供应商' }
]

async function load() {
  loading.value = true
  try {
    const res = await listMerchants(query)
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
  Object.assign(query, { pageNum: 1, merchantName: '', merchantCode: '', merchantType: undefined })
  load()
}

function openCreate() {
  editing.value = false
  Object.assign(form, {
    id: '', merchantCode: '', merchantName: '', merchantType: 1, merchantLevel: '',
    contactPerson: '', mobile: '', tel: '', email: '', address: '', remark: ''
  })
  dialogVisible.value = true
}

function openEdit(row: Merchant) {
  editing.value = true
  Object.assign(form, {
    id: row.id,
    merchantCode: row.merchantCode,
    merchantName: row.merchantName,
    merchantType: row.merchantType,
    merchantLevel: row.merchantLevel || '',
    contactPerson: row.contactPerson || '',
    mobile: row.mobile || '',
    tel: row.tel || '',
    email: row.email || '',
    address: row.address || '',
    remark: row.remark || ''
  })
  dialogVisible.value = true
}

async function save() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  saving.value = true
  try {
    const payload = {
      id: editing.value ? form.id : undefined,
      merchantCode: form.merchantCode.trim(),
      merchantName: form.merchantName.trim(),
      merchantType: form.merchantType,
      merchantLevel: form.merchantLevel.trim() || null,
      contactPerson: form.contactPerson.trim() || null,
      mobile: form.mobile.trim() || null,
      tel: form.tel.trim() || null,
      email: form.email.trim() || null,
      address: form.address.trim() || null,
      remark: form.remark.trim() || null
    }
    if (editing.value) await updateMerchant(payload)
    else await addMerchant(payload)
    ElMessage.success(editing.value ? '往来单位已更新' : '往来单位已创建')
    dialogVisible.value = false
    await Promise.all([load(), meta.ensureMerchants(true)])
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function remove(row: Merchant) {
  try {
    await ElMessageBox.confirm(
      `确定删除往来单位「${row.merchantName}」吗？已被业务单据引用时后端会拒绝。`,
      '删除往来单位',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }
    )
    await deleteMerchant(row.id)
    ElMessage.success('往来单位已删除')
    await Promise.all([load(), meta.ensureMerchants(true)])
  } catch {
    // 用户取消或业务校验失败
  }
}

onMounted(load)
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="往来单位"
      subtitle="统一维护客户与供应商主数据。入库单可关联供应商，出库单可关联客户。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建往来单位</el-button>
      </template>
    </PageHeader>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.merchantName" placeholder="单位名称" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.merchantCode" placeholder="单位编号" clearable @keyup.enter="search" />
      <el-select v-model="query.merchantType" placeholder="企业类型" clearable @change="search">
        <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
      </el-select>
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="result-count">共 {{ total }} 个往来单位</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无往来单位">
        <el-table-column label="单位信息" min-width="230">
          <template #default="{ row }">
            <div class="merchant-cell">
              <span class="merchant-avatar" :class="{ supplier: row.merchantType === 2 }">{{ row.merchantName.slice(0, 1) }}</span>
              <div>
                <div class="sf-strong">{{ row.merchantName }}</div>
                <div class="sf-muted cell-sub sf-mono">{{ row.merchantCode }}</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="企业类型" width="135">
          <template #default="{ row }">
            <span class="type-badge" :class="{ customer: row.merchantType === 1, supplier: row.merchantType === 2, both: row.merchantType === 3 }">
              {{ merchantTypeLabel(row.merchantType) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="联系人" width="110">
          <template #default="{ row }"><span class="sf-muted">{{ row.contactPerson || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="联系电话" width="135">
          <template #default="{ row }"><span class="sf-muted">{{ row.mobile || row.tel || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="级别" width="90">
          <template #default="{ row }"><span class="sf-muted">{{ row.merchantLevel || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="备注" min-width="150">
          <template #default="{ row }"><span class="sf-muted">{{ row.remark || '—' }}</span></template>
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

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑往来单位' : '新建往来单位'" width="620px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <div class="form-grid">
          <el-form-item label="单位编号" prop="merchantCode">
            <el-input v-model="form.merchantCode" maxlength="40" placeholder="例如 CUS-001" />
          </el-form-item>
          <el-form-item label="单位名称" prop="merchantName">
            <el-input v-model="form.merchantName" maxlength="80" placeholder="企业或组织名称" />
          </el-form-item>
          <el-form-item label="企业类型" prop="merchantType">
            <el-select v-model="form.merchantType" style="width: 100%">
              <el-option v-for="item in typeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="级别">
            <el-input v-model="form.merchantLevel" maxlength="20" placeholder="可选" />
          </el-form-item>
          <el-form-item label="联系人">
            <el-input v-model="form.contactPerson" maxlength="30" placeholder="可选" />
          </el-form-item>
          <el-form-item label="手机">
            <el-input v-model="form.mobile" maxlength="20" placeholder="可选" />
          </el-form-item>
          <el-form-item label="座机">
            <el-input v-model="form.tel" maxlength="20" placeholder="可选" />
          </el-form-item>
          <el-form-item label="邮箱">
            <el-input v-model="form.email" maxlength="60" placeholder="可选" />
          </el-form-item>
        </div>
        <el-form-item label="地址">
          <el-input v-model="form.address" maxlength="120" placeholder="可选" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" placeholder="可选" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.result-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 11px;
}

.merchant-cell {
  display: flex;
  align-items: center;
  gap: 11px;
}

.merchant-avatar {
  display: grid;
  width: 33px;
  height: 33px;
  flex: none;
  place-items: center;
  border-radius: 8px;
  background: #eaf0ff;
  color: #3556b8;
  font-size: 12px;
  font-weight: 700;
}

.merchant-avatar.supplier {
  background: #e8f7f2;
  color: #0f766e;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.type-badge {
  display: inline-block;
  padding: 3px 8px;
  border-radius: 5px;
  font-size: 10px;
  font-weight: 600;
}

.type-badge.customer { background: #eaf0ff; color: #3556b8; }
.type-badge.supplier { background: #e8f7f2; color: #0f766e; }
.type-badge.both { background: #f2edff; color: #6d48b8; }

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

@media (max-width: 680px) {
  .form-grid { grid-template-columns: 1fr; }
}
</style>
