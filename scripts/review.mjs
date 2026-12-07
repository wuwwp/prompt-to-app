#!/usr/bin/env node
// 生成一张审查单：需求 + 改动 diff + 证据 + 相关约束。
// 用法：node scripts/review.mjs --task <任务名> [--requirement <需求文件>] [--base <git ref>] [--tests]

import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const args = process.argv.slice(2);

function option(name, fallback) {
  const index = args.indexOf(`--${name}`);
  return index >= 0 && args[index + 1] ? args[index + 1] : fallback;
}

const task = option('task');
if (!task) {
  console.error('缺少 --task <任务名>');
  process.exit(1);
}
const base = option('base', null);
const requirementFile = option('requirement', null);
const withTests = args.includes('--tests');

function git(...gitArgs) {
  return execFileSync('git', gitArgs, { cwd: root, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
}

function section(title, body) {
  const text = String(body ?? '').trim();
  return `## ${title}\n\n${text ? text : '（无）'}\n`;
}

const status = git('status', '--short');
const stat = base ? git('diff', '--stat', base) : git('diff', '--stat', 'HEAD');
// `git diff HEAD` 已同时包含已暂存与未暂存的改动；指定基线时比较该基线到工作区
const rawDiff = git('diff', '--no-color', base ?? 'HEAD');
const DIFF_LIMIT = 300_000;
const diff =
  rawDiff.length > DIFF_LIMIT
    ? `${rawDiff.slice(0, DIFF_LIMIT)}\n\n（diff 超过 ${DIFF_LIMIT} 字符，已截断；完整内容用 git diff 查看）`
    : rawDiff;

const requirement = requirementFile
  ? readFileSync(resolve(root, requirementFile), 'utf8')
  : '（未提供 --requirement；请按改动内容与 docs/REQUIREMENTS.md 相关条目判断）';

let evidence = `工作区状态：\n${status || '（干净）'}`;
if (withTests) {
  let output;
  let exitCode;
  try {
    output = String(
      execFileSync('mvn', ['test'], {
        cwd: join(root, 'backend'),
        encoding: 'utf8',
        maxBuffer: 64 * 1024 * 1024,
        shell: true,
      }),
    );
    exitCode = 0;
  } catch (error) {
    output = `${error.stdout ?? ''}${error.stderr ?? ''}`;
    exitCode = error.status ?? 1;
  }
  // surefire 的汇总行在最后，单独摘出来，审查单本身就能证明绿没绿
  const summaries = [...output.matchAll(/Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+/g)];
  const summary = summaries.length > 0 ? summaries[summaries.length - 1][0] : '（没有找到 Tests run 汇总行）';
  evidence += `\n\nmvn test：${summary}；退出码 ${exitCode}`;
  evidence += `\n\nmvn test 尾部：\n${exitCode === 0 ? output.slice(-4000) : output.slice(-6000)}`;
}

const date = new Date().toISOString().slice(0, 10);
const name = `${date}-${task}`;
const outDir = join(root, 'docs', 'reviews');
if (!existsSync(outDir)) mkdirSync(outDir, { recursive: true });

const content = [
  `# 审查单：${task}`,
  '',
  `- 生成时间：${new Date().toLocaleString('zh-CN', { hour12: false })}`,
  `- 基线：${base ?? 'HEAD（工作区改动）'}`,
  `- 仓库：${root}`,
  '',
  section('需求', requirement),
  section('改动摘要', stat),
  section('证据', evidence),
  section('相关约束', '底线见 CLAUDE.md「架构不变量」，核对清单见 docs/REVIEW.md。只判断本次改动是否违反其中与改动相关的条目。'),
  section('审查要求', '按 docs/REVIEW.md 的输出格式与五条硬规则一次性给出结论。自己跑 git diff 核对，不轻信本单摘要。'),
  section('完整 diff', diff ? '```diff\n' + diff + '\n```' : '（无改动）'),
].join('\n');

const outFile = join(outDir, `${name}.md`);
writeFileSync(outFile, content, 'utf8');
console.log(outFile);
