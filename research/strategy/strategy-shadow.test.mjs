import assert from 'node:assert/strict';
import test from 'node:test';

import { publicEnvelope } from './example-envelope.js';
import { createStrategyShadow } from './strategy-shadow.js';

function reply(choiceId = 'c1') {
  return { content: JSON.stringify({ choiceId, justification: 'Private model response.' }) };
}

test('a delayed disagreement belongs to the original decision and cannot change it', async () => {
  const delayed = Promise.withResolvers();
  let calls = 0;
  const shadow = createStrategyShadow({
    complete: () => { calls++; return delayed.promise; },
  });
  const envelope = publicEnvelope();
  const original = structuredClone(envelope);
  assert.equal(shadow.observe(envelope), true);
  assert.equal(calls, 0);
  assert.equal(shadow.observe(envelope), false);
  assert.deepEqual(envelope, original);
  envelope.publicPayload.deterministicBestChoiceId = 'c1';
  envelope.publicPayload.choices.pop();
  delayed.resolve(reply());
  await shadow.whenIdle();
  assert.equal(calls, 1);
  assert.deepEqual(shadow.report().journal, [{
    revision: 1, trigger: 'run_start', deterministicBestChoiceId: 'c0', choiceId: 'c1', wouldOverride: true,
  }]);
});

test('only the newest highest-priority pending observation survives a burst', async () => {
  const shadow = createStrategyShadow({ complete: () => reply() });
  const offer = (id, type) => shadow.observe(publicEnvelope(id, 1, { trigger: { type } }));
  offer('e1', 'run_start');
  offer('e2', 'phase_transition');
  offer('e3', 'material_discovery_change');
  offer('e4', 'repeated_failure');
  offer('e5', 'material_discovery_change');
  await shadow.whenIdle();
  assert.deepEqual(shadow.report().journal.map((row) => row.revision), [1, 5]);
  assert.equal(shadow.report().counts.coalesced, 3);
});

test('invalid options, invented choices and provider failures never count as agreements', async () => {
  const results = [reply('c7'), { content: 'Private malformed response.' }];
  const shadow = createStrategyShadow({
    complete: () => {
      if (results.length) return results.shift();
      throw new Error('Private provider failure.');
    },
  });
  assert.equal(shadow.observe(publicEnvelope('e1', 1, { snapshot: {} })), false);
  for (const id of ['e1', 'e2', 'e3']) {
    shadow.observe(publicEnvelope(id));
    await shadow.whenIdle();
  }
  const result = shadow.report();
  assert.equal(result.counts.invalidReply, 2);
  assert.equal(result.counts.providerError, 1);
  assert.deepEqual(result.journal, []);
  assert.doesNotMatch(JSON.stringify(result), /Private/);
});

test('a timeout aborts the call and ignores late replies while the next comparison runs', async () => {
  const delayed = Promise.withResolvers();
  let first;
  const shadow = createStrategyShadow({
    timeoutMs: 10,
    complete: (_, { signal }) => {
      if (first) return reply('c0');
      first = signal;
      return delayed.promise;
    },
  });
  shadow.observe(publicEnvelope('e1'));
  shadow.observe(publicEnvelope('e2'));
  await shadow.whenIdle();
  delayed.resolve(reply('c1'));
  await delayed.promise;
  assert.equal(first.aborted, true);
  assert.equal(shadow.report().counts.timeout, 1);
  assert.deepEqual(shadow.report().journal.map((row) => row.revision), [2]);
});

test('the bounded journal resumes without replaying old decisions or retaining raw text', async () => {
  let saved = [];
  const store = { load: () => saved, save: (rows) => { saved = structuredClone(rows); } };
  const create = () => createStrategyShadow({ store, capacity: 2, complete: () => reply() });
  const first = create();
  first.observe(publicEnvelope('e1'));
  first.observe(publicEnvelope('e2', 2, { deterministicBestChoiceId: 'c1' }));
  await first.whenIdle();
  saved[1].comment = 'Private old text.';
  const next = create();
  next.observe(publicEnvelope('e2'));
  next.observe(publicEnvelope('e3'));
  await next.whenIdle();
  assert.deepEqual(saved.map((row) => [row.revision, row.wouldOverride]), [[2, false], [3, true]]);
  assert.deepEqual(next.report().journal, saved);
  assert.doesNotMatch(JSON.stringify(saved), /Private/);
});

test('failed reads and stalled saves preserve in-memory comparisons and stop further writes', async () => {
  for (const failure of ['load_failed', 'save_failed']) {
    let writes = 0;
    const shadow = createStrategyShadow({
      complete: () => reply(),
      timeoutMs: 10,
      store: {
        load() {
          if (failure === 'load_failed') throw new Error('Private read error.');
          return [];
        },
        save() {
          writes++;
          return new Promise(() => {});
        },
      },
    });
    shadow.observe(publicEnvelope('e1'));
    shadow.observe(publicEnvelope('e2'));
    await shadow.whenIdle();
    assert.equal(shadow.report().storeError, failure);
    assert.equal(shadow.report().journal.length, 2);
    assert.equal(writes, failure === 'load_failed' ? 0 : 1);
  }
});
