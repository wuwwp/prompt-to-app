const dateFormatter = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short' })

export function formatDate(value: string) {
  return dateFormatter.format(new Date(value))
}
