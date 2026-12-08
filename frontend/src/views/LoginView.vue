<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { FormInstance, FormRules } from 'element-plus'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()

const formRef = ref<FormInstance>()
const loading = ref(false)
const form = reactive({
  username: 'admin',
  password: 'admin123'
})

const rules: FormRules = {
  username: [{ required: true, message: '请输入登录账号', trigger: 'blur' }],
  password: [{ required: true, message: '请输入登录密码', trigger: 'blur' }]
}

async function submit() {
  if (!formRef.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await auth.login(form.username.trim(), form.password)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/dashboard'
    router.replace(redirect)
  } catch {
    // 错误提示已由请求拦截器统一处理
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <section class="brand-panel">
      <div class="grid-layer" />
      <div class="brand-panel-inner">
        <BrandMark light />
        <div class="brand-message">
          <div class="eyebrow">INVENTORY, IN CONTROL</div>
          <h1>让每一件库存<br />都有确定的去向。</h1>
          <p>
            StockFlow WMS 面向中小企业，将入库、出库、移库、盘库与库存预占放在同一条可追溯的业务链路上。
          </p>
        </div>

        <div class="principles">
          <div class="principle">
            <span class="principle-index">01</span>
            <div>
              <strong>实时预占</strong>
              <p>出库单创建即锁定可用库存，避免超卖与重复承诺。</p>
            </div>
          </div>
          <div class="principle">
            <span class="principle-index">02</span>
            <div>
              <strong>原子核销</strong>
              <p>确认出库同步扣减现存与预占，取消出库完整释放。</p>
            </div>
          </div>
          <div class="principle">
            <span class="principle-index">03</span>
            <div>
              <strong>全程可追溯</strong>
              <p>每一笔库存变化沉淀流水，预占余额可聚合对账。</p>
            </div>
          </div>
        </div>

        <div class="brand-foot">
          <span>StockFlow WMS</span>
          <span>库存协同 · 出库一致性</span>
        </div>
      </div>
    </section>

    <section class="form-panel">
      <div class="form-shell">
        <div class="form-heading">
          <div class="form-kicker">WELCOME BACK</div>
          <h2>登录智仓工作台</h2>
          <p>使用仓储运营账号进入系统。</p>
        </div>

        <el-form ref="formRef" :model="form" :rules="rules" label-position="top" size="large" @keyup.enter="submit">
          <el-form-item label="登录账号" prop="username">
            <el-input v-model="form.username" placeholder="请输入账号" autocomplete="username">
              <template #prefix><el-icon><User /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-form-item label="登录密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="请输入密码" autocomplete="current-password">
              <template #prefix><el-icon><Lock /></el-icon></template>
            </el-input>
          </el-form-item>
          <el-button class="login-button" type="primary" :loading="loading" @click="submit">
            {{ loading ? '正在验证身份…' : '进入系统' }}
          </el-button>
        </el-form>

        <div class="demo-note">
          <el-icon :size="15"><InfoFilled /></el-icon>
          <span>本地演示账号：<b>admin</b> / <b>admin123</b></span>
        </div>

        <div class="form-foot">
          <span>v1.0.0</span>
          <span>本地部署 · 数据来自真实后端</span>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.login-page {
  display: grid;
  min-height: 100vh;
  grid-template-columns: minmax(460px, 1.08fr) minmax(440px, 0.92fr);
  background: #f7f9fa;
}

.brand-panel {
  position: relative;
  overflow: hidden;
  background: #0b1523;
  color: #e7eef7;
}

.grid-layer {
  position: absolute;
  inset: 0;
  opacity: 0.32;
  background-image:
    linear-gradient(rgba(148, 163, 184, 0.1) 1px, transparent 1px),
    linear-gradient(90deg, rgba(148, 163, 184, 0.1) 1px, transparent 1px);
  background-size: 46px 46px;
  mask-image: linear-gradient(to bottom, black 0%, transparent 88%);
}

.brand-panel::after {
  position: absolute;
  right: -120px;
  bottom: -180px;
  width: 520px;
  height: 520px;
  border: 1px solid rgba(45, 212, 191, 0.16);
  border-radius: 50%;
  content: "";
  box-shadow: 0 0 0 80px rgba(45, 212, 191, 0.025), 0 0 0 160px rgba(45, 212, 191, 0.018);
}

.brand-panel-inner {
  position: relative;
  z-index: 1;
  display: flex;
  width: min(600px, 100%);
  min-height: 100vh;
  flex-direction: column;
  padding: 42px 54px 32px;
}

.brand-message {
  margin-top: auto;
  padding-top: 52px;
}

.eyebrow {
  color: #2dd4bf;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 2.4px;
}

.brand-message h1 {
  margin-top: 17px;
  font-size: clamp(34px, 3.5vw, 49px);
  font-weight: 700;
  letter-spacing: -1.8px;
  line-height: 1.22;
}

.brand-message p {
  max-width: 470px;
  margin-top: 18px;
  color: #8fa1b7;
  font-size: 14px;
  line-height: 1.85;
}

.principles {
  display: grid;
  gap: 17px;
  margin-top: 40px;
  max-width: 500px;
}

.principle {
  display: grid;
  grid-template-columns: 31px 1fr;
  gap: 12px;
  padding-top: 16px;
  border-top: 1px solid rgba(148, 163, 184, 0.14);
}

.principle-index {
  color: #2dd4bf;
  font-family: Consolas, monospace;
  font-size: 11px;
  font-weight: 700;
}

.principle strong {
  color: #dbe7f3;
  font-size: 13px;
  font-weight: 600;
}

.principle p {
  margin-top: 5px;
  color: #7e90a6;
  font-size: 12px;
  line-height: 1.65;
}

.brand-foot {
  display: flex;
  justify-content: space-between;
  margin-top: auto;
  padding-top: 34px;
  color: #5f7188;
  font-size: 10px;
  letter-spacing: 0.4px;
}

.form-panel {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 28px;
  background: #f7f9fa;
}

.form-shell {
  width: min(380px, 100%);
}

.form-heading {
  margin-bottom: 30px;
}

.form-kicker {
  color: var(--sf-accent-dark);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 2.2px;
}

.form-heading h2 {
  margin-top: 10px;
  color: var(--sf-ink);
  font-size: 27px;
  font-weight: 700;
  letter-spacing: -0.7px;
}

.form-heading p {
  margin-top: 9px;
  color: var(--sf-muted);
  font-size: 13px;
}

.login-button {
  width: 100%;
  height: 44px;
  margin-top: 4px;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.demo-note {
  display: flex;
  align-items: center;
  gap: 7px;
  margin-top: 18px;
  padding: 11px 13px;
  border: 1px solid #e2eeec;
  border-radius: 8px;
  background: #f5fbfa;
  color: #60756f;
  font-size: 12px;
}

.demo-note b {
  color: #0f766e;
  font-family: Consolas, monospace;
}

.form-foot {
  display: flex;
  justify-content: space-between;
  margin-top: 34px;
  padding-top: 17px;
  border-top: 1px solid var(--sf-border);
  color: #9aa6b3;
  font-size: 10px;
}

:deep(.el-form-item__label) {
  padding-bottom: 7px;
  color: #475569;
  font-size: 12px;
  font-weight: 600;
}

:deep(.el-input__wrapper) {
  height: 43px;
  background: #fff;
}

@media (max-width: 920px) {
  .login-page {
    grid-template-columns: 1fr;
  }
  .brand-panel {
    display: none;
  }
  .form-panel {
    min-height: 100vh;
  }
}
</style>
