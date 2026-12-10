#!/usr/bin/env node

const args = new Map()
for (let i = 2; i < process.argv.length; i += 1) {
  const value = process.argv[i]
  if (value.startsWith('--')) args.set(value.slice(2), process.argv[i + 1] ?? true)
}

const baseUrl = String(args.get('url') || '').replace(/\/$/, '')
const requests = Number(args.get('requests') || 100)
const concurrency = Math.max(1, Number(args.get('concurrency') || 5))
if (!baseUrl || !Number.isInteger(requests) || requests < 1) {
  console.error('用法：node scripts/eval/capacity.mjs --url https://preview.example.com/apps/KEY/ [--requests 100] [--concurrency 5]')
  process.exit(2)
}

const latencies = []
let failures = 0
let next = 0
async function worker() {
  while (true) {
    const index = next++
    if (index >= requests) return
    const started = performance.now()
    try {
      const response = await fetch(baseUrl + '/', { redirect: 'manual' })
      latencies[index] = performance.now() - started
      if (!response.ok) failures += 1
      await response.arrayBuffer()
    } catch {
      latencies[index] = performance.now() - started
      failures += 1
    }
  }
}

await Promise.all(Array.from({ length: Math.min(concurrency, requests) }, worker))
latencies.sort((a, b) => a - b)
const percentile = (p) => latencies[Math.min(latencies.length - 1, Math.ceil(latencies.length * p) - 1)]
const p95 = percentile(0.95)
const result = {
  url: baseUrl,
  requests,
  concurrency: Math.min(concurrency, requests),
  failures,
  failureRate: failures / requests,
  p50Ms: Math.round(percentile(0.5)),
  p95Ms: Math.round(p95),
  passed: failures === 0 && p95 < 1000,
}
console.log(JSON.stringify(result, null, 2))
process.exit(result.passed ? 0 : 1)
