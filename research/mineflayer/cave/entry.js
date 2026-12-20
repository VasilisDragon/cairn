import { Vec3 } from 'vec3';
import { inspectTestTerrain, isDryTestBlock } from '../../../src/runtime/test_start.js';

// The dry fixture tried the requested column first, then two square rings.
function* candidates(origin) {
  for (let radius = 0; radius <= 2; radius++) {
    for (let x = -radius; x <= radius; x++) {
      for (let z = -radius; z <= radius; z++) {
        if (Math.max(Math.abs(x), Math.abs(z)) !== radius) continue;
        for (const y of [0, -1, -2, -3, -4, -5, -6, 1, 2]) yield origin.offset(x, y, z);
      }
    }
  }
}

function clearOfHazards(feet, blockAt) {
  for (let x = -1; x <= 1; x++) {
    for (let z = -1; z <= 1; z++) {
      for (let y = -1; y <= 1; y++) {
        const block = blockAt(feet.offset(x, y, z));
        if (!block?.name || !isDryTestBlock(block) || block.name === 'pointed_dripstone') return false;
      }
    }
  }
  return true;
}

// Read a loaded snapshot without moving the bot or changing any blocks.
export function selectCaveStart(request, blockAt) {
  if (![request?.x, request?.y, request?.z].every(Number.isFinite)) return null;
  const origin = new Vec3(request.x, request.y, request.z).floored();
  const air = p => ['air', 'cave_air'].includes(blockAt(p)?.name);
  for (const feet of candidates(origin)) {
    if (!air(feet) || !air(feet.offset(0, 1, 0))) continue;
    if (inspectTestTerrain(feet, blockAt).reason || !clearOfHazards(feet, blockAt)) continue;
    return feet.offset(0.5, 0, 0.5);
  }
  return null;
}

// Pair the real waitForTestStart result with the separate cave stability readings.
export function canStartCaveTrial(selected, arrival, readings) {
  return selected != null && arrival?.ok === true && arrival.onGround === true
    && ['x', 'y', 'z'].every(axis => Number.isFinite(selected[axis]) && selected[axis] === arrival.expected?.[axis])
    && readings?.inWater === false && readings.damageDelta === 0
    && Number.isFinite(readings.beforeHealth) && readings.beforeHealth > 0
    && Number.isFinite(readings.afterHealth) && readings.afterHealth >= readings.beforeHealth;
}
