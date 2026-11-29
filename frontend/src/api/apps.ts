import { request } from './http'

export interface AppItem {
  id: number
  name: string
  description: string
  initPrompt: string
  genType: string
  status: string
  coverUrl: string
  deployKey: string | null
  deployedAt: string | null
  createdAt: string
  updatedAt: string
}

export interface PageResult<T> {
  items: T[]
  nextCursor: string | null
}

export interface CreateAppPayload {
  name: string
  initPrompt: string
  description?: string
}

export const appApi = {
  page: (cursor?: string | null, size = 20) =>
    request<PageResult<AppItem>>({
      url: '/apps',
      method: 'get',
      params: { cursor: cursor ?? undefined, size },
    }),
  create: (payload: CreateAppPayload) =>
    request<AppItem>({ url: '/apps', method: 'post', data: payload }),
  get: (id: number) => request<AppItem>({ url: `/apps/${id}`, method: 'get' }),
  update: (id: number, payload: { name?: string; description?: string }) =>
    request<AppItem>({ url: `/apps/${id}`, method: 'patch', data: payload }),
  remove: (id: number) => request<void>({ url: `/apps/${id}`, method: 'delete' }),
}
