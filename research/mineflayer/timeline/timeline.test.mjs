import assert from 'node:assert/strict';
import test from 'node:test';
import { joinTimeline, readMission, rows } from './timeline.mjs';

test('recorded streams reconcile with the existing server and advisor tables', () => {
  for (const trace of ['T100', 'T101', 'T102', 'T158']) {
    const mission = readMission(trace);
    const run = joinTimeline(mission);
    const [log] = rows('../traces.csv', trace);
    const server = run.events.filter(e => e.source === 'server');
    assert.equal(run.startMs, 0);
    assert.equal(run.durationMs, Number(log.elapsed_ms));
    const { scenario, elapsed_ms, trace: id, ...counts } = log;
    for (const [name, count] of Object.entries(counts)) {
      assert.equal(server.filter(e => e.event === name).length, Number(count), `${trace} ${name}`);
    }
    assert.equal(server.length, 2 + Object.values(counts).reduce((n, count) => n + Number(count), 0));
    if (trace === 'T158') continue;

    const [advisor] = rows('../advisor.csv', trace);
    assert.equal(run.controllerOk, advisor.mission_ok === '' ? null : advisor.mission_ok === '1');
    assert.equal(run.terminal, advisor.terminal);
    assert.equal(run.results.preempted, Number(advisor.skill_preempted));
    assert.equal(run.results.failed + run.queueFailures, Number(advisor.failed_skill_count));
    assert.deepEqual(run.untimed.map(e => e.source), ['report']);
    assert.ok(mission.skills.every((s, i) => !i || Number(s.start_ms) >= Number(mission.skills[i - 1].end_ms)));
  }
});

test('seven failed invocations, seven queue notices and a pickaxe in inventory can coexist', () => {
  const run = joinTimeline(readMission('T100'));
  assert.equal(run.results.failed, 7);
  assert.equal(run.queueFailures, 7);
  assert.equal(run.controllerOk, false);
  assert.equal(run.activity.maxMs, 1_383_746);
  assert.equal(run.activity.tailMs, 294);
  const snapshot = run.events.find(e => e.event === 'snapshot');
  assert.equal(snapshot.material, 'iron_pickaxe');
  assert.equal(snapshot.count, 1);
  assert.ok(snapshot.ms > run.events.findLast(e => e.event === 'failed').ms);
});

test('a warning does not change a successful verdict, and a timeout cannot supply a missing one', () => {
  const pass = joinTimeline(readMission('T101'));
  assert.deepEqual(pass.warnings, ['movement gap to close 49541 ms']);
  assert.equal(pass.controllerOk, true);
  assert.deepEqual(pass.events.filter(e => e.ms === 99_479).map(e => e.event), ['succeeded', 'start']);
  const timeout = joinTimeline(readMission('T102'));
  assert.equal(timeout.timedOut, true);
  assert.equal(timeout.controllerOk, null);
  assert.equal(timeout.events.some(e => e.event === 'snapshot'), false);
  assert.equal(timeout.endMs, 1_800_033);
});

test('the prepared table was placed between inventory samples with no exact skill start', () => {
  const run = joinTimeline(readMission('T158'));
  const observed = run.events.filter(e => e.source === 'server' && e.material === 'crafting_table');
  assert.deepEqual(observed.map(e => [e.event, e.count]), [['snapshot', 1], ['block_place', null], ['snapshot', 0]]);
  assert.deepEqual(run.untimed.map(e => e.event), ['start']);
  assert.equal(run.movement.maxMs, null);
  assert.equal(run.activity.tailMs, 529);
  assert.equal(run.queueFailures, null);
});

test('synthetic gaps need actual endpoints and use an inclusive warning threshold', () => {
  const sample = (event, elapsed_ms) => ({ trace: 'X', event, elapsed_ms });
  const mission = {
    outcome: { trace: 'X', terminal: 'unreported' },
    observations: [sample('bot_move', 500), sample('block_break', 1200), sample('bot_move', 4000)],
    skills: [],
  };
  const open = joinTimeline(mission, 3500);
  assert.equal(open.movement.maxMs, 3500);
  assert.equal(open.activity.maxMs, 2800);
  assert.equal(open.durationMs, null);
  assert.equal(open.movement.tailMs, null);
  assert.deepEqual(open.warnings, ['movement gap 3500 ms']);
  mission.observations.push(sample('scenario_end', 8000));
  const closed = joinTimeline(mission);
  assert.equal(closed.startMs, null);
  assert.equal(closed.activity.tailMs, 4000);
  assert.equal(closed.controllerOk, null);
});

test('bad joins, malformed timestamps and contradictory boundaries fail explicitly', () => {
  const mission = readMission('T101');
  assert.throws(() => joinTimeline({ ...mission, skills: readMission('T100').skills }), /one trace/);
  assert.throws(() => readMission('unknown'), /one outcome/);
  mission.skills[0].end_ms = ' ';
  assert.throws(() => joinTimeline(mission), /integer/);
  mission.skills[0].end_ms = '0';
  assert.throws(() => joinTimeline(mission), /before/);
  mission.observations.push(mission.observations[0]);
  assert.throws(() => joinTimeline({ ...mission, skills: [] }), /boundaries/);
});
