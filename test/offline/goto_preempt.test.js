import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import mcDataLoader from 'minecraft-data';
import { Vec3 } from 'vec3';

import config from '../../src/config.js';
import { PathfinderOwner } from '../../src/control/pathfinder.js';
import { SkillExecutor } from '../../src/executor/queue.js';
import { run as runGoto } from '../../src/skills/goto.js';
import { posKey } from '../../src/skills/_pathing.js';

const TEST_REGISTRY = mcDataLoader('1.21.4');

function pos(x, y, z) {
  return { x, y, z, clone() { return pos(x, y, z); } };
}

function gotoCtx(signal, callState) {
  return {
    signal,
    callState,
    remainingQueue: [],
    currentSubtask: null,
  };
}

function makeGotoHarness(blockPositions, onSetGoal) {
  const bot = new EventEmitter();
  const blocks = new Map(blockPositions.map((p) => [posKey(p), p]));
  const selectedGoals = [];
  let releaseCalls = 0;

  Object.assign(bot, {
    chunksReady: Promise.resolve(),
    entity: { position: pos(0, 64, 0) },
    game: { dimension: 'overworld' },
    time: { timeOfDay: 6000 },
    health: 20,
    food: 20,
    foodSaturation: 5,
    entities: {},
    inventory: { items: () => [] },
    registry: TEST_REGISTRY,
    findBlocks: () => [...blocks.values()],
    blockAt(p) {
      const found = blocks.get(posKey(p));
      return found ? { name: 'oak_log', position: found } : { name: 'stone', position: p };
    },
    pathfinderOwner: {
      acquire: () => ({
        token: { id: 'goto-preempt-test' },
        release() {
          releaseCalls++;
        },
      }),
      setGoal(token, goal, opts = {}) {
        selectedGoals.push({ token, goal, opts });
        return onSetGoal({ bot, goal, blocks });
      },
      stop() {},
    },
  });

  return {
    bot,
    blocks,
    selectedGoals,
    get releaseCalls() { return releaseCalls; },
  };
}

test('goto block resumes the same target after one reactive preempt', async () => {
  const target = pos(4, 64, 0);
  const callState = {};
  let activeController = null;
  let setGoalCalls = 0;
  const harness = makeGotoHarness([target], ({ bot }) => {
    setGoalCalls++;
    if (setGoalCalls === 1) {
      activeController.abort('reactive-preempt');
    } else {
      setImmediate(() => bot.emit('goal_reached'));
    }
    return true;
  });

  activeController = new AbortController();
  const first = await runGoto(
    harness.bot,
    { block: 'oak_log', maxDistance: 16 },
    gotoCtx(activeController.signal, callState),
  );

  assert.equal(first.preempted, true);
  assert.equal(first.reason, 'reactive preempt during goto');
  assert.equal(posKey(callState.currentTarget), posKey(target));
  assert.equal(callState.interruptsOnCurrent, 1);
  assert.equal(callState.excluded.size, 0);

  activeController = new AbortController();
  const second = await runGoto(
    harness.bot,
    { block: 'oak_log', maxDistance: 16 },
    gotoCtx(activeController.signal, callState),
  );

  assert.equal(second.ok, true);
  assert.equal(second.reason, 'reached');
  assert.deepEqual(harness.selectedGoals.map(({ goal }) => posKey(goal)), [posKey(target), posKey(target)]);
  assert.equal(callState.currentTarget, null);
  assert.equal(callState.interruptsOnCurrent, 0);
  assert.equal(callState.excluded.size, 0);
  assert.equal(harness.releaseCalls, 2);
});

test('goto block excludes a target after repeated reactive preempts and tries another', async (t) => {
  const originalThreshold = config.reactive.maxInterruptionsPerTarget;
  config.reactive.maxInterruptionsPerTarget = 3;
  t.after(() => {
    config.reactive.maxInterruptionsPerTarget = originalThreshold;
  });

  const badTarget = pos(4, 64, 0);
  const goodTarget = pos(8, 64, 0);
  const callState = {};
  let activeController = null;
  const harness = makeGotoHarness([badTarget, goodTarget], ({ bot, goal }) => {
    if (posKey(goal) === posKey(badTarget)) {
      activeController.abort('reactive-preempt');
    } else {
      setImmediate(() => bot.emit('goal_reached'));
    }
    return true;
  });

  for (let i = 0; i < 3; i++) {
    activeController = new AbortController();
    const result = await runGoto(
      harness.bot,
      { block: 'oak_log', maxDistance: 16 },
      gotoCtx(activeController.signal, callState),
    );

    assert.equal(result.preempted, true);
    assert.equal(result.reason, 'reactive preempt during goto');
  }

  assert.equal(callState.excluded.has(posKey(badTarget)), true);
  assert.equal(callState.currentTarget, null);
  assert.equal(callState.interruptsOnCurrent, 0);

  activeController = new AbortController();
  const recovered = await runGoto(
    harness.bot,
    { block: 'oak_log', maxDistance: 16 },
    gotoCtx(activeController.signal, callState),
  );

  assert.equal(recovered.ok, true);
  assert.deepEqual(harness.selectedGoals.map(({ goal }) => posKey(goal)), [
    posKey(badTarget),
    posKey(badTarget),
    posKey(badTarget),
    posKey(goodTarget),
  ]);
  assert.equal(callState.currentTarget, null);
  assert.equal(callState.interruptsOnCurrent, 0);
  assert.equal(callState.excluded.has(posKey(badTarget)), true);
});

function makeCoordinateBot(onGoal) {
  const { bot } = makeGotoHarness([]);
  bot.pathfinderOwner = new PathfinderOwner(bot);
  bot.pathfinder = {
    setMovements() {},
    setGoal(goal) { setImmediate(() => onGoal(bot, goal)); },
    stop() {},
  };
  return bot;
}

test('queued coordinate travel retries after water rescue until it stops making progress', async (t) => {
  const { resumeDebounceMs, maxInterruptionsPerTarget } = config.reactive;
  t.after(() => Object.assign(config.reactive, { resumeDebounceMs, maxInterruptionsPerTarget }));
  config.reactive.resumeDebounceMs = 0;
  config.reactive.maxInterruptionsPerTarget = 2;

  const interrupts = [
    ['WATER_ESCAPE', pos(0, 64, 0)],
    ['FLEEING', pos(0, 64, 0)],
    ['WATER_ESCAPE', pos(2, 64, 0)], // closer after rescue, so the next attempt gets a fresh limit
    ['WATER_ESCAPE', pos(2, 65, 0)],
    ['WATER_ESCAPE', pos(2.1, 64, 0)],
  ];
  let goals = 0;
  let reactive;
  const bot = makeCoordinateBot((bot) => {
    const event = interrupts[goals++];
    if (!event) return bot.emit('goal_reached');
    reactive = bot.pathfinderOwner.acquire('reactive', { reason: event[0] });
    bot.entity.position = event[1];
  });
  const executor = new SkillExecutor(bot);
  t.after(() => executor.dispose());
  const owners = [];
  executor.on('skill:preempted', () => {
    owners.push(bot.pathfinderOwner.currentOwner());
    reactive.release();
  });
  let failure;
  executor.on('queue:failure', ({ result }) => { failure = result; });
  executor.enqueue({ skill: 'goto', params: { x: 10, y: 64, z: 0 } });
  await executor.runUntilDone();

  assert.equal(goals, interrupts.length);
  assert.deepEqual(owners, interrupts.map(() => 'reactive'));
  assert.match(failure.reason, /water escape loop after 2 preempts.*10,64,0/);
  assert.equal(bot.pathfinderOwner.currentOwner(), null);
});

test('water retries reset on a new target and a rescue onto the target counts as arrival', async () => {
  const bot = makeCoordinateBot((bot) => {
    bot.pathfinderOwner.acquire('reactive', { reason: 'WATER_ESCAPE' }).release();
  });
  const callState = {};
  async function travel(y) {
    const controller = new AbortController();
    bot.pathfinderOwner.bindSkillSignal(controller);
    return runGoto(bot, { x: -5, y, z: 0, range: 0.5 }, gotoCtx(controller.signal, callState));
  }
  for (const y of [60, 68]) {
    for (let i = 0; i < config.reactive.maxInterruptionsPerTarget; i++) {
      assert.equal((await travel(y)).preempted, true);
    }
  }
  bot.entity.position = new Vec3(-4.5, 68, 0.5);
  assert.equal((await travel(68)).ok, true);

  // Close to the coordinates but standing in the next block to the west.
  bot.entity.position = new Vec3(-5.01, 68, 0);
  assert.equal((await travel(68)).preempted, true);
  assert.equal((await travel(68)).preempted, true);
});
