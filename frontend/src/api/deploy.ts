import { request } from './http'

export interface DeployItem {
  id: number
  versionId: number
  versionNo: number | null
  createdAt: string
  current: boolean
  url: string | null
}

export const deployApi = {
  create: (appId: number, versionId: number) =>
    request<DeployItem>({
      url: `/apps/${appId}/deploy`,
      method: 'post',
      data: { versionId },
    }),
  list: (appId: number) =>
    request<DeployItem[]>({ url: `/apps/${appId}/deploys`, method: 'get' }),
  offline: (appId: number) =>
    request<{ changed: boolean }>({ url: `/apps/${appId}/offline`, method: 'post' }),
}
