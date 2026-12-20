import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

// These exports contain unquoted scalar values. Fail on a format change
// instead of silently shifting columns in an evidence check.
function rows(file) {
  const text = readFileSync(new URL(file, import.meta.url), 'utf8');
  assert.doesNotMatch(text, /"/, file);
  const [header, ...lines] = text.trimEnd().split(/\r?\n/);
  const keys = header.split(',');
  return lines.map((line, i) => {
    const values = line.split(',');
    assert.equal(values.length, keys.length, `${file} line ${i + 2}`);
    return Object.fromEntries(keys.map((key, j) => [key, values[j]]));
  });
}

test('each advisor report has one server trace and a complete request sequence', () => {
  const traces = rows('mineflayer/traces.csv');
  const servers = new Set(traces.map(row => row.trace));
  assert.equal(servers.size, traces.length);
  const reports = rows('mineflayer/advisor.csv');
  const calls = new Map(reports.map(row => [row.trace, []]));
  assert.equal(calls.size, reports.length);
  for (const row of rows('mineflayer/advisor-calls.csv')) {
    assert.ok(calls.has(row.trace), `No report for ${row.trace}`);
    calls.get(row.trace).push(Number(row.call_no));
  }
  for (const { trace, call_records } of reports) {
    assert.ok(servers.has(trace), `No server log for ${trace}`);
    const expected = Array.from({ length: Number(call_records) }, (_, i) => i + 1);
    assert.deepEqual(calls.get(trace).sort((a, b) => a - b), expected, trace);
  }
  for (const file of ['mineflayer/phase7.csv', 'mineflayer/pickaxe-events.csv']) {
    for (const { trace } of rows(file)) assert.ok(calls.has(trace), `${file} ${trace}`);
  }
});

test('navigation comparisons include only attempts with a measured start', () => {
  const attempts = rows('navigation/attempts.csv');
  const measured = attempts.filter(row => row.start_offset !== '');
  assert.equal(measured.length, 400);
  for (const row of attempts) {
    const observed = ['near', 'far'].includes(row.start_evidence);
    assert.equal(observed, row.start_offset !== '', `${row.run} case ${row.case_index}`);
    if (observed) {
      assert.ok(Number.isFinite(Number(row.start_offset)));
      assert.equal(row.start_evidence, Number(row.start_offset) <= 5 ? 'near' : 'far');
    }
  }
  const distant = measured.filter(row => Number(row.start_offset) > 20);
  assert.equal(distant.length, 190);
  assert.ok(distant.every(row => row.outcome === 'failure'));
});

test('each Fabric cohort counts five distinct attempts, even when a step repeats', () => {
  const campaigns = rows('fabric/campaigns.csv');
  const cohorts = Map.groupBy(campaigns, row => row.cohort);
  assert.equal(cohorts.size, 6);
  for (const [cohort, attempts] of cohorts) {
    assert.deepEqual(attempts.map(row => Number(row.attempt)).sort(), [1, 2, 3, 4, 5], cohort);
  }
  const reached = key => campaigns.filter(row => {
    assert.match(row[key], /^\d+$/, `${row.cohort} attempt ${row.attempt} ${key}`);
    return Number(row[key]) > 0;
  }).length;
  assert.equal(reached('iron_selections'), 8);
  assert.equal(reached('crafted_iron_pickaxe'), 4);
  assert.equal(reached('mission_done'), 0);
});
