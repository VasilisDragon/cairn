import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { compare } from './compare.mjs';
import { diagnose } from './diagnose.mjs';

test('all recorded run-10 failures agree with the campaign table', () => {
  const read = file => readFileSync(new URL(file, import.meta.url), 'utf8');
  const records = JSON.parse(read('run-10.json'));
  const [, ...lines] = read('../attempts.csv').trim().split(/\r?\n/);
  const attempts = lines.map(line => line.split(',')).filter(r => r[0] === 'run-10' && r[4] === 'failure');
  assert.deepEqual(records.map(r => r.index), attempts.map(r => Number(r[1])));
  const labels = [];
  for (const [i, row] of records.entries()) {
    assert.equal(row.failureMode, attempts[i][5]);
    assert.equal(row.finalDistance, Number(attempts[i][7]));
    assert.equal(row.probeFound, attempts[i][14] === 'yes');
    const { movement, terrain, metrics } = diagnose(row);
    if (row.failureMode === 'no_path') {
      assert.equal(movement, null);
      assert.equal(terrain.source, 'reject_counts');
      labels.push(terrain.label);
    } else {
      assert.equal(attempts[i][8], '240');
      assert.equal(row.samples.reduce((sum, s) => sum + s.repeat, 0), 80);
      assert.equal(row.samples.at(-1).distance, row.finalDistance);
      assert.equal(metrics.samples, 80);
      assert.equal(movement, 'waypoint_boundary');
      assert.equal(terrain, null);
    }
  }
  assert.equal(records.length, 13);
  assert.deepEqual(labels, ['deep_drop', 'high_rise', 'high_rise', 'high_rise']);
});

// All remaining cases are synthetic controls.
const frame = { x: 0, z: 0, distance: 5, yaw: 0, onGround: true, pushing: true, jump: false };
const stuck = {
  failureMode: 'stuck', routeLength: 8, arriveEpsilon: 0.8, finalDistance: 5,
  waypointIndex: 2, waypointDistance: 1.4, samples: [{ ...frame, repeat: 80 }],
};
const movement = changes => diagnose({ ...stuck, ...changes }).movement;

test('movement priority distinguishes a waypoint boundary, a jump loop and a wedge', () => {
  const samples = [{ ...frame, jump: true, onGround: false, repeat: 80 }];
  assert.equal(movement({ finalDistance: 0.93 }), 'near_goal_miss');
  assert.equal(movement({ samples, waypointDistance: 0.800003 }), 'waypoint_boundary');
  assert.equal(movement({ samples, waypointDistance: 0.79 }), 'airborne_loop');
  assert.equal(movement({ waypointDistance: 0.8, waypointIndex: 8 }), 'pushing_wedge');
  assert.equal(movement({ samples: [{ ...frame, x: 20 }, ...stuck.samples] }), 'pushing_wedge');
});

test('distance reversals, net progress and wrapped yaw distinguish other stalls', () => {
  const samples = Array.from({ length: 12 }, (_, i) => ({ ...frame, distance: 5 + (i % 2) }));
  assert.equal(movement({ samples }), 'oscillation');
  assert.equal(movement({
    failureMode: 'timeout', finalDistance: 3, samples: [frame, { ...frame, x: 2, distance: 3 }],
  }), 'still_progressing');
  const turn = yaw => ({ ...frame, yaw, pushing: false });
  assert.equal(movement({ samples: [turn(179), turn(-179)] }), 'plateau');
  assert.equal(movement({ samples: [turn(0), turn(90)] }), 'look_churn');
});

test('a probe cannot prove execution and missing measurements never become zeros', () => {
  assert.equal(movement({ probeFound: true, routeLength: 0 }), 'missing_route');
  assert.equal(movement({ probeFound: true, routeLength: null }), 'unknown_route');
  assert.equal(movement({ samples: [frame] }), 'insufficient_evidence');
  for (const value of [null, '', ' ', false, undefined]) {
    assert.equal(movement({ finalDistance: value }), 'insufficient_evidence');
    const { metrics, movement: label } = diagnose({
      ...stuck, samples: [frame, { ...frame, x: value, distance: value, yaw: value, onGround: null }],
    });
    assert.equal(label, 'insufficient_evidence');
    for (const key of ['displacement', 'progress', 'meanTurn', 'airborneRatio']) assert.equal(metrics[key], null);
  }
});

test('terrain evidence distinguishes probe disagreements from rejected edges', () => {
  const ahead = { step: 1, feetSolid: true, walkable: true };
  const current = { feetY: 64, surfaceY: 66, headSolid: true };
  const terrain = probe => diagnose({ ...stuck, probe }).terrain;
  assert.deepEqual(terrain({ ahead }), { label: 'step_up', source: 'ahead' });
  assert.deepEqual(terrain({ current, ahead }), { label: 'perception_mismatch', source: 'current' });
  assert.equal(terrain({ ahead: { ...ahead, headSolid: true } }).label, 'perception_mismatch');
  assert.equal(terrain({ current: { ...current, feetY: null } }), null);
  const failed = { failureMode: 'no_path', routeCategory: 'multi_block_elevation', probe: { current } };
  assert.deepEqual(diagnose({ ...failed, rejectSamples: [{ fromY: 64, toY: 66 }] }).terrain,
    { label: 'high_rise', source: 'reject_sample' });
  assert.equal(diagnose({ ...failed, probe: null, rejectSamples: [{ fromY: 64, toY: '' }] }).terrain, null);
});

const route = {
  index: 1, attempt: 1, kind: 'short', start: [0, 64, 0], goal: [4, 64, 0],
  startSource: 'observed', observedStart: [0, 64, 0], outcome: 'failure',
};
const pass = { ...route, outcome: 'success' };
const baseline = {
  run: 'a', controller: 'old', world: 'A', fixture: 'reset-1', gameVersion: '1.21.4',
  selection: 'all', startTolerance: 1, clientsAfter: 0, rows: [route],
};
const candidate = { ...baseline, run: 'b', controller: 'new', rows: [pass] };

test('pairs use both index and attempt, with a separate overall denominator', () => {
  const result = compare(
    { ...baseline, rows: [route, { ...pass, attempt: 2 }] },
    { ...candidate, rows: [{ ...route, attempt: 2 }, pass, { ...pass, index: 2 }] },
  );
  assert.equal(result.candidate.rate, 2 / 3);
  assert.equal(result.paired.count, 2);
  assert.deepEqual(result.paired.improved, ['1/1']);
  assert.deepEqual(result.paired.regressed, ['1/2']);
  assert.deepEqual(result.unmatched, [{ key: '2/1', reason: 'no_eligible_baseline' }]);
});

test('duplicates on either side and invalid attempts cannot manufacture a flip', () => {
  for (const rows of [[route, pass], [pass, route]]) {
    for (const result of [compare({ ...baseline, rows }, candidate), compare(baseline, { ...candidate, rows })]) {
      assert.equal(result.paired.count, 0);
      assert.equal(result.unmatched.length, 1);
    }
  }
  for (const change of [
    { index: '' }, { attempt: null }, { attempt: 1.5 }, { kind: '' }, { goal: [4, null, 0] },
    { startSource: 'probe' }, { observedStart: [0, 66, 0] }, { observedStart: undefined },
    { outcome: 'invalid_setup' }, { outcome: 'interrupted' }, { outcome: null },
  ]) {
    const result = compare(baseline, { ...candidate, rows: [{ ...pass, ...change }] });
    assert.equal(result.candidate.rate, null);
    assert.equal(result.candidate.excluded.length, 1);
    assert.equal(result.paired.count, 0);
  }
});

test('even eligible cases require identical geometry and observed starts', () => {
  for (const change of [{ kind: 'long' }, { start: [0, 64, 1] }, { observedStart: [0.1, 64, 0] }, { goal: [4, 65, 0] }]) {
    const result = compare(baseline, { ...candidate, rows: [{ ...pass, ...change }] });
    assert.equal(result.candidate.rate, 1);
    assert.deepEqual(result.unmatched[0].differences, Object.keys(change));
    assert.deepEqual(result.paired.improved, []);
  }
});

test('a missing cleanup reading, repeated run or changed setup blocks the comparison', () => {
  for (const change of [
    { clientsAfter: null }, { clientsAfter: '' }, { clientsAfter: 1 }, { run: 'a' },
    { world: 'B' }, { fixture: '' }, { gameVersion: '1.21.5' }, { selection: 'short' }, { startTolerance: 2 },
  ]) {
    const result = compare(baseline, { ...candidate, ...change });
    assert.ok(result.blocked.length);
    assert.equal(result.paired.count, 0);
  }
});
