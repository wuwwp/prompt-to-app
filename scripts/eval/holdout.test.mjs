import assert from 'node:assert/strict';
import test from 'node:test';
import { classify, summarizeHoldout } from './holdout.mjs';

const checks = (...statuses) => statuses.map(status => ({ status }));

test('compares verdicts only when both sides made a determination', () => {
  assert.equal(classify({
    independentChecks: checks('PASSED', 'FAILED'), task: { acceptanceChecks: checks('PASSED') },
  }).comparison, 'FALSE_PASS');
  assert.equal(classify({
    independentChecks: checks('PASSED', 'PASSED'), task: { acceptanceChecks: checks('FAILED', 'UNVERIFIED') },
  }).comparison, 'FALSE_FAIL');
  assert.equal(classify({
    independentChecks: checks('PASSED'), task: { acceptanceChecks: checks('PASSED', 'UNVERIFIED') },
  }).comparison, 'UNVERIFIED');
  assert.equal(classify({ task: { status: 'failed' } }).independent, 'UNVERIFIED');
});

test('includes failed attempts in cost while requiring all phases for qualification', () => {
  const passed = { independent: 'PASSED', comparison: 'AGREE', task: { status: 'succeeded' } };
  const rows = [{ expectedPhases: 1, phases: [passed] }, { expectedPhases: 2, phases: [passed] }];
  const totals = summarizeHoldout(rows, {
    '1': { confirmedNano: 80, reservedNano: 0, unknownCalls: 0 },
    '2': { confirmedNano: 20, reservedNano: 700, unknownCalls: 1 },
  });
  assert.equal(totals.qualified, 1);
  assert.equal(totals.plannedPhases, 3);
  assert.equal(totals.producedPhases, 2);
  assert.equal(totals.confirmedNanoPerQualified, 100);
  assert.equal(totals.reservedNano, 700);
  assert.equal(totals.unknownCalls, 1);
  assert.equal(summarizeHoldout([], {}).confirmedNanoPerQualified, null);
});
