import assert from 'node:assert/strict';
import test from 'node:test';

import { scoreStrategy } from '../judge.js';
import { example, replay, summarize } from './replay.js';

test('replenishing the reserve restores the detour, even after another sighting', () => {
  const { recentJournal } = summarize(replay(example));
  const [search, seen, blocked, short, restocked] = recentJournal;
  assert.match(search.nextSubgoal, /Locate/);
  assert.match(seen.nextSubgoal, /east passage/);
  assert.match(blocked.nextSubgoal, /another approach/);
  assert.match(short.nextSubgoal, /4 short/);
  assert.equal(restocked.nextSubgoal, blocked.nextSubgoal);

  const repeated = replay([{ type: 'room_seen' }], replay(example));
  assert.equal(summarize(repeated).nextSubgoal, blocked.nextSubgoal);
  assert.equal(summarize(replay([{ type: 'passage_clear' }], repeated)).nextSubgoal, seen.nextSubgoal);
});

test('each inventory observation replaces the old count, including an explicit zero', () => {
  const before = replay(example);
  for (const [item, count] of [['eye_of_ender', 8], ['minecraft:ender_eye', 0], ['ender_eyes', 12]]) {
    const notes = summarize(replay([{ type: 'inventory', item, count }], before));
    assert.deepEqual(notes.resourceLedger, { ender_eye: count });
    const verdict = scoreStrategy({
      notes,
      snapshot: { inventory: { [item]: count } },
      proposal: { nextSubgoal: 'Enter the End', justification: 'We have enough eyes.' },
    });
    assert.equal(verdict.resources.ender_eye, count);
    assert.equal(verdict.summary.pass, count >= 12);
  }
  assert.equal(before.state.resourceLedger.ender_eye, 12);
});

test('decision 121 survives a JSON round trip and the blocker outlives its journal entry', () => {
  const roundTrip = (value) => JSON.parse(JSON.stringify(value));
  const counts = Array.from({ length: 117 }, (_, count) => ({ type: 'inventory', item: 'ender_eye', count }));
  const events = [...example.slice(0, 3), ...counts, example[3]];
  const first = roundTrip(replay(events));
  assert.equal(first.journal.length, 120);
  assert.equal(first.journal[0].trigger, 'room_seen');
  assert.equal(first.journal.at(-1).eyes, 8);

  const more = [{ ...example[0], count: 10 }, example[4]];
  const resumed = roundTrip(replay(more, first));
  assert.equal(resumed.journal.length, 120);
  assert.ok(resumed.journal.every(entry => entry.trigger === 'inventory'));
  assert.deepEqual(summarize(resumed).recentJournal.map(row => row.eyes), [110, 111, 112, 113, 114, 115, 116, 8, 10, 12]);
  assert.match(summarize(resumed).nextSubgoal, /another approach/);
  assert.deepEqual(resumed, replay([...events, ...more]));
});

test('invalid observations and damaged checkpoints fail visibly without advancing the input run', () => {
  const before = replay(example);
  for (const event of [null, { type: 'unknown' }, { ...example[0], count: -1 }, { ...example[0], item: 'ender_pearl' }]) {
    assert.throws(() => replay([{ type: 'passage_clear' }, event], before), TypeError);
  }
  assert.throws(() => replay([], { ...before, journal: [null] }), /journal/);
  assert.throws(() => replay([], { ...before, state: {} }), /state/);
  assert.deepEqual(before, replay(example));
});
