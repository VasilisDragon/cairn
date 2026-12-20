import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import test from 'node:test';
import minecraftData from 'minecraft-data';
import prismarineBlock from 'prismarine-block';
import { Vec3 } from 'vec3';
import { waitForTestStart } from '../../../src/runtime/test_start.js';
import { canStartCaveTrial, selectCaveStart } from './entry.js';

const data = minecraftData('1.21.4');
const Block = prismarineBlock('1.21.4');
const block = name => Block.fromStateId(data.blocksByName[name].defaultState);
const air = block('cave_air');
const rock = block('deepslate');
const request = new Vec3(0, 0, 0);

// Synthetic 3x3 patch. Outside observations are missing, so only the center
// has enough information to decide whether the immediate area is clear.
function patch({ x, y, z }) {
  if (Math.max(Math.abs(x), Math.abs(z)) > 1) return null;
  return y === -3 ? rock : air;
}

test('search the requested column below the air gap before moving sideways', () => {
  const floor = ({ x, y }) => y === (x <= 0 ? -3 : -1) ? rock : air;
  assert.deepEqual(selectCaveStart(request, floor), new Vec3(0.5, -2, 0.5));
  // Only a neighboring column offers a safe landing.
  assert.deepEqual(selectCaveStart(new Vec3(1, 0, 0), patch), new Vec3(0.5, -2, 0.5));
  assert.equal(selectCaveStart(new Vec3(3, 0, 0), patch), null);
});

test('reject missing support, blocked body cells, isolation and nearby hazards', () => {
  for (const [cell, replacement] of [
    [[0, -3, 0], null], [[0, -3, 0], air], [[0, -3, 0], block('oak_fence')],
    [[0, -2, 0], block('oak_fence')], [[0, -1, 0], rock],
    [[1, -2, 1], block('lava')], [[1, -2, 1], null],
  ]) {
    const point = new Vec3(...cell);
    const changed = p => p.equals(point) ? replacement : patch(p);
    assert.equal(selectCaveStart(request, changed), null, String(cell));
  }
  const pillar = ({ x, y, z }) => x === 0 && y === -3 && z === 0 ? rock : air;
  assert.equal(selectCaveStart(request, pillar), null);
});

test('require a verified move to the selected cell and independent stability readings', async () => {
  const selected = selectCaveStart(request, patch);
  const channel = new EventEmitter();
  const bot = new EventEmitter();
  bot.blockAt = patch;
  const arrival = waitForTestStart(bot, channel);
  bot.entity = { position: selected, onGround: true, isInWater: false };
  bot.emit('forcedMove');
  channel.emit('message', { type: 'verify-test-start', expected: selected, timeoutMs: 100 });
  for (let i = 0; i < 3; i++) bot.emit('physicsTick');
  const landed = await arrival;
  const stable = { beforeHealth: 20, afterHealth: 20, damageDelta: 0, inWater: false };
  assert.ok(canStartCaveTrial(selected, landed, stable));
  assert.equal(canStartCaveTrial(request, landed, stable), false);
  assert.equal(canStartCaveTrial(selected, { ok: false }, stable), false);
  for (const change of [{ damageDelta: 1 }, { inWater: true }, { afterHealth: 18 }, { beforeHealth: null }]) {
    assert.equal(canStartCaveTrial(selected, landed, { ...stable, ...change }), false);
  }
});
