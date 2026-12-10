import { request } from './http'

export interface QuotaInfo {
  balance: number
  dailyLimit: number
  dailyUsed: number
  tokensPerPoint: number
  generateReserve: number
  editReserve: number
  experienceBalance: number
}

export const quotaApi = {
  me: () => request<QuotaInfo>({ url: '/quota/me', method: 'get' }),
}
