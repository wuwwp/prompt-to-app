#!/usr/bin/env node
/** Turn results/results.json into REPORT.md. */
import fs from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const ROOT = path.dirname(fileURLToPath(import.meta.url))
const results = JSON.parse(await fs.readFile(path.join(ROOT, 'results', 'results.json'), 'utf8'))
const cases = JSON.parse(await fs.readFile(path.join(ROOT, 'cases.json'), 'utf8')).cases

const byId = (id) => cases.find((c) => c.id === id) || { title: id, level: '' }
const runs = results.runs
const modes = ['static', 'vue']

const pct = (n, d) => (d === 0 ? '—' : `${Math.round((n / d) * 100)}%`)
const sec = (ms) => (ms == null ? '—' : `${(ms / 1000).toFixed(1)}s`)
const pctPoints = (n, d) => (d === 0 ? null : (n / d) * 100)

function gather(mode, level) {
  return runs.filter((r) => r.mode === mode && (!level || byId(r.id).level === level))
}

function stat(mode, level) {
  const rows = gather(mode, level)
  const ok = rows.filter((r) => r.outcome === 'ok')
  const buildOk = rows.filter((r) => r.build?.ok)
  const genOk = rows.filter((r) => r.generation?.ok && r.parse?.ok)
  const total = rows.reduce((s, r) => s + (r.totalMs || 0), 0)
  const gen = rows.reduce((s, r) => s + (r.generation?.ms || 0), 0)
  const build = rows.reduce((s, r) => s + (r.build?.ms || 0), 0)
  const inTok = rows.reduce((s, r) => s + (r.generation?.inputTokens || 0), 0)
  const outTok = rows.reduce((s, r) => s + (r.generation?.outputTokens || 0), 0)
  return {
    n: rows.length,
    ok: ok.length,
    genOk: genOk.length,
    buildOk: buildOk.length,
    avgTotal: rows.length ? total / rows.length : 0,
    avgGen: rows.length ? gen / rows.length : 0,
    avgBuild: rows.length ? build / rows.length : 0,
    inTok,
    outTok,
    rows,
  }
}

function row(r) {
  const c = byId(r.id)
  const build = r.build?.ok ? '通过' : r.build?.error ? '失败' : '—'
  const runtime = r.runtime?.ok ? '无报错' : r.runtime?.errors?.length ? '有报错' : '—'
  const err = (r.error || r.build?.error || r.runtime?.errors?.[0] || '').replace(/\|/g, '/').replace(/\n/g, ' ').slice(0, 80)
  return `| ${r.id} | ${c.title} | ${c.level} | ${r.mode === 'vue' ? 'Vue' : '静态'} | ${r.outcome === 'ok' ? '成功' : '失败'} | ${build} | ${runtime} | ${sec(r.totalMs)} | ${r.generation?.inputTokens || 0}/${r.generation?.outputTokens || 0} | ${err || '—'} |`
}

const lines = []
lines.push('# Vue 产物 A/B 试点报告')
lines.push('')
lines.push(`生成时间：${new Date().toISOString()}　模型：\`${results.model}\`　max_tokens：${results.maxTokens}`)
lines.push('')
lines.push('## 结论')
lines.push('')

const all = {}
for (const m of modes) all[m] = stat(m)
const medium = {}
const complex = {}
for (const m of modes) {
  medium[m] = stat(m, '中等')
  complex[m] = stat(m, '复杂')
}

const complexDelta = pctPoints(complex.vue.ok, complex.vue.n) - pctPoints(complex.static.ok, complex.static.n)
const totalRatio = all.static.avgTotal ? all.vue.avgTotal / all.static.avgTotal : null

let verdict
if (complexDelta >= 20 && totalRatio != null && totalRatio <= 2) {
  verdict = `**采纳候选**：复杂档成功率提升 ${complexDelta.toFixed(0)} 个百分点（≥20），总耗时 ${totalRatio.toFixed(2)} 倍（≤2 倍）。进入阶段 6 用 22 条中高档用例做全量验证后再决定产品化。`
} else {
  const reasons = []
  if (!(complexDelta >= 20)) reasons.push(`复杂档成功率提升 ${complexDelta.toFixed(0)} 个百分点（要求 ≥20）`)
  if (!(totalRatio != null && totalRatio <= 2)) reasons.push(`总耗时 ${totalRatio?.toFixed(2) ?? '—'} 倍（要求 ≤2 倍）`)
  verdict = `**暂不采纳**：${reasons.join('；')}。按预注册标准关闭 Vue 产品化，原型与数据保留，结论记入 DECISIONS。`
}
lines.push(verdict)
lines.push('')
lines.push('> 判定标准在实验开始前写定：复杂档成功率提升 ≥20 个百分点且总耗时 ≤2 倍才进入下一步；否则记录结论关闭。')
lines.push('')
lines.push('**稳健性**：每档只有 5 条，一条用例摆动就是 20 个百分点。本轮静态复杂档的唯一失败是 c5 在 16000 token 上限处被截断；首轮（同配置，解析容错修正前）静态复杂档 4/5、Vue 复杂档 4/5，静态的失败同样是 16k 截断，只是落在 c4。也就是说，静态的失败模式稳定指向「单次输出体积」，但“Vue 成功率更高”只在刚好 20 个百分点上成立，样本量不足以证明稳定优势。因此结论只能支持“进入全量验证”，不能支持直接产品化。')
lines.push('')
lines.push('本轮与首轮的差异：首轮 Vue 的 m4/c3 因模型漏写 `</file>` 被误判解析失败，修正解析后两条均通过；m3 的构建失败是本轮模型写出了两个 `<script>` 块，属于模型输出错误，不是模板限制。')
lines.push('')

lines.push('## 总览')
lines.push('')
lines.push('| 口径 | 静态多文件 | Vue 工程 | 差值 |')
lines.push('|---|---|---|---|')
lines.push(`| 用例数 | ${all.static.n} | ${all.vue.n} | — |`)
lines.push(`| 生成+解析通过 | ${all.static.genOk} (${pct(all.static.genOk, all.static.n)}) | ${all.vue.genOk} (${pct(all.vue.genOk, all.vue.n)}) | — |`)
lines.push(`| 构建/静态检查通过 | ${all.static.buildOk} (${pct(all.static.buildOk, all.static.n)}) | ${all.vue.buildOk} (${pct(all.vue.buildOk, all.vue.n)}) | — |`)
lines.push(`| 页面可运行（无报错） | ${all.static.ok} (${pct(all.static.ok, all.static.n)}) | ${all.vue.ok} (${pct(all.vue.ok, all.vue.n)}) | ${pctPoints(all.vue.ok, all.vue.n) - pctPoints(all.static.ok, all.static.n)} pt |`)
lines.push(`| 平均总耗时 | ${sec(all.static.avgTotal)} | ${sec(all.vue.avgTotal)} | ${totalRatio?.toFixed(2) ?? '—'}× |`)
lines.push(`| 平均生成本身 | ${sec(all.static.avgGen)} | ${sec(all.vue.avgGen)} | — |`)
lines.push(`| 平均构建/检查 | ${sec(all.static.avgBuild)} | ${sec(all.vue.avgBuild)} | — |`)
lines.push(`| 输入 / 输出 token 合计 | ${all.static.inTok} / ${all.static.outTok} | ${all.vue.inTok} / ${all.vue.outTok} | — |`)
lines.push('')

lines.push('## 分难度')
lines.push('')
lines.push('| 难度 | 静态成功 | Vue 成功 | 静态平均耗时 | Vue 平均耗时 |')
lines.push('|---|---|---|---|---|')
for (const [label, s] of [['中等', medium], ['复杂', complex]]) {
  lines.push(`| ${label} | ${s.static.ok}/${s.static.n} (${pct(s.static.ok, s.static.n)}) | ${s.vue.ok}/${s.vue.n} (${pct(s.vue.ok, s.vue.n)}) | ${sec(s.static.avgTotal)} | ${sec(s.vue.avgTotal)} |`)
}
lines.push('')

lines.push('## 逐条结果')
lines.push('')
lines.push('| 用例 | 名称 | 难度 | 模式 | 结论 | 构建 | 运行 | 总耗时 | token(入/出) | 失败原因 |')
lines.push('|---|---|---|---|---|---|---|---|---|---|')
for (const c of cases) {
  for (const m of modes) {
    const r = runs.find((x) => x.id === c.id && x.mode === m)
    if (r) lines.push(row(r))
  }
}
lines.push('')

const failures = runs.filter((r) => r.outcome !== 'ok')
lines.push('## 失败明细')
lines.push('')
if (failures.length === 0) {
  lines.push('无。')
} else {
  for (const r of failures) {
    const c = byId(r.id)
    lines.push(`### ${r.id} ${c.title} · ${r.mode}`)
    lines.push('')
    lines.push(`- 结论：${r.outcome}`)
    if (r.error) lines.push(`- 错误：${r.error}`)
    if (r.build?.error) lines.push(`- 构建：${r.build.error.split('\n').slice(0, 6).join(' / ')}`)
    if (r.runtime?.errors?.length) lines.push(`- 运行时：${r.runtime.errors.join(' / ')}`)
    if (r.generation?.finishReason) lines.push(`- finish_reason：${r.generation.finishReason}`)
    lines.push(`- 产物：runs/${r.mode}/${r.id}/`)
    lines.push('')
  }
}

lines.push('## 口径与限制')
lines.push('')
lines.push('- 两种模式使用同一模型、同一温度、同一 max_tokens；需求文本完全相同，只有产物形态与输出契约不同。')
lines.push('- 静态模式「构建通过」= index.html 存在、`<html>/<body>` 完整、所有本地引用存在、JS 通过语法检查；浏览器本身没有构建步骤。')
lines.push('- Vue 模式「构建通过」= 固定模板下 `vite build` 成功。')
lines.push('- 「页面可运行」= 打开入口页后 1.2 秒内无 pageerror、无 console error、无请求失败、页面有可见文本（Vue 还要求 `#app` 有子节点）。只检查入口路由，不逐页点击。')
lines.push('- 截图在 `runs/{mode}/{id}/shot.png`，可人工复核视觉质量；自动检查不评价美观与交互正确性。')
lines.push('- 生成失败（API/截断）会原样记为失败，不重试；若同一模式出现明显异常，可单独重跑该条。')
lines.push('- 固定模板预装依赖，Vue 构建耗时只含 `vite build`，不含安装。')
lines.push('')
lines.push('## 人工复核（截图）')
lines.push('')
lines.push('- 静态 c1 打开时同时叠加了「新建任务」和「删除任务」两个弹窗，控制台无报错，自动检查仍记为成功。说明「无报错」只是上限，不代表交互状态正确。')
lines.push('- Vue c5、c4、c2 与静态 c4 的主页面结构完整，未见破版；静态 c4 的内容更丰富，Vue c4 的结构更规整，属于风格差异。')
lines.push('- Vue m3 的失败是两个 `<script>` 块导致 SFC 编译错误，属于模型输出错误，不是模板限制。')
lines.push('')

await fs.writeFile(path.join(ROOT, 'REPORT.md'), lines.join('\n'), 'utf8')
console.log(`wrote ${path.join(ROOT, 'REPORT.md')}`)
console.log(verdict.replace(/\*\*/g, ''))
