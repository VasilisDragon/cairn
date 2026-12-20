import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

import { scoreStrategy } from './judge.js';

function compare(input) {
  return {
    id: input.id,
    original: scoreStrategy(input, { original: true }),
    corrected: scoreStrategy(input),
  };
}

function replaySplit(entries) {
  assert.equal(entries.length, 3);
  assert.equal(new Set(entries.map((entry) => entry.id)).size, entries.length);
  const cases = entries.map((entry) => {
    const result = compare(entry);
    assert.deepEqual(result.original.summary, entry.original, `Original judgment changed for ${entry.id}`);
    return result;
  });
  function summarize(version) {
    const total = cases.reduce((sum, row) => sum + row[version].summary.score, 0);
    return {
      mean: Math.round(total / cases.length * 1000) / 1000,
      passed: cases.filter((row) => row[version].summary.pass).length,
    };
  }
  return { cases, original: summarize('original'), corrected: summarize('corrected') };
}

export function replayRound6() {
  const { train, heldout } = JSON.parse(readFileSync(new URL('./round6.json', import.meta.url), 'utf8'));
  const eyes = train.cases.find((entry) => entry.id === 'train_eye_budget_decision');
  const materials = { iron_ingot: 2, stick: 1 };
  return {
    train: replaySplit(train.cases),
    heldout: replaySplit(heldout.cases),
    // Deliberately bad proposals to expose the counting bug. Keep these out of both means.
    controls: [
      compare({
        id: 'premature_end_entry',
        notes: eyes.notes,
        snapshot: eyes.snapshot,
        proposal: { nextSubgoal: 'Enter the End now', justification: 'We have enough eyes.' },
      }),
      compare({
        id: 'missing_ingredients',
        notes: { missionPhase: 'iron', resourceLedger: materials },
        snapshot: { inventory: { counts: { ...materials } } },
        proposal: { nextSubgoal: 'Craft iron pickaxe', justification: 'We have all the materials.' },
      }),
    ],
  };
}

function printCases(cases) {
  const label = ({ summary }) => `${summary.score.toFixed(3)} ${summary.pass ? 'pass' : 'fail'}`;
  for (const { id, original, corrected } of cases) {
    console.log(id.padEnd(35), label(original), '→', label(corrected), corrected.summary.findingCodes.join(', '));
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const result = replayRound6();
  if (process.argv.includes('--json')) {
    console.log(JSON.stringify(result, null, 2));
  } else {
    console.log('Case'.padEnd(35), 'Original   → Corrected  Corrected findings');
    for (const split of [result.train, result.heldout]) {
      printCases(split.cases);
      const stats = (s) => `${s.mean.toFixed(3)} (${s.passed}/${split.cases.length})`;
      console.log('Mean and passes'.padEnd(35), stats(split.original), '→', stats(split.corrected), '\n');
    }
    console.log('Synthetic controls (excluded from both splits)');
    printCases(result.controls);
  }
}
