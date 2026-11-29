const numerals = ['壹', '贰', '叁', '肆', '伍', '陆', '柒', '捌', '玖', '拾']

export function chineseNumeral(index: number) {
  return numerals[index] ?? String(index + 1)
}

export function deriveAppName(prompt: string) {
  const firstLine = prompt.trim().split('\n')[0].replace(/\s+/g, '')
  return firstLine.slice(0, 12) || '未命名应用'
}
