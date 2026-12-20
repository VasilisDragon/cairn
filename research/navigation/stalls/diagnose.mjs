import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const distance = value => Number.isFinite(value) && value >= 0;
const count = value => Number.isSafeInteger(value) && value >= 0;

function tail(samples) {
  if (!Array.isArray(samples)) return [];
  const window = [];
  for (const sample of samples.slice(-80)) {
    const n = sample?.repeat === undefined ? 1 : sample.repeat;
    if (!count(n) || n < 1 || n > 80) throw new RangeError('repeat must be 1 to 80');
    for (let i = 0; i < n; ++i) window.push(sample ?? {});
  }
  return window.slice(-80);
}

function measure(samples) {
  const first = samples[0];
  const last = samples.at(-1);
  const n = samples.length;
  // A gap in one series need not erase evidence from another series.
  const ratio = (key, value = true) => n && samples.every(s => typeof s[key] === 'boolean')
    ? samples.filter(s => s[key] === value).length / n : null;
  const metrics = {
    samples: n,
    pushRatio: ratio('pushing'),
    jumpRatio: ratio('jump'),
    airborneRatio: ratio('onGround', false),
    displacement: null, progress: null, range: null, reversals: null, meanTurn: null,
  };
  if (n < 2) return metrics;
  if ([first.x, last.x, first.z, last.z].every(Number.isFinite)) {
    metrics.displacement = Math.hypot(last.x - first.x, last.z - first.z);
  }
  if (samples.every(s => distance(s.distance))) {
    const d = samples.map(s => s.distance);
    metrics.progress = first.distance - last.distance;
    metrics.range = Math.max(...d) - Math.min(...d);
    metrics.reversals = 0;
    let sign = 0;
    for (let i = 1; i < n; i++) {
      const change = d[i] - d[i - 1];
      if (Math.abs(change) <= 0.05) continue;
      if (sign && Math.sign(change) !== sign) metrics.reversals++;
      sign = Math.sign(change);
    }
  }
  if (samples.every(s => Number.isFinite(s.yaw))) {
    let turn = 0;
    for (let i = 1; i < n; i++) {
      const arc = Math.abs(samples[i].yaw - samples[i - 1].yaw) % 360;
      turn += Math.min(arc, 360 - arc);
    }
    metrics.meanTurn = turn / (n - 1);
  }
  return metrics;
}

function movement(row, m) {
  const { arriveEpsilon: radius, finalDistance, waypointDistance, waypointIndex, routeLength } = row;
  if (!count(routeLength)) return 'unknown_route';
  if (routeLength === 0) return 'missing_route';
  if (!distance(radius) || !distance(finalDistance)) return 'insufficient_evidence';
  if (finalDistance <= Math.max(radius + 0.2, radius * 1.25)) return 'near_goal_miss';
  if (m.displacement === null || m.progress === null) return 'insufficient_evidence';
  const pushing = m.pushRatio !== null && m.pushRatio >= 0.5 && m.displacement < 0.35;
  if (pushing && distance(waypointDistance) && count(waypointIndex) && waypointIndex < routeLength
      && waypointDistance >= radius && waypointDistance <= radius + 0.05) return 'waypoint_boundary';
  if (m.airborneRatio !== null && m.airborneRatio >= 0.65 && m.pushRatio !== null && m.pushRatio >= 0.35) {
    return 'airborne_loop';
  }
  if (pushing && m.range < 0.45) return 'pushing_wedge';
  if (m.reversals >= 5 || (m.range >= 0.9 && Math.abs(m.progress) < 0.35)) return 'oscillation';
  if (m.meanTurn !== null && m.meanTurn >= 10 && m.displacement < 0.9) return 'look_churn';
  if (m.progress > 0.4) return 'still_progressing';
  if (m.displacement < 0.6) return 'plateau';
  return 'unclassified';
}

function elevation(delta) {
  if (delta === 1) return 'step_up';
  if (delta >= 2) return 'high_rise';
  if (delta <= -4) return 'deep_drop';
}

function rejection(row) {
  for (const { fromY, toY } of row.rejectSamples ?? []) {
    if (!Number.isFinite(fromY) || !Number.isFinite(toY)) continue;
    const label = elevation(toY - fromY);
    if (label) return { label, source: 'reject_sample' };
  }
  // GridAStar's sparse histogram omits zero bins. An absent histogram or
  // an explicit null count provides no usable comparison.
  if (!row.rejectCounts) return;
  const { rise_too_high: rises = 0, drop_too_far: drops = 0 } = row.rejectCounts;
  if (count(rises) && count(drops) && rises !== drops) {
    return { label: rises > drops ? 'high_rise' : 'deep_drop', source: 'reject_counts' };
  }
}

function terrain(row) {
  // Failed searches describe rejected edges. A later probe can describe an
  // entirely different cell, so prefer the planner's own evidence here.
  const rejected = rejection(row);
  if (row.failureMode === 'no_path' && rejected) return rejected;
  const { current, ahead, waypoint } = row.probe ?? {};
  if (Number.isFinite(current?.surfaceY) && Number.isFinite(current?.feetY)
      && current.surfaceY !== current.feetY && (current.feetSolid === true || current.headSolid === true)) {
    return { label: 'perception_mismatch', source: 'current' };
  }
  for (const [source, cell] of Object.entries({ ahead, waypoint })) {
    if (!cell) continue;
    if (cell.walkable === true && (cell.headSolid === true || cell.hazard === true)) {
      return { label: 'perception_mismatch', source };
    }
    if (!Number.isFinite(cell.step)) continue;
    const label = elevation(cell.step);
    if (label) return { label, source };
    if (cell.step === 0 && (cell.feetSolid === true || cell.headSolid === true)) {
      if (cell.walkable === true) return { label: 'perception_mismatch', source };
      return { label: 'lateral_collision', source };
    }
  }
  return rejected ?? null;
}

export function diagnose(row) {
  const { index, attempt, failureMode } = row;
  const result = {
    index, attempt, failureMode,
    probeFound: typeof row.probeFound === 'boolean' ? row.probeFound : null,
    routeLength: count(row.routeLength) ? row.routeLength : null,
    finalDistance: distance(row.finalDistance) ? row.finalDistance : null,
    movement: null, terrain: null,
  };
  if (failureMode === 'stuck' || failureMode === 'timeout') {
    result.arriveEpsilon = distance(row.arriveEpsilon) ? row.arriveEpsilon : null;
    result.waypointDistance = distance(row.waypointDistance) ? row.waypointDistance : null;
    result.metrics = measure(tail(row.samples));
    result.movement = movement(row, result.metrics);
    result.terrain = terrain(row);
  } else if (failureMode === 'no_path' && row.routeCategory === 'multi_block_elevation') {
    result.terrain = terrain(row);
  }
  return result;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const file = process.argv[2] ?? new URL('run-10.json', import.meta.url);
  const records = JSON.parse(readFileSync(file, 'utf8'));
  console.log(JSON.stringify(records.map(diagnose), null, 2));
}
