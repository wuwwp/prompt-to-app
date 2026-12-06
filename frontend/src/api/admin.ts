import { request } from './http'

export interface MetricsTotals {
  total: number
  finished: number
  succeeded: number
  failed: number
  canceled: number
  refunds: number
  successRate: number
  avgDurationMs: number
  promptTokens: number
  completionTokens: number
  tokens: number
  cost: number
}

export interface MetricsDay extends MetricsTotals {
  date: string
}

export type MetricsSummary = MetricsTotals

export interface MetricsResponse {
  days: MetricsDay[]
  summary: MetricsSummary
  pricing: {
    inputPricePer1k: number
    outputPricePer1k: number
  }
}

export const adminApi = {
  metrics: (days = 7) =>
    request<MetricsResponse>({ url: '/admin/metrics', method: 'get', params: { days } }),
}
