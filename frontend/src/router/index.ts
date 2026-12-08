import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true, title: '登录' }
    },
    {
      path: '/',
      component: () => import('@/layouts/AppLayout.vue'),
      redirect: '/dashboard',
      children: [
        { path: 'dashboard', name: 'dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '业务工作台' } },
        { path: 'warehouses', name: 'warehouses', component: () => import('@/views/WarehouseView.vue'), meta: { title: '仓库管理' } },
        { path: 'items', name: 'items', component: () => import('@/views/ItemView.vue'), meta: { title: '物料与 SKU' } },
        { path: 'inventory', name: 'inventory', component: () => import('@/views/InventoryView.vue'), meta: { title: '库存查询' } },
        { path: 'receipts', name: 'receipts', component: () => import('@/views/ReceiptView.vue'), meta: { title: '入库管理' } },
        { path: 'shipments', name: 'shipments', component: () => import('@/views/ShipmentView.vue'), meta: { title: '出库管理' } },
        { path: 'movements', name: 'movements', component: () => import('@/views/MovementView.vue'), meta: { title: '移库管理' } },
        { path: 'checks', name: 'checks', component: () => import('@/views/CheckView.vue'), meta: { title: '盘库管理' } },
        { path: 'history', name: 'history', component: () => import('@/views/HistoryView.vue'), meta: { title: '库存流水' } },
        { path: 'merchants', name: 'merchants', component: () => import('@/views/MerchantView.vue'), meta: { title: '往来单位' } },
        { path: 'about', name: 'about', component: () => import('@/views/AboutView.vue'), meta: { title: '关于系统' } }
      ]
    },
    { path: '/:pathMatch(.*)*', redirect: '/dashboard' }
  ],
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async to => {
  const auth = useAuthStore()
  document.title = to.meta.title ? `${String(to.meta.title)} · StockFlow WMS` : 'StockFlow WMS'

  if (to.meta.public) {
    if (to.path === '/login' && auth.isLoggedIn) return '/dashboard'
    return true
  }

  if (!auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (!auth.user) {
    try {
      await auth.fetchUser()
    } catch {
      auth.clear()
      return { path: '/login', query: { redirect: to.fullPath } }
    }
  }
  return true
})

export default router
