import { request } from './http'

export interface DeployItem {
  id: number
  versionId: number
  versionNo: number | null
  deployKey: string
  url: string
  createdAt: string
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
}

/** 浏览器直接下载，Cookie 会随请求带上。 */
export function downloadUrl(versionId: number) {
  return `/api/versions/${versionId}/download`
}
