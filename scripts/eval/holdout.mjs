import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { join } from 'node:path';

const execute = promisify(execFile);

export function holdoutTools(directory, artifacts) {
  const classpath = process.env.EVAL_JAVA_CP;
  if (!classpath) throw new Error('留出题需要 EVAL_JAVA_CP，见 docs/EVALS.md');
  const browserEnv = Object.fromEntries(Object.entries(process.env).filter(([key]) =>
    !/^(?:ONETOALL_|DASHSCOPE_|EVAL_(?:ACCOUNT|PASSWORD))/.test(key)));

  async function java(file, args, env) {
    try {
      const { stdout } = await execute('java',
        ['-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8', '-cp', classpath, join(directory, file), ...args],
        { env, timeout: 120_000, maxBuffer: 512 * 1024 });
      return JSON.parse(stdout.trim().split(/\r?\n/).at(-1));
    } catch (error) {
      // execFile 的错误消息会包含完整命令，其中可能有签名预览地址。
      const detail = String(error.stderr ?? '').trim().split(/\r?\n/)[0]
        .replace(/https?:\/\/[^\s"']+/g, '<地址>');
      throw new Error(`${file} 执行失败${detail ? `：${detail.slice(0, 300)}` : ''}`);
    }
  }

  function browser(spec, phase, url) {
    const site = new URL(url);
    if (!['http:', 'https:'].includes(site.protocol) || site.username || site.password
        || !/^\/(?:preview|apps)\//.test(site.pathname) || !site.pathname.endsWith('/')) {
      throw new Error('评测地址不是有效的预览或发布页');
    }
    return java('HoldoutBrowser.java', [spec.id, phase, site.href, artifacts], browserEnv);
  }

  function costs(appIds) {
    return java('HoldoutCost.java', appIds.map(String), process.env);
  }

  return { browser, costs };
}

export function classify(phase) {
  const checks = phase.independentChecks ?? [];
  const auto = phase.task?.acceptanceChecks ?? [];
  const independent = checks.some(check => check.status === 'FAILED') ? 'FAILED'
    : checks.length && checks.every(check => check.status === 'PASSED') ? 'PASSED' : 'UNVERIFIED';
  const automatic = auto.some(check => check.status === 'FAILED') ? 'FAILED'
    : auto.length && auto.every(check => check.status === 'PASSED') ? 'PASSED' : 'UNVERIFIED';
  const comparison = independent === 'FAILED' && automatic === 'PASSED' ? 'FALSE_PASS'
    : independent === 'PASSED' && automatic === 'FAILED' ? 'FALSE_FAIL'
    : independent === 'UNVERIFIED' || automatic === 'UNVERIFIED' ? 'UNVERIFIED' : 'AGREE';
  return { independent, automatic, comparison };
}

export function summarizeHoldout(rows, ledger) {
  const qualified = rows.filter(row => row.phases.length === row.expectedPhases
    && row.phases.every(phase => phase.independent === 'PASSED')).length;
  const phases = rows.flatMap(row => row.phases);
  const metrics = { cases: rows.length, qualified, phases: phases.length,
    plannedPhases: rows.reduce((sum, row) => sum + row.expectedPhases, 0),
    producedPhases: phases.filter(phase => phase.task?.status === 'succeeded').length,
    independentlyCheckedPhases: phases.filter(phase => phase.independent !== 'UNVERIFIED').length };
  for (const label of ['FALSE_PASS', 'FALSE_FAIL', 'UNVERIFIED', 'AGREE']) {
    metrics[label] = phases.filter(phase => phase.comparison === label).length;
  }
  if (!ledger) return metrics;
  const totals = Object.values(ledger);
  const confirmedNano = totals.reduce((sum, value) => sum + value.confirmedNano, 0);
  const reservedNano = totals.reduce((sum, value) => sum + value.reservedNano, 0);
  const unknownCalls = totals.reduce((sum, value) => sum + value.unknownCalls, 0);
  return { ...metrics, confirmedNano, reservedNano, unknownCalls,
    confirmedNanoPerQualified: qualified ? confirmedNano / qualified : null };
}
