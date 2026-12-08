<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import PageHeader from '@/components/PageHeader.vue'
import { addWarehouse, deleteWarehouse, listWarehouses, updateWarehouse } from '@/api/wms'
import { useMetaStore } from '@/stores/meta'
import type { Warehouse } from '@/types'
import { formatDate } from '@/utils/format'

const meta = useMetaStore()
const loading = ref(false)
const rows = ref<Warehouse[]>([])
const total = ref(0)
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref<FormInstance>()
const editing = ref(false)

const query = reactive({
  pageNum: 1,
  pageSize: 10,
  warehouseName: '',
  warehouseCode: ''
})

const form = reactive({
  id: '',
  warehouseName: '',
  warehouseCode: '',
  orderNum: 1,
  remark: ''
})

const rules: FormRules = {
  warehouseName: [{ required: true, message: '请输入仓库名称', trigger: 'blur' }]
}

async function load() {
  loading.value = true
  try {
    const res = await listWarehouses(query)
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
  query.warehouseName = ''
  query.warehouseCode = ''
  query.pageNum = 1
  load()
}

function openCreate() {
  editing.value = false
  Object.assign(form, { id: '', warehouseName: '', warehouseCode: '', orderNum: (total.value + 1), remark: '' })
  dialogVisible.value = true
}

function openEdit(row: Warehouse) {
  editing.value = true
  Object.assign(form, {
    id: row.id,
    warehouseName: row.warehouseName,
    warehouseCode: row.warehouseCode || '',
    orderNum: row.orderNum ?? 1,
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
      warehouseName: form.warehouseName.trim(),
      warehouseCode: form.warehouseCode.trim() || null,
      orderNum: form.orderNum,
      remark: form.remark.trim() || null
    }
    if (editing.value) await updateWarehouse(payload)
    else await addWarehouse(payload)
    ElMessage.success(editing.value ? '仓库信息已更新' : '仓库已创建')
    dialogVisible.value = false
    await Promise.all([load(), meta.ensureWarehouses(true)])
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    saving.value = false
  }
}

async function remove(row: Warehouse) {
  try {
    await ElMessageBox.confirm(
      `删除仓库「${row.warehouseName}」后将无法恢复，确定继续吗？`,
      '删除仓库',
      { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' }
    )
    await deleteWarehouse(row.id)
    ElMessage.success('仓库已删除')
    await Promise.all([load(), meta.ensureWarehouses(true)])
  } catch {
    // 用户取消或业务校验失败
  }
}

onMounted(load)
</script>

<template>
  <div class="sf-page">
    <PageHeader
      title="仓库管理"
      subtitle="维护仓储节点与编码。仓库是库存、入库、出库及移库业务的归属维度。"
    >
      <template #actions>
        <el-button type="primary" @click="openCreate"><el-icon><Plus /></el-icon>新建仓库</el-button>
      </template>
    </PageHeader>

    <div class="sf-panel sf-filter-bar">
      <el-input v-model="query.warehouseName" placeholder="仓库名称" clearable @keyup.enter="search">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-input v-model="query.warehouseCode" placeholder="仓库编码" clearable @keyup.enter="search" />
      <el-button type="primary" @click="search">查询</el-button>
      <el-button @click="reset">重置</el-button>
      <span class="record-count">共 {{ total }} 个仓库</span>
    </div>

    <div class="sf-panel sf-table-card" v-loading="loading">
      <el-table :data="rows" row-key="id" empty-text="暂无仓库">
        <el-table-column label="仓库" min-width="230">
          <template #default="{ row }">
            <div class="warehouse-cell">
              <span class="warehouse-icon"><el-icon><OfficeBuilding /></el-icon></span>
              <div>
                <div class="sf-strong">{{ row.warehouseName }}</div>
                <div class="sf-muted cell-sub">仓储节点</div>
              </div>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="仓库编码" width="160">
          <template #default="{ row }">
            <span v-if="row.warehouseCode" class="sf-mono">{{ row.warehouseCode }}</span>
            <span v-else class="sf-muted">未设置</span>
          </template>
        </el-table-column>
        <el-table-column label="排序" prop="orderNum" width="90" align="center" />
        <el-table-column label="备注" prop="remark" min-width="180">
          <template #default="{ row }"><span class="sf-muted">{{ row.remark || '—' }}</span></template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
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

    <el-dialog v-model="dialogVisible" :title="editing ? '编辑仓库' : '新建仓库'" width="480px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="仓库名称" prop="warehouseName">
          <el-input v-model="form.warehouseName" maxlength="50" placeholder="例如：华东中心仓" />
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="仓库编码">
            <el-input v-model="form.warehouseCode" maxlength="30" placeholder="可选，例如 WH-SH-01" />
          </el-form-item>
          <el-form-item label="显示排序">
            <el-input-number v-model="form.orderNum" :min="0" :max="999" controls-position="right" />
          </el-form-item>
        </div>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="仓库用途、地址等说明" />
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
.record-count {
  margin-left: auto;
  color: var(--sf-muted);
  font-size: 12px;
}

.warehouse-cell {
  display: flex;
  align-items: center;
  gap: 11px;
}

.warehouse-icon {
  display: grid;
  width: 33px;
  height: 33px;
  flex: none;
  place-items: center;
  border-radius: 8px;
  background: #e8f7f2;
  color: #0f766e;
}

.cell-sub {
  margin-top: 3px;
  font-size: 10px;
}

.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}
</style>
