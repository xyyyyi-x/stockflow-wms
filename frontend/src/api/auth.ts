import http from './http'
import type { ApiResult, LoginInfo, UserInfo } from '@/types'

export function loginApi(username: string, password: string) {
  return http.post<any, ApiResult<LoginInfo>>('/login', { username, password })
}

export function logoutApi() {
  return http.post<any, ApiResult<void>>('/logout')
}

export function getInfoApi() {
  return http.get<any, ApiResult<UserInfo>>('/getInfo')
}
