import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getInfoApi, loginApi, logoutApi } from '@/api/auth'
import { TOKEN_KEY } from '@/api/http'
import type { UserProfile } from '@/types'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref<UserProfile | null>(null)
  const roles = ref<string[]>([])
  const permissions = ref<string[]>([])
  const loadingUser = ref(false)

  const isLoggedIn = computed(() => Boolean(token.value))
  const displayName = computed(() => user.value?.userName || '管理员')
  const roleName = computed(() => user.value?.roles?.[0]?.roleName || (permissions.value.includes('*:*:*') ? '超级管理员' : '业务用户'))
  const isAdmin = computed(() => permissions.value.includes('*:*:*') || roles.value.includes('admin'))

  async function login(username: string, password: string) {
    const res = await loginApi(username, password)
    token.value = res.data.token
    localStorage.setItem(TOKEN_KEY, token.value)
    await fetchUser()
  }

  async function fetchUser() {
    if (!token.value) return
    loadingUser.value = true
    try {
      const res = await getInfoApi()
      user.value = res.data.user
      roles.value = res.data.roles || []
      permissions.value = res.data.permissions || []
    } finally {
      loadingUser.value = false
    }
  }

  async function logout() {
    try {
      if (token.value) await logoutApi()
    } finally {
      clear()
    }
  }

  function clear() {
    token.value = ''
    user.value = null
    roles.value = []
    permissions.value = []
    localStorage.removeItem(TOKEN_KEY)
  }

  function hasPermission(permission: string) {
    return permissions.value.includes('*:*:*') || permissions.value.includes(permission)
  }

  return {
    token,
    user,
    roles,
    permissions,
    loadingUser,
    isLoggedIn,
    displayName,
    roleName,
    isAdmin,
    login,
    fetchUser,
    logout,
    clear,
    hasPermission
  }
})
