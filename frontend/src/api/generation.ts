import { API_BASE, request } from './http'
import type { PageResult } from './apps'

export interface ChatMessageItem {
  id: number
  role: 'user' | 'assistant' | 'system'
  content: string
  versionNo: number | null
}

export interface ElementSelection {
  selector: string
  tag: string
  text: string
  pagePath: string
}

export interface TaskCreatePayload {
  type?: string
  selector?: string
  tag?: string
  text?: string
  pagePath?: string
  retryMessageId?: number
  instruction?: string
  discussionMessageId?: number
}

export interface DiscussionResult {
  reply: string
  action: 'discuss' | 'generate'
  /** 这几轮讨论后的最终要求，生成时用它而不是最后一句“确认”。 */
  instruction: string
  messageId: number
  replyMessageId: number
}

export interface TaskItem {
  id: number
  appId: number
  type: 'generate' | 'edit'
  status: 'queued' | 'running' | 'succeeded' | 'failed' | 'canceled'
  progress: number
  errorMessage: string
  cost: number
  acceptanceReport: { checks: AcceptanceCheck[] } | null
}

export interface AcceptanceCheck {
  requirement: string
  status: 'PASSED' | 'FAILED' | 'UNVERIFIED'
  steps: string[]
  detail: string
}

export interface VersionItem {
  id: number
  versionNo: number
  source: 'generate' | 'edit' | 'rollback'
  sourceVersionNo: number | null
  fileCount: number
  sizeBytes: number
  createdAt: string
}

export interface PreviewInfo {
  versionNo: number
  previewUrl: string
}

export interface DiffLine {
  type: 'same' | 'added' | 'removed'
  text: string
}

export interface DiffFile {
  path: string
  status: 'added' | 'removed' | 'modified'
  added: number
  removed: number
  truncated: boolean
  lines: DiffLine[]
}

export interface VersionDiff {
  versionNo: number
  baseVersionNo: number | null
  files: DiffFile[]
}

export interface RollbackResult {
  versionNo: number
}

export interface PlanFile {
  path: string
  role: string
}

export interface TaskDone {
  versionNo: number
  previewUrl: string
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

export const discussionApi = {
  /** 一轮需求讨论：AI 决定继续聊还是可以开始生成。 */
  discuss: (appId: number, message: string) =>
    request<DiscussionResult>({
      url: `/apps/${appId}/discussion`,
      method: 'post',
      data: { message },
    }),
}

export const taskApi = {
  latest: (appId: number): Promise<TaskItem | null> =>
    request<PageResult<TaskItem>>({ url: `/apps/${appId}/tasks`, method: 'get', params: { size: 1 } })
      .then(page => page.items[0] ?? null),
  create: (
    appId: number,
    payload: TaskCreatePayload,
  ) =>
    request<TaskItem>({
      url: `/apps/${appId}/tasks`,
      method: 'post',
      data: payload,
      headers: { 'Idempotency-Key': idempotencyKey() },
    }),
  /** 重新打开页面时找回还没结束的任务。 */
  active: (appId: number) =>
    request<TaskItem | null>({ url: `/apps/${appId}/tasks/active`, method: 'get' }),
  cancel: (taskId: number) =>
    request<TaskItem>({ url: `/tasks/${taskId}/cancel`, method: 'post' }),
}

export const versionApi = {
  list: (appId: number) => request<VersionItem[]>({ url: `/apps/${appId}/versions`, method: 'get' }),
  preview: (appId: number) => request<PreviewInfo>({ url: `/apps/${appId}/preview`, method: 'get' }),
  diff: (appId: number, versionNo: number, base?: number) =>
    request<VersionDiff>({
      url: `/apps/${appId}/versions/${versionNo}/diff`,
      method: 'get',
      params: base === undefined ? undefined : { base },
    }),
  rollback: (appId: number, versionNo: number) =>
    request<RollbackResult>({
      url: `/apps/${appId}/versions/${versionNo}/rollback`,
      method: 'post',
    }),
  /** 浏览器直接下载，Cookie 会随请求带上。 */
  downloadUrl: (appId: number, versionNo: number) =>
    `${API_BASE}/apps/${appId}/versions/${versionNo}/download`,
}
