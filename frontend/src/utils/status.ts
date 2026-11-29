const labels: Record<string, string> = {
  draft: '草稿',
  generating: '生成中',
  ready: '就绪',
  failed: '失败',
}

export function statusLabel(status: string) {
  return labels[status] ?? status
}

export function statusColor(status: string) {
  if (status === 'ready') return 'green'
  if (status === 'failed') return 'red'
  if (status === 'generating') return 'blue'
  return 'gray'
}
