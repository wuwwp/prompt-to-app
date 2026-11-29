const labels: Record<string, string> = {
  draft: '草稿',
  generating: '生成中',
  ready: '就绪',
  failed: '失败',
}

export type StatusTone = 'draft' | 'generating' | 'ready' | 'failed'

export function statusLabel(status: string) {
  return labels[status] ?? status
}

export function statusTone(status: string): StatusTone {
  if (status === 'ready' || status === 'generating' || status === 'failed') {
    return status
  }
  return 'draft'
}
