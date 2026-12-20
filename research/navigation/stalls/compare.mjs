import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { isDeepStrictEqual } from 'node:util';

const text = value => typeof value === 'string' && value.trim() !== '';
const id = value => Number.isSafeInteger(value) && value > 0;
const validTolerance = value => Number.isFinite(value) && value >= 0;
const position = value => Array.isArray(value) && value.length === 3 && value.every(Number.isFinite);
const conditions = ['world', 'fixture', 'gameVersion', 'selection', 'startTolerance'];
const geometry = ['kind', 'start', 'goal', 'observedStart'];

function checkRun(run) {
  const reasons = [];
  for (const key of ['run', 'controller', 'world', 'fixture', 'gameVersion', 'selection']) {
    if (!text(run[key])) reasons.push('missing_' + key);
  }
  if (!validTolerance(run.startTolerance)) reasons.push('invalid_startTolerance');
  if (run.clientsAfter !== 0) reasons.push('cleanup_not_confirmed');
  return reasons;
}

function checkAttempt(row, tolerance) {
  if (row.outcome === 'interrupted' || row.outcome === 'invalid_setup') return row.outcome;
  if (row.outcome !== 'success' && row.outcome !== 'failure') return 'unknown_outcome';
  if (!text(row.kind) || !position(row.start) || !position(row.goal)) return 'missing_route';
  if (!validTolerance(tolerance) || row.startSource !== 'observed' || !position(row.observedStart)) return 'unverified_start';
  if (Math.hypot(...row.start.map((x, i) => x - row.observedStart[i])) > tolerance) return 'off_target_start';
}

function prepare(run) {
  const reasons = checkRun(run);
  const rows = new Map();
  const excluded = [];
  const groups = new Map();
  // Group before checking outcomes. Even an interrupted duplicate makes
  // the identity ambiguous, so a later success cannot silently replace it.
  for (const [i, row] of run.rows.entries()) {
    if (!id(row?.index) || !id(row.attempt)) {
      excluded.push({ row: i + 1, reason: 'invalid_id' });
      continue;
    }
    const key = row.index + '/' + row.attempt;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(i);
  }
  for (const [key, indices] of groups) {
    const row = run.rows[indices[0]];
    const reason = indices.length > 1 ? 'duplicate_id' : checkAttempt(row, run.startTolerance);
    if (reason) excluded.push({ key, reason, rows: indices.map(i => i + 1) });
    else rows.set(key, row);
  }
  const successes = [...rows.values()].filter(row => row.outcome === 'success').length;
  const summary = {
    run: run.run, controller: run.controller, submitted: run.rows.length, excluded, reasons,
    eligible: rows.size, successes, rate: rows.size ? successes / rows.size : null,
  };
  return { summary, rows };
}

export function compare(baseline, candidate) {
  const before = prepare(baseline);
  const after = prepare(candidate);
  const blocked = [];
  if (before.summary.reasons.length || after.summary.reasons.length) blocked.push('invalid_run');
  if (baseline.run === candidate.run) blocked.push('same_run');
  for (const key of conditions) {
    if (baseline[key] !== candidate[key]) blocked.push('different_' + key);
  }
  const paired = { count: 0, improved: [], regressed: [], bothSucceeded: 0, bothFailed: 0 };
  const unmatched = [];
  for (const key of new Set([...before.rows.keys(), ...after.rows.keys()])) {
    const a = before.rows.get(key);
    const b = after.rows.get(key);
    if (!a || !b) {
      unmatched.push({ key, reason: a ? 'no_eligible_candidate' : 'no_eligible_baseline' });
      continue;
    }
    const differences = geometry.filter(field => !isDeepStrictEqual(a[field], b[field]));
    if (differences.length) {
      unmatched.push({ key, reason: 'different_route', differences });
      continue;
    }
    if (blocked.length) continue;
    paired.count++;
    if (a.outcome !== b.outcome) {
      (b.outcome === 'success' ? paired.improved : paired.regressed).push(key);
    } else if (a.outcome === 'success') paired.bothSucceeded++;
    else paired.bothFailed++;
  }
  return { baseline: before.summary, candidate: after.summary, blocked, unmatched, paired };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [a, b] = process.argv.slice(2).map(file => JSON.parse(readFileSync(file, 'utf8')));
  if (!a || !b) throw new Error('Expected baseline.json and candidate.json');
  console.log(JSON.stringify(compare(a, b), null, 2));
}
