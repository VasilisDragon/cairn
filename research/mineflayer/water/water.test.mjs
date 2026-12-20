import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

function rows(file) {
  const text = readFileSync(new URL(file, import.meta.url), 'utf8');
  assert.doesNotMatch(text, /"/, file);
  const [header, ...lines] = text.trimEnd().split(/\r?\n/);
  const columns = header.split(',');
  return lines.map(line => {
    const fields = line.split(',');
    assert.equal(fields.length, columns.length, line);
    return Object.fromEntries(columns.map((name, i) => [name, fields[i]]));
  });
}

const trials = rows('outcomes.csv');
const stalls = rows('stalls.csv');

test('the water trials match the server traces and keep escape evidence separate from cleanup', () => {
  const traces = rows('../traces.csv').filter(row => row.scenario.startsWith('live_water_escape_'));
  assert.equal(trials.length, 13);
  assert.deepEqual(trials.map(t => t.trace).sort(), traces.map(t => t.trace).sort());
  for (const t of trials) {
    const server = traces.find(row => row.trace === t.trace);
    assert.equal(server.scenario, 'live_water_escape_' + t.layout + '_fixture', t.trace);
    assert.equal(server.elapsed_ms, t.elapsed_ms, t.trace);
    assert.equal(t.fixture_ok, String(!t.failure), t.trace);
    assert.ok(Number(t.dry_checks) <= Number(t.escape_checks), t.trace);
    for (const cell of [t.dry_x, t.dry_y, t.dry_z]) {
      assert.equal(/^-?\d+$/.test(cell), Number(t.dry_checks) > 0, t.trace);
    }
    if (t.escape_checks === '0') assert.equal(t.min_health, '', t.trace);
  }

  const escaped = trials.filter(t => Number(t.dry_checks) > 0 && t.returned_normal === 'true');
  assert.equal(escaped.length, 9);
  assert.equal(trials.filter(t => t.fixture_ok === 'true').length, 7);
  const failed = escaped.filter(t => t.fixture_ok === 'false');
  assert.deepEqual(failed.map(t => [t.trace, t.final_sample, t.final_dry, t.fallback_swims]).sort(), [
    ['T168', 'cleanup', 'false', ''],
    ['T171', 'arena', 'true', '0'],
  ]);
});

test('compare motion and progress at each target stall in the recorded order', () => {
  const pending = Map.groupBy(stalls, row => row.trace);
  for (const t of trials) {
    const events = pending.get(t.trace) ?? [];
    assert.equal(events.length, Number(t.target_stalls), t.trace);
    events.forEach((event, i) => assert.equal(Number(event.stall), i + 1, t.trace));
    pending.delete(t.trace);
  }
  assert.equal(pending.size, 0);
  assert.equal(stalls.length, 8);
  for (const s of stalls) {
    for (const timer of ['unmoved_ms', 'no_progress_ms']) {
      assert.match(s[timer], /^\d+$/, s.trace);
      assert.ok(Number(s[timer]) < 2500 && Number(s['horizontal_' + timer]) >= 2500, s.trace);
    }
  }
});
