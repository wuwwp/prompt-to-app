import { request } from './http'
import type { PageResult } from './apps'

export interface ChatMessageItem {
  id: number
  role: 'user' | 'assistant' | 'system'
  content: string
  taskId: number | null
  createdAt: string
}

export interface TaskItem {
  id: number
  appId: number
  type: string
  status: string
  progress: number
  model: string
  errorMessage: string
  startedAt: string | null
  finishedAt: string | null
  createdAt: string
}

export interface FileItem {
  path: string
  bytes: number
  updatedAt: string
}

export interface VersionItem {
  id: number
  versionNo: number
  source: string
  taskId: number | null
  fileCount: number
  sizeBytes: number
  createdAt: string
}

export interface PreviewInfo {
  versionId: number
  versionNo: number
  fileCount: number
  previewUrl: string
}

export interface PlanFile {
  path: string
  role: string
}

export interface TaskDone {
  taskId: number
  versionId: number
  versionNo: number
  previewUrl: string
  fileCount: number
  promptTokens: number
  completionTokens: number
}

function idempotencyKey() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

export const chatApi = {
  page: (appId: number, cursor?: string | null, size = 20) =>
    request<PageResult<ChatMessageItem>>({
      url: `/apps/${appId}/messages`,
      method: 'get',
      params: { cursor: cursor ?? undefined, size },
    }),
}

export const taskApi = {
  create: (appId: number, payload: { type?: string; instruction?: string }) =>
    request<TaskItem>({
      url: `/apps/${appId}/tasks`,
      method: 'post',
      data: payload,
      headers: { 'Idempotency-Key': idempotencyKey() },
    }),
  get: (taskId: number) => request<TaskItem>({ url: `/tasks/${taskId}`, method: 'get' }),
  cancel: (taskId: number) =>
    request<TaskItem>({ url: `/tasks/${taskId}/cancel`, method: 'post' }),
}

export const fileApi = {
  list: (appId: number) => request<FileItem[]>({ url: `/apps/${appId}/files`, method: 'get' }),
}

export const versionApi = {
  list: (appId: number) => request<VersionItem[]>({ url: `/apps/${appId}/versions`, method: 'get' }),
  preview: (appId: number) => request<PreviewInfo>({ url: `/apps/${appId}/preview`, method: 'get' }),
}
