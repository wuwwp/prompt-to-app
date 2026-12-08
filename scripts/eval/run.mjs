// 评测跑批：走平台真实接口建应用、建任务、等结果，记录步数/token/耗时。
// 用法：
//   node scripts/eval/run.mjs --only s1,s2
//   node scripts/eval/run.mjs --base http://127.0.0.1:8123 --account eval --password eval-2026
// 环境变量与命令行等价：EVAL_BASE_URL / EVAL_ACCOUNT / EVAL_PASSWORD / EVAL_OUT
import { mkdir, readFile, appendFile } from 'node:fs/promises';
import { randomUUID } from 'node:crypto';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const args = parseArgs(process.argv.slice(2));
const base = args.base ?? process.env.EVAL_BASE_URL ?? 'http://127.0.0.1:8123';
const account = args.account ?? process.env.EVAL_ACCOUNT ?? '';
const password = args.password ?? process.env.EVAL_PASSWORD ?? '';
const out = args.out ?? process.env.EVAL_OUT ?? join(here, '.eval', `results-${stamp()}.jsonl`);
const only = args.only ? new Set(String(args.only).split(',').map((s) => s.trim()).filter(Boolean)) : null;
const timeoutSeconds = Number(args.timeout ?? 1200);

let cookie = '';

async function api(path, init = {}) {
  const headers = { 'content-type': 'application/json', ...(init.headers ?? {}) };
  if (cookie) headers.cookie = cookie;
  const res = await fetch(new URL(path, base), { ...init, headers });
  const setCookies = res.headers.getSetCookie?.() ?? [];
  if (setCookies.length) cookie = setCookies.map((c) => c.split(';')[0]).join('; ');
  const text = await res.text();
  let body = null;
  try { body = text ? JSON.parse(text) : null; } catch { body = text; }
  if (!res.ok) throw new Error(`${init.method ?? 'GET'} ${path} -> ${res.status} ${JSON.stringify(body)}`);
  return body && typeof body === 'object' && 'data' in body ? body.data : body;
}

async function ensureAccount() {
  try {
    await api('/api/auth/login', { method: 'POST', body: JSON.stringify({ account, password }) });
    return;
  } catch {
    // 没注册过就注册一次，再登录
  }
  await api('/api/auth/register', {
    method: 'POST',
    body: JSON.stringify({ account, password, nickname: '评测账号' })
  });
  await api('/api/auth/login', { method: 'POST', body: JSON.stringify({ account, password }) });
}

async function createApp(name, initPrompt) {
  return api('/api/apps', { method: 'POST', body: JSON.stringify({ name, initPrompt }) });
}

// 需求梳理：模型判断要求清楚了再建任务，和前端行为一致
async function discussUntilGenerating(appId, prompt) {
  let message = prompt;
  let last = null;
  for (let round = 0; round < 4; round += 1) {
    last = await api(`/api/apps/${appId}/discussion`, { method: 'POST', body: JSON.stringify({ message }) });
    if (last.action === 'generate') return last;
    message = '就按你说的做，开始生成';
  }
  return last;
}

async function createTask(appId, payload) {
  return api(`/api/apps/${appId}/tasks`, {
    method: 'POST',
    headers: { 'idempotency-key': randomUUID() },
    body: JSON.stringify(payload)
  });
}

async function waitTask(taskId) {
  const deadline = Date.now() + timeoutSeconds * 1000;
  while (Date.now() < deadline) {
    const task = await api(`/api/tasks/${taskId}`);
    if (['succeeded', 'failed', 'canceled'].includes(task.status)) return task;
    await sleep(3000);
  }
  throw new Error(`任务 ${taskId} 超过 ${timeoutSeconds}s 仍未结束`);
}

function elapsedMs(task) {
  const from = task.startedAt ? Date.parse(task.startedAt) : null;
  const to = task.finishedAt ? Date.parse(task.finishedAt) : null;
  return from && to ? to - from : null;
}

async function runCase(spec) {
  const started = Date.now();
  const name = `eval-${spec.id}-${Date.now()}`;
  const app = await createApp(name, spec.prompt);
  if (!app?.id) throw new Error(`建应用失败：${JSON.stringify(app)}`);
  const discussion = await discussUntilGenerating(app.id, spec.prompt);
  if (discussion?.action !== 'generate') {
    return { case: spec.id, appId: app.id, status: 'blocked', note: '讨论没有给出可生成的结果' };
  }
  const task = await createTask(app.id, {
    type: 'generate',
    instruction: discussion.instruction ?? spec.prompt,
    discussionMessageId: discussion.messageId
  });
  if (!task?.id) throw new Error(`建任务失败：${JSON.stringify(task)}`);
  const final = await waitTask(task.id);
  return {
    case: spec.id,
    appId: app.id,
    taskId: final.id,
    status: final.status,
    agentSteps: final.agentSteps,
    repairRounds: final.repairRounds,
    promptTokens: final.promptTokens,
    completionTokens: final.completionTokens,
    cost: final.cost,
    ms: elapsedMs(final) ?? Date.now() - started,
    errorMessage: final.errorMessage ?? null
  };
}

async function main() {
  if (!account || !password) {
    throw new Error('缺账号：用 --account/--password 或 EVAL_ACCOUNT/EVAL_PASSWORD 传入');
  }
  const specs = JSON.parse(await readFile(join(here, 'cases.json'), 'utf8'));
  const selected = only ? specs.filter((s) => only.has(s.id)) : specs;
  await mkdir(dirname(out), { recursive: true });
  await ensureAccount();
  console.log(`评测 ${selected.length} 条，结果写入 ${out}`);

  for (const spec of selected) {
    try {
      const row = await runCase(spec);
      await appendFile(out, `${JSON.stringify(row)}\n`, 'utf8');
      console.log(formatRow(row));
    } catch (error) {
      const row = { case: spec.id, status: 'error', errorMessage: String(error?.message ?? error) };
      await appendFile(out, `${JSON.stringify(row)}\n`, 'utf8');
      console.log(formatRow(row));
    }
  }
}

function formatRow(row) {
  const head = `${row.case}`.padEnd(6);
  if (row.status === 'error' || row.status === 'blocked') {
    return `${head} ${row.status}  ${row.errorMessage ?? row.note ?? ''}`;
  }
  return `${head} ${row.status}  步数=${row.agentSteps} 修复=${row.repairRounds} 用时=${Math.round(row.ms / 1000)}s ` +
    `token=${row.promptTokens}/${row.completionTokens} 成本=${row.cost} ${row.errorMessage ?? ''}`;
}

function parseArgs(argv) {
  const parsed = {};
  for (let i = 0; i < argv.length; i += 1) {
    const item = argv[i];
    if (!item.startsWith('--')) continue;
    const key = item.slice(2);
    const value = argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[++i] : 'true';
    parsed[key] = value;
  }
  return parsed;
}

function stamp() {
  const d = new Date();
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}${pad(d.getMonth() + 1)}${pad(d.getDate())}-${pad(d.getHours())}${pad(d.getMinutes())}`;
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

main().catch((error) => {
  console.error(`评测中断：${error?.message ?? error}`);
  process.exit(1);
});
