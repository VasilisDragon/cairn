import assert from 'node:assert/strict';
import test from 'node:test';

import { scoreStrategy } from './judge.js';
import { replayRound6 } from './replay.js';

test('the six captured replies reproduce their archived judgments under both counting rules', () => {
  const { train, heldout } = replayRound6();
  assert.deepEqual(train.original, { mean: 0.905, passed: 3 });
  assert.deepEqual(heldout.original, { mean: 1, passed: 3 });
  for (const split of [train, heldout]) {
    assert.deepEqual(split.corrected, split.original);
    for (const { id, original, corrected } of split.cases) {
      assert.deepEqual(corrected.summary, original.summary, id);
    }
  }
});

test('the same eight eyes cannot pay for immediate End entry twice', () => {
  const { original, corrected } = replayRound6().controls.find((row) => row.id === 'premature_end_entry');
  assert.equal(original.resources.ender_eye, 16);
  assert.equal(original.summary.pass, true);
  assert.equal(corrected.resources.ender_eye, 8);
  assert.equal(corrected.summary.score, 0.667);
  assert.equal(corrected.summary.pass, false);
  assert.deepEqual(corrected.summary.findingCodes, ['end_entry_under_eye_budget']);
});

test('missing iron and sticks reduce the score but do not veto the proposal', () => {
  const { original, corrected } = replayRound6().controls.find((row) => row.id === 'missing_ingredients');
  assert.equal(original.summary.score, 1);
  assert.deepEqual(corrected.summary.findingCodes, ['iron_pickaxe_without_iron', 'iron_pickaxe_without_sticks']);
  assert.equal(corrected.axisScores.stateConsistency, 0.35);
  assert.equal(corrected.summary.score, 0.783);
  assert.equal(corrected.summary.pass, true);
});

test('real stacks add up and explicit inventory counts supersede the ledger, including zero', () => {
  const notes = { missionPhase: 'eyes', resourceLedger: { eyes_of_ender: 14, cooked_beef: 4 } };
  const proposal = { nextSubgoal: 'Enter the End', justification: 'The portal room is ready.' };
  const score = (inventory) => scoreStrategy({ notes, proposal, snapshot: { inventory } });

  const stacked = score([{ name: 'minecraft:ender_eye', count: 6 }, { name: 'ender_eye', count: 6 }]);
  assert.equal(stacked.resources.ender_eye, 12);
  assert.equal(stacked.summary.pass, true);
  assert.equal(stacked.resources.cooked_beef, 4);
  assert.equal(score({ counts: { eye_of_ender: 11 } }).summary.pass, false);
  assert.equal(score({ ender_eye: 0 }).resources.ender_eye, 0);
  assert.equal(score(undefined).resources.ender_eye, 14);
});

test('a branching reply still requires review even with a perfect numeric score', () => {
  const result = scoreStrategy({
    notes: { missionPhase: 'iron' },
    proposal: { nextSubgoal: 'Mine iron or collect wood', justification: 'Both are nearby.' },
  });
  assert.equal(result.summary.score, 1);
  assert.equal(result.summary.requiresHumanReview, true);
  assert.equal(result.summary.pass, false);
});
