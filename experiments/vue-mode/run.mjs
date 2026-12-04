#!/usr/bin/env node
/**
 * 10-case A/B pilot: static multi-file vs fixed Vue 3 + Vite template.
 *
 * Usage:
 *   node run.mjs                       # both modes, all cases, sequential
 *   node run.mjs --mode static         # one mode
 *   node run.mjs --cases m1,c1         # subset
 *   node run.mjs --resume              # skip runs whose result.json exists
 *
 * Reads model config from the repo root .env.local (ONETOALL_AI_* / DASHSCOPE_API_KEY).
 * Never prints the API key.
 */
import { spawn } from 'node:child_process'
import { createServer } from 'node:http'
import { existsSync } from 'node:fs'
import fs from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { chromium } from 'playwright-core'

const ROOT = path.dirname(fileURLToPath(import.meta.url))
const REPO = path.resolve(ROOT, '..', '..')
const RUNS = path.join(ROOT, 'runs')

const argv = process.argv.slice(2)
const arg = (name, fallback) => {
  const hit = argv.find((a) => a.startsWith(`--${name}=`))
  if (hit) return hit.slice(name.length + 3)
  const i = argv.indexOf(`--${name}`)
  return i >= 0 && argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[i + 1] : fallback
}
const MODE = arg('mode', 'both')
const ONLY = arg('cases', '')
const RESUME = argv.includes('--resume')
const MAX_TOKENS = Number(arg('max-tokens', process.env.ONETOALL_EXPERIMENT_MAX_TOKENS || 16000))

if (!['both', 'static', 'vue'].includes(MODE)) {
  console.error(`unknown --mode ${MODE}`)
  process.exit(2)
}

async function loadEnv() {
  const file = path.join(REPO, '.env.local')
  const text = await fs.readFile(file, 'utf8')
  const env = {}
  for (const line of text.split(/\r?\n/)) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/)
    if (m) env[m[1]] = m[2].replace(/^["']|["']$/g, '')
  }
  return env
}

const env = await loadEnv()
const API_BASE = (env.ONETOALL_AI_BASE_URL || 'https://dashscope.aliyuncs.com/compatible-mode/v1').replace(/\/+$/, '')
const API_KEY = env.ONETOALL_AI_API_KEY || env.DASHSCOPE_API_KEY
const MODEL = env.ONETOALL_AI_MODEL || 'qwen3.8-flash'

if (!API_KEY) {
  console.error('missing ONETOALL_AI_API_KEY / DASHSCOPE_API_KEY in .env.local')
  process.exit(2)
}

const cases = JSON.parse(await fs.readFile(path.join(ROOT, 'cases.json'), 'utf8')).cases
  .filter((c) => !ONLY || ONLY.split(',').includes(c.id))

const prompts = {
  static: await fs.readFile(path.join(ROOT, 'prompts', 'static.md'), 'utf8'),
  vue: await fs.readFile(path.join(ROOT, 'prompts', 'vue.md'), 'utf8'),
}

const TEMPLATE = path.join(ROOT, 'template')
const VITE_BIN = path.join(ROOT, 'node_modules', 'vite', 'bin', 'vite.js')
const RESERVED_VUE_FILES = new Set(['index.html', 'vite.config.ts', 'package.json', 'src/main.ts'])

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function callModel(system, user) {
  const body = {
    model: MODEL,
    messages: [
      { role: 'system', content: system },
      { role: 'user', content: user },
    ],
    temperature: 0.4,
    max_tokens: MAX_TOKENS,
    enable_thinking: false,
  }
  let lastError
  for (let attempt = 1; attempt <= 3; attempt++) {
    try {
      const res = await fetch(`${API_BASE}/chat/completions`, {
        method: 'POST',
        headers: { 'content-type': 'application/json', authorization: `Bearer ${API_KEY}` },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(300000),
      })
      const text = await res.text()
      if (!res.ok) {
        lastError = new Error(`HTTP ${res.status}: ${text.slice(0, 300)}`)
        if (res.status >= 500 || res.status === 429) {
          await sleep(5000 * attempt)
          continue
        }
        throw lastError
      }
      const json = JSON.parse(text)
      const choice = json.choices?.[0]
      return {
        content: choice?.message?.content ?? '',
        finishReason: choice?.finish_reason ?? '',
        inputTokens: json.usage?.prompt_tokens ?? 0,
        outputTokens: json.usage?.completion_tokens ?? 0,
      }
    } catch (err) {
      lastError = err
      if (attempt < 3) await sleep(3000 * attempt)
    }
  }
  throw lastError
}

function stripFence(content) {
  const trimmed = content.trim()
  const m = trimmed.match(/^```[a-zA-Z0-9-]*\s*\n([\s\S]*?)\n```$/)
  return m ? m[1] : content
}

function parseFiles(raw, mode) {
  const files = new Map()
  const errors = []
  // Accept both quote styles, and treat EOF as the end of an unclosed final block:
  // models routinely drop the last </file> when they emit a single file.
  const re = /<file\s+path=(?:"([^"]+)"|'([^']+)')\s*>/gi
  let m
  while ((m = re.exec(raw)) !== null) {
    const rawPath = (m[1] || m[2]).trim()
    const start = re.lastIndex
    const close = raw.indexOf('</file>', start)
    const end = close === -1 ? raw.length : close
    re.lastIndex = close === -1 ? raw.length : close + 7
    let p = rawPath.replace(/\\/g, '/').replace(/^\/+/, '')
    if (p.includes('..')) {
      errors.push(`unsafe path: ${rawPath}`)
      continue
    }
    if (mode === 'vue' && !p.startsWith('src/')) {
      errors.push(`vue file outside src/: ${rawPath}`)
      continue
    }
    if (mode === 'vue' && RESERVED_VUE_FILES.has(p)) {
      errors.push(`reserved template file: ${rawPath}`)
      continue
    }
    if (mode === 'static' && !/\.(html|css|js)$/i.test(p)) {
      errors.push(`static file with unexpected type: ${rawPath}`)
      continue
    }
    files.set(p, stripFence(raw.slice(start, end)))
  }
  if (files.size === 0) errors.push('no <file path="..."> blocks parsed')
  return { files, errors }
}

async function writeFiles(dir, files) {
  for (const [rel, content] of files) {
    const abs = path.join(dir, rel)
    await fs.mkdir(path.dirname(abs), { recursive: true })
    await fs.writeFile(abs, content, 'utf8')
  }
}

function listFilesRecursive(dir, base = dir) {
  return fs.readdir(dir, { withFileTypes: true }).then(async (entries) => {
    const out = []
    for (const e of entries) {
      const abs = path.join(dir, e.name)
      if (e.isDirectory()) out.push(...(await listFilesRecursive(abs, base)))
      else out.push(path.relative(base, abs).replace(/\\/g, '/'))
    }
    return out
  })
}

async function checkStaticBuild(dir) {
  const errors = []
  const index = path.join(dir, 'index.html')
  if (!existsSync(index)) return { ok: false, ms: 0, error: 'index.html missing' }
  const html = await fs.readFile(index, 'utf8')
  if (!/<html[\s>]/i.test(html)) errors.push('index.html missing <html>')
  if (!/<body[\s>]/i.test(html)) errors.push('index.html missing <body>')

  const files = new Set(await listFilesRecursive(dir))
  const refs = [...html.matchAll(/(?:src|href)\s*=\s*["']([^"'#]+)["']/gi)]
    .map((m) => m[1])
    .filter((u) => !/^(https?:)?\/\//i.test(u) && !u.startsWith('data:') && !u.startsWith('mailto:'))
  for (const ref of refs) {
    const clean = ref.split('?')[0].replace(/^\.\//, '')
    if (clean && !files.has(clean)) errors.push(`referenced file missing: ${clean}`)
  }

  const moduleScripts = new Set(
    [...html.matchAll(/<script\b[^>]*\bsrc=["']([^"']+)["'][^>]*>/gi)]
      .filter((m) => /\btype=["']module["']/i.test(m[0]))
      .map((m) => m[1].split('?')[0].replace(/^\.\//, '')),
  )
  const jsFiles = [...files].filter((f) => f.endsWith('.js'))
  for (const js of jsFiles) {
    const abs = path.join(dir, js)
    let checkPath = abs
    if (moduleScripts.has(js)) {
      checkPath = `${abs}.mjs`
      await fs.copyFile(abs, checkPath)
    }
    const result = await runProcess(process.execPath, ['--check', checkPath], ROOT)
    if (checkPath !== abs) await fs.rm(checkPath, { force: true })
    if (result.code !== 0) errors.push(`js syntax: ${js}: ${result.stderr.split('\n').find((l) => l.trim()) || ''}`)
  }
  return { ok: errors.length === 0, ms: 0, error: errors.join('；') }
}

function runProcess(command, args, cwd) {
  const started = Date.now()
  return new Promise((resolve) => {
    const child = spawn(command, args, { cwd })
    let stdout = ''
    let stderr = ''
    child.stdout.on('data', (d) => (stdout += d))
    child.stderr.on('data', (d) => (stderr += d))
    child.on('close', (code) => resolve({ code, stdout, stderr, ms: Date.now() - started }))
  })
}

async function runVite(dir) {
  const result = await runProcess(process.execPath,
    [VITE_BIN, 'build', dir, '--outDir', 'dist', '--emptyOutDir'], ROOT)
  return {
    ok: result.code === 0,
    ms: result.ms,
    error: result.code === 0 ? '' : (result.stderr || result.stdout).slice(-1200),
  }
}

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.ico': 'image/x-icon',
}

function startServer(dir) {
  return new Promise((resolve) => {
    const server = createServer(async (req, res) => {
      const urlPath = decodeURIComponent((req.url || '/').split('?')[0])
      let rel = urlPath.replace(/^\/+/, '') || 'index.html'
      if (rel.endsWith('/')) rel += 'index.html'
      if (rel === 'favicon.ico') {
        res.writeHead(204).end()
        return
      }
      const abs = path.join(dir, rel)
      if (!abs.startsWith(dir)) {
        res.writeHead(403).end()
        return
      }
      try {
        const data = await fs.readFile(abs)
        res.writeHead(200, { 'content-type': MIME[path.extname(abs).toLowerCase()] || 'application/octet-stream' })
        res.end(data)
      } catch {
        res.writeHead(404, { 'content-type': 'text/plain' }).end('not found')
      }
    })
    server.listen(0, '127.0.0.1', () => resolve({ server, port: server.address().port }))
  })
}

async function checkRuntime(browser, dir, mode) {
  const started = Date.now()
  const { server, port } = await startServer(dir)
  const context = await browser.newContext({ viewport: { width: 1280, height: 900 } })
  const page = await context.newPage()
  const pageErrors = []
  const consoleErrors = []
  const failedRequests = []
  page.on('pageerror', (e) => pageErrors.push(String(e).slice(0, 300)))
  page.on('console', (msg) => {
    if (msg.type() === 'error') consoleErrors.push(msg.text().slice(0, 300))
  })
  page.on('requestfailed', (req) => {
    const url = req.url()
    if (!url.includes('favicon')) failedRequests.push(`${url} ${req.failure()?.errorText || ''}`.slice(0, 300))
  })
  try {
    await page.goto(`http://127.0.0.1:${port}/`, { waitUntil: 'load', timeout: 20000 })
    await page.waitForTimeout(1200)
    const dom = await page.evaluate(() => ({
      text: document.body.innerText.trim(),
      appChildren: document.querySelector('#app')?.childElementCount ?? -1,
      interactive: document.querySelectorAll('button, input, select, textarea, a[href], [role="button"]').length,
      bodyHeight: document.body.scrollHeight,
    }))
    try {
      await page.screenshot({ path: path.join(dir, 'shot.png'), fullPage: true })
    } catch {
      /* screenshot is best-effort */
    }
    const errors = [...pageErrors, ...consoleErrors, ...failedRequests]
    const hasContent = mode === 'vue' ? dom.appChildren > 0 && dom.text.length >= 10 : dom.text.length >= 20
    return {
      ok: errors.length === 0 && hasContent,
      ms: Date.now() - started,
      errors: errors.slice(0, 10),
      pageErrors,
      consoleErrors,
      failedRequests,
      textLength: dom.text.length,
      textSample: dom.text.slice(0, 200),
      appChildren: dom.appChildren,
      interactive: dom.interactive,
      bodyHeight: dom.bodyHeight,
    }
  } catch (err) {
    return { ok: false, ms: Date.now() - started, errors: [String(err).slice(0, 500)] }
  } finally {
    await context.close().catch(() => {})
    server.closeAllConnections?.()
    server.close()
  }
}

async function runOne(browser, mode, testCase) {
  const dir = path.join(RUNS, mode, testCase.id)
  await fs.rm(dir, { recursive: true, force: true })
  await fs.mkdir(dir, { recursive: true })
  if (mode === 'vue') await fs.cp(TEMPLATE, dir, { recursive: true })

  const user = mode === 'vue' ? await vueUserPrompt(testCase) : testCase.prompt
  const started = Date.now()
  const result = {
    id: testCase.id,
    level: testCase.level,
    title: testCase.title,
    mode,
    model: MODEL,
    maxTokens: MAX_TOKENS,
    generation: {},
    parse: {},
    build: {},
    runtime: {},
    totalMs: 0,
    outcome: '',
  }

  try {
    const reply = await callModel(prompts[mode], user)
    const genMs = Date.now() - started
    await fs.writeFile(path.join(dir, 'model.txt'), reply.content, 'utf8')
    result.generation = {
      ok: reply.content.length > 0 && reply.finishReason !== 'length',
      ms: genMs,
      inputTokens: reply.inputTokens,
      outputTokens: reply.outputTokens,
      finishReason: reply.finishReason,
      chars: reply.content.length,
    }
    if (!result.generation.ok) throw new Error(`generation incomplete (finish_reason=${reply.finishReason})`)

    const parsed = parseFiles(reply.content, mode)
    result.parse = { ok: parsed.errors.length === 0, errors: parsed.errors, files: [...parsed.files.keys()] }
    if (!result.parse.ok) throw new Error(parsed.errors.join('; '))
    await writeFiles(dir, parsed.files)

    result.build = mode === 'vue' ? await runVite(dir) : await checkStaticBuild(dir)
    if (!result.build.ok) {
      result.outcome = 'build-failed'
      result.totalMs = Date.now() - started
      return result
    }

    const runtimeDir = mode === 'vue' ? path.join(dir, 'dist') : dir
    result.runtime = await checkRuntime(browser, runtimeDir, mode)
    const shot = path.join(runtimeDir, 'shot.png')
    if (existsSync(shot)) await fs.copyFile(shot, path.join(dir, 'shot.png'))
    result.outcome = result.runtime.ok ? 'ok' : 'runtime-failed'
  } catch (err) {
    result.error = String(err).slice(0, 1000)
    if (!result.outcome) {
      result.outcome = result.parse?.errors?.length ? 'parse-failed' : 'generation-failed'
    }
  }
  result.totalMs = Date.now() - started
  return result
}

async function vueUserPrompt(testCase) {
  const show = async (rel) => `<file path="${rel}">\n${await fs.readFile(path.join(TEMPLATE, rel), 'utf8')}\n</file>`
  const parts = [
    '当前模板（这些是已有内容，不要原样输出；需要时在输出里给出修改后的完整版本）：',
    await show('src/main.ts'),
    await show('src/router.ts'),
    await show('src/App.vue'),
    await show('src/style.css'),
    '',
    '需求：',
    testCase.prompt,
  ]
  return parts.join('\n')
}

// ---------- main ----------
const modes = MODE === 'both' ? ['static', 'vue'] : [MODE]
const summary = {
  startedAt: new Date().toISOString(),
  model: MODEL,
  maxTokens: MAX_TOKENS,
  runs: [],
}

fs.mkdir(path.join(ROOT, 'results'), { recursive: true })
const resultsFile = path.join(ROOT, 'results', 'results.json')
// Merge into the existing file unless --fresh is given, so a partial rerun
// (--cases m4) does not discard the rest of the dataset.
if (existsSync(resultsFile) && !argv.includes('--fresh')) {
  const prev = JSON.parse(await fs.readFile(resultsFile, 'utf8'))
  summary.runs = prev.runs || []
}

const browser = await chromium.launch({ channel: process.env.ONETOALL_EXPERIMENT_BROWSER || 'msedge', headless: true })

let done = 0
for (const mode of modes) {
  for (const testCase of cases) {
    done++
    const tag = `[${done}/${modes.length * cases.length}] ${mode}/${testCase.id}`
    const existing = summary.runs.find((r) => r.mode === mode && r.id === testCase.id)
    if (RESUME && existing?.outcome && existing.outcome !== 'generation-failed') {
      console.log(`${tag} skipped (resume)`)
      continue
    }
    const startedAt = Date.now()
    console.log(`${tag} start`)
    const result = await runOne(browser, mode, testCase)
    console.log(
      `${tag} → ${result.outcome} ` +
        `gen=${Math.round(result.generation.ms / 1000)}s ` +
        `build=${Math.round((result.build?.ms || 0) / 1000)}s ` +
        `total=${Math.round(result.totalMs / 1000)}s ` +
        `tokens=${result.generation.inputTokens}/${result.generation.outputTokens}` +
        (result.error ? ` error=${result.error.slice(0, 120)}` : ''),
    )
    result.startedAt = new Date(startedAt).toISOString()
    summary.runs = summary.runs.filter((r) => !(r.mode === mode && r.id === testCase.id))
    summary.runs.push(result)
    summary.updatedAt = new Date().toISOString()
    await fs.writeFile(resultsFile, JSON.stringify(summary, null, 2), 'utf8')
  }
}

await browser.close()
summary.finishedAt = new Date().toISOString()
await fs.writeFile(resultsFile, JSON.stringify(summary, null, 2), 'utf8')
console.log(`done → ${resultsFile}`)
