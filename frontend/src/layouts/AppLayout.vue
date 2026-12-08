<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'

interface NavItem {
  label: string
  path: string
  icon: string
}

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const mobileOpen = ref(false)

const navGroups: Array<{ label: string; items: NavItem[] }> = [
  {
    label: '工作台',
    items: [{ label: '业务概览', path: '/dashboard', icon: 'Odometer' }]
  },
  {
    label: '仓储作业',
    items: [
      { label: '库存查询', path: '/inventory', icon: 'Box' },
      { label: '入库管理', path: '/receipts', icon: 'Download' },
      { label: '出库管理', path: '/shipments', icon: 'Upload' },
      { label: '移库管理', path: '/movements', icon: 'Switch' },
      { label: '盘库管理', path: '/checks', icon: 'DocumentChecked' },
      { label: '库存流水', path: '/history', icon: 'DataLine' }
    ]
  },
  {
    label: '基础资料',
    items: [
      { label: '仓库管理', path: '/warehouses', icon: 'OfficeBuilding' },
      { label: '物料与 SKU', path: '/items', icon: 'Goods' },
      { label: '往来单位', path: '/merchants', icon: 'UserFilled' }
    ]
  },
  {
    label: '系统',
    items: [{ label: '关于系统', path: '/about', icon: 'InfoFilled' }]
  }
]

const pageTitle = computed(() => String(route.meta.title || '业务工作台'))
const initial = computed(() => auth.displayName.slice(0, 1).toUpperCase())

watch(() => route.path, () => {
  mobileOpen.value = false
})

function goShipmentCreate() {
  router.push({ path: '/shipments', query: { create: '1' } })
}

async function handleCommand(command: string) {
  if (command === 'about') {
    router.push('/about')
    return
  }
  if (command === 'logout') {
    try {
      await ElMessageBox.confirm('确定退出当前账号吗？', '退出登录', {
        confirmButtonText: '退出',
        cancelButtonText: '取消',
        type: 'warning'
      })
      await auth.logout()
      router.replace('/login')
    } catch {
      // 用户取消
    }
  }
}
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar" :class="{ open: mobileOpen }">
      <div class="brand-wrap">
        <BrandMark light />
        <button class="mobile-close" type="button" aria-label="关闭导航" @click="mobileOpen = false">
          <el-icon :size="18"><Close /></el-icon>
        </button>
      </div>

      <div class="org-card">
        <div class="org-label">当前组织</div>
        <div class="org-name">仓储运营中心</div>
        <div class="org-meta"><span class="live-dot" /> 生产演示环境</div>
      </div>

      <nav class="nav">
        <div v-for="group in navGroups" :key="group.label" class="nav-group">
          <div class="nav-group-label">{{ group.label }}</div>
          <router-link
            v-for="item in group.items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            exact-active-class="active"
          >
            <el-icon :size="17"><component :is="item.icon" /></el-icon>
            <span>{{ item.label }}</span>
          </router-link>
        </div>
      </nav>

      <div class="sidebar-foot">
        <div class="engine-label">S1-CORE 一致性引擎</div>
        <div class="engine-row">
          <span class="engine-dot" />
          <span>库存预占与核销已启用</span>
        </div>
      </div>
    </aside>

    <div v-if="mobileOpen" class="sidebar-mask" @click="mobileOpen = false" />

    <section class="main">
      <header class="topbar">
        <button class="menu-button" type="button" aria-label="打开导航" @click="mobileOpen = true">
          <el-icon :size="20"><Menu /></el-icon>
        </button>
        <div class="crumb">
          <span class="crumb-root">StockFlow</span>
          <span class="crumb-sep">/</span>
          <span class="crumb-current">{{ pageTitle }}</span>
        </div>

        <div class="top-actions">
          <button class="quick-action" type="button" @click="goShipmentCreate">
            <el-icon :size="15"><Plus /></el-icon>
            <span>新建出库</span>
          </button>
          <div class="top-divider" />
          <el-dropdown trigger="click" @command="handleCommand">
            <button class="user-trigger" type="button">
              <span class="avatar">{{ initial }}</span>
              <span class="user-copy">
                <span class="user-name">{{ auth.displayName }}</span>
                <span class="user-role">{{ auth.roleName }}</span>
              </span>
              <el-icon :size="13" class="chevron"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="about">关于系统</el-dropdown-item>
                <el-dropdown-item command="logout" divided>退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </section>
  </div>
</template>

<style scoped>
.app-shell {
  display: flex;
  min-height: 100vh;
  background: var(--sf-bg);
}

.sidebar {
  position: fixed;
  z-index: 30;
  top: 0;
  bottom: 0;
  left: 0;
  display: flex;
  width: 238px;
  flex-direction: column;
  background: var(--sf-sidebar);
  color: #dbe4ef;
}

.brand-wrap {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 23px 20px 18px;
}

.mobile-close {
  display: none;
  border: 0;
  background: transparent;
  color: #93a4b8;
  cursor: pointer;
}

.org-card {
  margin: 0 14px 14px;
  padding: 12px 13px;
  border: 1px solid rgba(148, 163, 184, 0.13);
  border-radius: 9px;
  background: var(--sf-sidebar-soft);
}

.org-label {
  color: #6f8097;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1px;
}

.org-name {
  margin-top: 5px;
  color: #e2e8f0;
  font-size: 13px;
  font-weight: 600;
}

.org-meta {
  display: flex;
  align-items: center;
  margin-top: 8px;
  color: #8394a9;
  font-size: 10px;
}

.live-dot {
  width: 6px;
  height: 6px;
  margin-right: 6px;
  border-radius: 50%;
  background: #2dd4bf;
}

.nav {
  flex: 1;
  overflow-y: auto;
  padding: 3px 12px 18px;
  scrollbar-width: none;
}

.nav::-webkit-scrollbar {
  display: none;
}

.nav-group + .nav-group {
  margin-top: 18px;
}

.nav-group-label {
  padding: 0 10px 7px;
  color: #56677d;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1.2px;
}

.nav-item {
  display: flex;
  align-items: center;
  gap: 11px;
  height: 39px;
  margin-bottom: 2px;
  padding: 0 11px;
  border-radius: 7px;
  color: #9fb0c4;
  font-size: 13px;
  font-weight: 500;
  transition: background 0.15s ease, color 0.15s ease;
}

.nav-item:hover {
  background: rgba(148, 163, 184, 0.08);
  color: #e5edf7;
}

.nav-item.active {
  background: #173c3b;
  color: #5eead4;
}

.sidebar-foot {
  margin: 10px 14px 16px;
  padding: 13px 13px 12px;
  border-top: 1px solid rgba(148, 163, 184, 0.12);
}

.engine-label {
  color: #5d6e84;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 1.1px;
}

.engine-row {
  display: flex;
  align-items: center;
  margin-top: 7px;
  color: #92a3b7;
  font-size: 11px;
}

.engine-dot {
  width: 6px;
  height: 6px;
  margin-right: 6px;
  border-radius: 50%;
  background: #2dd4bf;
  box-shadow: 0 0 0 3px rgba(45, 212, 191, 0.1);
}

.main {
  width: calc(100% - 238px);
  min-height: 100vh;
  margin-left: 238px;
}

.topbar {
  position: sticky;
  z-index: 20;
  top: 0;
  display: flex;
  height: 66px;
  align-items: center;
  gap: 18px;
  padding: 0 26px;
  border-bottom: 1px solid var(--sf-border);
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(10px);
}

.menu-button {
  display: none;
  border: 0;
  background: transparent;
  color: var(--sf-ink);
  cursor: pointer;
}

.crumb {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
  font-size: 12px;
}

.crumb-root {
  color: var(--sf-muted);
  font-weight: 600;
}

.crumb-sep {
  color: #c4ccd6;
}

.crumb-current {
  overflow: hidden;
  color: var(--sf-ink);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.top-actions {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-left: auto;
}

.quick-action {
  display: inline-flex;
  height: 32px;
  align-items: center;
  gap: 6px;
  padding: 0 11px;
  border: 1px solid #cfe8e4;
  border-radius: 7px;
  background: #f2fbf9;
  color: #0f766e;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.quick-action:hover {
  background: #e6f5f3;
}

.top-divider {
  width: 1px;
  height: 22px;
  background: var(--sf-border);
}

.user-trigger {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.avatar {
  display: grid;
  width: 32px;
  height: 32px;
  place-items: center;
  border-radius: 9px;
  background: #0f172a;
  color: #5eead4;
  font-size: 13px;
  font-weight: 700;
}

.user-copy {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  line-height: 1.25;
}

.user-name {
  color: var(--sf-ink);
  font-size: 12px;
  font-weight: 600;
}

.user-role {
  margin-top: 2px;
  color: var(--sf-muted);
  font-size: 10px;
}

.chevron {
  color: #94a3b8;
}

.content {
  min-height: calc(100vh - 66px);
}

.sidebar-mask {
  display: none;
}

@media (max-width: 980px) {
  .sidebar {
    transform: translateX(-100%);
    transition: transform 0.2s ease;
  }
  .sidebar.open {
    transform: translateX(0);
  }
  .mobile-close {
    display: block;
  }
  .main {
    width: 100%;
    margin-left: 0;
  }
  .menu-button {
    display: block;
  }
  .sidebar-mask {
    position: fixed;
    z-index: 25;
    inset: 0;
    display: block;
    background: rgba(15, 23, 42, 0.4);
  }
  .topbar {
    padding: 0 16px;
  }
  .quick-action span,
  .user-copy,
  .top-divider {
    display: none;
  }
}
</style>
