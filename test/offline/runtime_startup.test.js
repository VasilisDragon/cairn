import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { Vec3 } from 'vec3';

import { installMainSpawnHandler, installProcessHandler } from '../../src/runtime/startup.js';
import { waitForTestStart } from '../../src/runtime/test_start.js';

function landing() {
  const bot = new EventEmitter();
  const channel = new EventEmitter();
  const expected = { x: -1.5, y: 71, z: 0.5 };
  bot.entity = { position: { ...expected }, onGround: true };
  const air = { name: 'air', boundingBox: 'empty' };
  const stone = { name: 'stone', boundingBox: 'block', shapes: [[0, 0, 0, 1, 1, 1]] };
  // Only two exits. One requires a step up and the other a step down.
  bot.blockAt = ({ x, y, z }) => z === 0 && y === expected.y - 1 + (x - Math.floor(expected.x)) ? stone : air;
  const result = waitForTestStart(bot, channel);
  const ready = () => channel.emit('message', { type: 'verify-test-start', expected, timeoutMs: 50 });
  const tick = () => bot.emit('physicsTick');
  return { bot, channel, ready, tick, result, air, stone };
}

test('test start requires consecutive grounded ticks from the teleported bot after setup', async () => {
  const { bot, ready, tick, result } = landing();
  bot.emit('forcedMove');
  tick(); tick(); tick();
  ready();
  tick(); tick();
  bot.entity.onGround = false;
  tick();
  bot.entity.onGround = true;
  tick(); tick();
  assert.equal(bot.listenerCount('physicsTick'), 1);
  tick();
  const check = await result;
  assert.equal(check.ok, true);
  assert.equal(check.exits, 2);
  assert.equal(check.support, 'stone');
  assert.equal(bot.listenerCount('forcedMove'), 0);
  assert.equal(bot.listenerCount('physicsTick'), 0);
});

test('test start excludes stale coordinates, falls, unsafe landings and isolated platforms', async () => {
  const cases = [
    ['teleport_unconfirmed', () => {}],
    ['wrong_position', ({ bot }) => { bot.entity.position.x += 350; }],
    ['wrong_position', ({ bot }) => { bot.entity.position.y -= 7; }],
    ['wrong_position', ({ bot }) => { bot.entity.position.x = NaN; }],
    ['not_settled', ({ bot }) => { bot.entity.isInWater = true; }],
    ['unsafe_landing', ({ bot }) => { bot.blockAt = () => null; }],
    ['insufficient_exits', ({ bot, air, stone }) => {
      bot.blockAt = p => p.equals(new Vec3(-2, 70, 0)) ? stone : air;
    }],
    ['insufficient_exits', ({ bot, air, stone }) => {
      const fence = { name: 'oak_fence', boundingBox: 'block', shapes: [[0.375, 0, 0.375, 0.625, 1.5, 0.625]] };
      bot.blockAt = p => p.y === 70 ? stone : p.y === 71 && (p.x !== -2 || p.z !== 0) ? fence : air;
    }],
    ['insufficient_exits', ({ bot, stone }) => {
      const terrain = bot.blockAt;
      bot.blockAt = p => p.equals(new Vec3(-2, 73, 0)) ? stone : terrain(p);
    }],
  ];
  await Promise.all(cases.map(async ([reason, change]) => {
    const trial = landing();
    if (reason !== 'teleport_unconfirmed') trial.bot.emit('forcedMove');
    trial.ready();
    change(trial);
    for (let i = 0; i < 4; i++) trial.tick();
    const check = await trial.result;
    assert.equal(check.ok, false);
    assert.equal(check.reason, reason);
  }));
});

test('losing the parent before setup completes cancels the start', async () => {
  const { bot, channel, result } = landing();
  channel.emit('disconnect');
  assert.equal((await result).reason, 'disconnected');
  assert.equal(bot.listenerCount('forcedMove'), 0);
  assert.equal(channel.listenerCount('message'), 0);
});

function makeLogger() {
  const records = [];
  const logger = {};
  for (const level of ['error', 'fatal']) {
    logger[level] = (evt, fields = {}) => records.push({ level, evt, ...fields });
  }
  return { logger, records };
}

test('installMainSpawnHandler reports spawn listener registration failures', () => {
  const { logger, records } = makeLogger();
  const bot = {
    once(eventName) {
      throw new Error(`${eventName} listener unavailable`);
    },
  };

  const result = installMainSpawnHandler(bot, () => {}, logger);

  assert.deepEqual(result, { installed: false, handler: null });
  assert.deepEqual(records, [
    { level: 'error', evt: 'main.spawn-listener-error', err: 'spawn listener unavailable' },
  ]);
});

test('installMainSpawnHandler reports spawn handler failures', async () => {
  const { logger, records } = makeLogger();
  const bot = {
    listener: null,
    once(eventName, listener) {
      assert.equal(eventName, 'spawn');
      this.listener = listener;
    },
  };

  const result = installMainSpawnHandler(bot, async () => {
    throw new Error('startup failed');
  }, logger);

  assert.equal(result.installed, true);
  assert.equal(result.handler, bot.listener);

  await result.handler();

  assert.equal(records.length, 1);
  assert.equal(records[0].level, 'fatal');
  assert.equal(records[0].evt, 'main.spawn-handler-error');
  assert.equal(records[0].err, 'startup failed');
  assert.match(records[0].stack, /startup failed/);
});

test('installProcessHandler installs process event handlers', () => {
  const calls = [];
  const target = {
    on(eventName, handler) {
      calls.push({ eventName, handler });
    },
  };

  const handler = () => {};
  const installed = installProcessHandler(target, 'SIGTERM', handler);

  assert.equal(installed, true);
  assert.deepEqual(calls, [{ eventName: 'SIGTERM', handler }]);
});

test('installProcessHandler reports process listener registration failures', () => {
  const { logger, records } = makeLogger();
  const target = {
    on(eventName) {
      throw new Error(`${eventName} unavailable`);
    },
  };

  const installed = installProcessHandler(target, 'SIGINT', () => {}, logger);

  assert.equal(installed, false);
  assert.deepEqual(records, [
    { level: 'error', evt: 'process.listener-error', event: 'SIGINT', err: 'SIGINT unavailable' },
  ]);
});
