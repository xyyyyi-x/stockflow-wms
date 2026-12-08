import axios, { type AxiosError } from 'axios'
import { ElMessage, ElMessageBox } from 'element-plus'

export const TOKEN_KEY = 'stockflow_token'

export class ApiError extends Error {
  code: number
  detailMessage?: string

  constructor(code: number, message: string, detailMessage?: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
    this.detailMessage = detailMessage
  }
}

const http = axios.create({
  baseURL: '/api',
  timeout: 20000
})

http.interceptors.request.use(config => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

let redirecting = false

function redirectToLogin() {
  if (redirecting) return
  redirecting = true
  localStorage.removeItem(TOKEN_KEY)
  const redirect = encodeURIComponent(window.location.pathname + window.location.search)
  window.location.href = `/login?redirect=${redirect}`
}

http.interceptors.response.use(
  response => {
    const payload = response.data
    const code = Number(payload?.code ?? 200)
    const message = payload?.msg || '请求失败'
    const detail = payload?.detailMessage || undefined

    if (code === 401) {
      ElMessage.warning('登录状态已过期，请重新登录')
      redirectToLogin()
      return Promise.reject(new ApiError(code, message, detail))
    }
    if (code === 409) {
      ElMessageBox.alert(detail || message, '业务校验未通过', {
        confirmButtonText: '我知道了',
        type: 'warning'
      }).catch(() => undefined)
      return Promise.reject(new ApiError(code, message, detail))
    }
    if (code !== 200) {
      ElMessage.error(detail || message)
      return Promise.reject(new ApiError(code, message, detail))
    }
    return payload
  },
  (error: AxiosError<{ msg?: string; detailMessage?: string }>) => {
    const status = error.response?.status
    if (status === 401) {
      ElMessage.warning('登录状态已过期，请重新登录')
      redirectToLogin()
    } else if (status === 403) {
      ElMessage.error('当前账号没有该操作权限')
    } else {
      const message = error.response?.data?.detailMessage
        || error.response?.data?.msg
        || (error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '网络连接异常，请检查后端服务')
      ElMessage.error(message)
    }
    return Promise.reject(error)
  }
)

export default http
