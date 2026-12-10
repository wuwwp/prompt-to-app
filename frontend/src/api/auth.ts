import { request } from './http'

export interface User {
  id: number
  account: string
  nickname: string
  avatarUrl: string
  role: 'user' | 'admin'
}

export interface LoginPayload {
  account: string
  password: string
}

export interface RegisterPayload {
  email: string
  verificationCode: string
  nickname?: string
}

export interface VerificationCodePayload {
  email: string
}

export const authApi = {
  login: (payload: LoginPayload) =>
    request<User>({ url: '/auth/login', method: 'post', data: payload }),
  register: (payload: RegisterPayload) =>
    request<User>({ url: '/auth/register', method: 'post', data: payload }),
  sendVerificationCode: (payload: VerificationCodePayload) =>
    request<void>({ url: '/auth/verification-code', method: 'post', data: payload }),
  logout: () => request<void>({ url: '/auth/logout', method: 'post' }),
  me: () => request<User>({ url: '/auth/me', method: 'get' }),
}
