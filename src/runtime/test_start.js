import { Vec3 } from 'vec3';

const DIRECTIONS = [[1, 0], [-1, 0], [0, 1], [0, -1]];
const UNSAFE = new Set([
  'water', 'lava', 'bubble_column', 'powder_snow', 'fire', 'soul_fire',
  'magma_block', 'cactus', 'sweet_berry_bush', 'campfire', 'soul_campfire',
]);

function positionOf(bot) {
  const p = bot.entity?.position;
  return p && [p.x, p.y, p.z].every(Number.isFinite) ? new Vec3(p.x, p.y, p.z) : null;
}

function atTarget(p, target) {
  return p && p.distanceTo(target) <= 0.25
    && Math.floor(p.x) === Math.floor(target.x) && Math.floor(p.y) === Math.floor(target.y)
    && Math.floor(p.z) === Math.floor(target.z);
}

function inspectLanding(bot, target, arrival) {
  const position = positionOf(bot);
  const result = { position, onGround: bot.entity?.onGround === true };
  if (!atTarget(arrival, target)) return { ...result, reason: 'teleport_unconfirmed' };
  if (!atTarget(position, target)) return { ...result, reason: 'wrong_position' };
  if (!result.onGround || bot.entity.isInWater || bot.entity.isInLava) return { ...result, reason: 'not_settled' };

  return { ...result, ...inspectTestTerrain(position.floored(), p => bot.blockAt(p, false)) };
}

export function isDryTestBlock(b) {
  return b && !UNSAFE.has(b.name) && !b.getProperties?.().waterlogged;
}

// A fixture can check the terrain before teleporting. The bot still needs to
// observe its own landing and repeat these checks after the move.
export function inspectTestTerrain(feet, block) {
  const clear = b => isDryTestBlock(b) && b.boundingBox === 'empty';
  // Fences and walls also report a block bounding box, but rise 1.5 blocks.
  const floor = b => isDryTestBlock(b) && b.boundingBox === 'block' && !b.name.endsWith('_leaves')
    && b.shapes?.every(shape => shape[4] <= 1)
    && b.shapes.some(([x, , z, x2, y2, z2]) => x === 0 && z === 0 && x2 === 1 && y2 === 1 && z2 === 1);
  const standable = p => floor(block(p.offset(0, -1, 0))) && clear(block(p)) && clear(block(p.offset(0, 1, 0)));
  const result = { support: block(feet.offset(0, -1, 0))?.name ?? null };
  if (!standable(feet)) return { ...result, reason: 'unsafe_landing' };

  // Check the head sweep as well as the destination when stepping up or down.
  result.exits = DIRECTIONS.filter(([dx, dz]) => {
    const side = feet.offset(dx, 0, dz);
    return standable(side)
      || (standable(side.offset(0, 1, 0)) && clear(block(feet.offset(0, 2, 0))))
      || (standable(side.offset(0, -1, 0)) && clear(block(side.offset(0, 1, 0))));
  }).length;
  if (result.exits < 2) return { ...result, reason: 'insufficient_exits' };
  return result;
}

// Arm on spawn, before the wrapper issues /tp. Only count physics ticks after
// the wrapper has finished the entire fixture and the startup delay has elapsed.
export function waitForTestStart(bot, channel, delayMs = 0) {
  return new Promise(resolve => {
    const notBefore = Date.now() + delayMs;
    let timer, expected, arrival, last, lastTick;
    let consecutive = 0;
    function finish(ok, reason) {
      clearTimeout(timer);
      bot.off('forcedMove', moved);
      bot.off('physicsTick', sample);
      bot.off('end', disconnected);
      channel.off('message', ready);
      channel.off('disconnect', disconnected);
      resolve({ ...last, ok, reason, expected, arrival, consecutive });
    }
    function disconnected() {
      finish(false, 'disconnected');
    }
    function moved() {
      arrival = positionOf(bot);
      consecutive = 0;
    }
    function ready(message) {
      if (message?.type !== 'verify-test-start') return;
      channel.off('message', ready);
      expected = message.expected;
      if (!expected || ![expected.x, expected.y, expected.z].every(Number.isFinite)
        || !Number.isInteger(message.timeoutMs) || message.timeoutMs <= 0) {
        return finish(false, 'invalid_start_request');
      }
      timer = setTimeout(() => finish(false, last?.reason ?? 'not_settled'),
        Math.max(0, notBefore - Date.now()) + message.timeoutMs);
      bot.on('physicsTick', sample);
    }
    function sample() {
      const now = Date.now();
      if (now < notBefore) return;
      try {
        const next = inspectLanding(bot, expected, arrival);
        if (now - lastTick > 1000 || (last?.position && next.position?.distanceTo(last.position) > 0.05)) consecutive = 0;
        lastTick = now;
        consecutive = next.reason ? 0 : consecutive + 1;
        last = next;
        if (consecutive >= 3) finish(true);
      } catch {
        finish(false, 'landing_observation_failed');
      }
    }
    bot.on('forcedMove', moved);
    bot.once('end', disconnected);
    channel.once('disconnect', disconnected);
    channel.on('message', ready);
  });
}
