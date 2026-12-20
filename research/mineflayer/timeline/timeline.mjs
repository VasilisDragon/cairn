import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

// The published tables use unquoted scalars. Reject ambiguous column boundaries.
export function rows(file, trace) {
  const text = readFileSync(new URL(file, import.meta.url), 'utf8');
  if (text.includes('"')) throw new Error(`Unexpected quoting in ${file}`);
  const [header, ...lines] = text.trimEnd().split(/\r?\n/);
  const keys = header.split(',');
  return lines.map(line => {
    const cells = line.split(',');
    if (cells.length !== keys.length) throw new Error(`Bad row in ${file}`);
    return Object.fromEntries(keys.map((key, i) => [key, cells[i]]));
  }).filter(row => row.trace === trace);
}

export function readMission(trace) {
  const outcomes = rows('outcomes.csv', trace);
  if (outcomes.length !== 1) throw new Error(`Expected one outcome for ${trace}`);
  const server = rows('../pickaxe-events.csv', trace);
  const [phase] = rows('../phase7.csv', trace);
  // The pickaxe totals refer to a single snapshot, without a craft timestamp.
  if (phase?.server_pickaxes) {
    const snapshots = server.filter(row => row.event === 'snapshot');
    if (snapshots.length !== 1) throw new Error('Ambiguous pickaxe inventory');
    Object.assign(snapshots[0], { material: 'iron_pickaxe', count: phase.server_pickaxes });
  }
  return {
    outcome: outcomes[0],
    observations: [...server, ...rows('observations.csv', trace)],
    skills: rows('skills.csv', trace),
  };
}

function integer(value) {
  if (value == null || value === '') return null;
  if (!['number', 'string'].includes(typeof value) || !/^\d+$/.test(String(value)) || !Number.isSafeInteger(Number(value))) {
    throw new Error(`Expected a non-negative integer, got ${value}`);
  }
  return Number(value);
}

function flag(value) {
  const n = integer(value);
  if (n > 1) throw new Error('Expected 0, 1 or a blank');
  return n === null ? null : n === 1;
}

// A gap between two samples and the time from the last sample to closure
// answer different questions. Neither is defined without both endpoints.
function gaps(samples, endMs) {
  let maxMs = null;
  for (let i = 1; i < samples.length; i++) {
    maxMs = Math.max(maxMs ?? 0, samples[i].ms - samples[i - 1].ms);
  }
  const lastMs = samples.at(-1)?.ms ?? null;
  const tailMs = endMs === null || lastMs === null ? null : endMs - lastMs;
  return { samples: samples.length, lastMs, maxMs, tailMs };
}

const progress = new Set([
  'arena_reset', 'assertion', 'block_break', 'block_place', 'bot_damage', 'bot_death',
  'bot_move', 'bot_respawn', 'item_drop', 'item_pickup', 'snapshot', 'tagged_hostile_damage',
  'tagged_hostile_death', 'tagged_hostile_despawn', 'tagged_hostile_explode', 'tagged_hostile_spawn',
]);

export function joinTimeline({ outcome, observations, skills }, warnMs = 45_000) {
  const { trace } = outcome;
  if (!trace || [...observations, ...skills].some(row => row.trace !== trace)) {
    throw new Error('Join one trace at a time');
  }
  if (!Number.isSafeInteger(warnMs) || warnMs <= 0) throw new Error('Expected a positive warning interval');

  const events = [];
  const untimed = [];
  function add(ms, data) {
    (ms === null ? untimed : events).push({ ms, ...data });
  }
  for (const { elapsed_ms, source = 'server', event, material, count } of observations) {
    add(integer(elapsed_ms), { source, event, material: material || null, count: integer(count) });
  }
  const results = { succeeded: 0, failed: 0, preempted: 0 };
  for (const [i, row] of skills.entries()) {
    const start = integer(row.start_ms);
    const end = integer(row.end_ms);
    if (start !== null && end !== null && end < start) throw new Error('Skill ends before it starts');
    if (!Object.hasOwn(results, row.result)) throw new Error('Unknown skill result');
    results[row.result]++;
    const skill = { source: 'skill', invocation: i + 1, skill: row.skill };
    add(start, { ...skill, event: 'start' });
    add(end, { ...skill, event: row.result, detail: row.detail });
  }
  const timedOut = flag(outcome.timed_out);
  const controllerOk = flag(outcome.controller_ok);
  add(integer(outcome.terminal_ms), { source: 'report', event: outcome.terminal, controllerOk });
  events.sort((a, b) => a.ms - b.ms);

  const server = events.filter(row => row.source === 'server');
  const startMs = server.find(row => row.event === 'scenario_start')?.ms ?? null;
  const endMs = server.find(row => row.event === 'scenario_end')?.ms ?? null;
  if (server.filter(row => row.event === 'scenario_start').length > 1 ||
      server.filter(row => row.event === 'scenario_end').length > 1 ||
      (endMs !== null && endMs < server.at(-1).ms) ||
      (startMs !== null && startMs > server[0].ms)) throw new Error('Inconsistent server boundaries');
  const movement = gaps(server.filter(row => row.event === 'bot_move'), endMs);
  const activity = gaps(server.filter(row => progress.has(row.event)), endMs);
  const durationMs = startMs === null || endMs === null ? null : endMs - startMs;
  const warnings = timedOut ? ['timeout'] : [];
  for (const [name, { maxMs, tailMs }] of Object.entries({ movement, activity })) {
    if (maxMs >= warnMs) warnings.push(`${name} gap ${maxMs} ms`);
    if (tailMs >= warnMs) warnings.push(`${name} gap to close ${tailMs} ms`);
  }
  return {
    trace, startMs, endMs, durationMs, timedOut, controllerOk, terminal: outcome.terminal,
    results, queueFailures: integer(outcome.queue_failures),
    movement, activity, warnMs, warnings, untimed, events,
  };
}

if (process.argv[1] && pathToFileURL(process.argv[1]).href === import.meta.url) {
  const { events, ...summary } = joinTimeline(readMission(process.argv[2] || 'T100'));
  if (process.argv.includes('--events')) summary.events = events;
  console.log(JSON.stringify(summary, null, 2));
}
