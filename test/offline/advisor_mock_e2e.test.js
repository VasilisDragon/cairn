import test from 'node:test';
import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';

import { AdvisorAgent } from '../../src/advisor/agent.js';
import { setLlmCall } from '../../src/advisor/planner.js';

function makeBot() {
  return {
    entity: {
      position: { x: 0, y: 64, z: 0, distanceTo: () => 0 },
      velocity: { y: 0 },
      onGround: true,
      isInWater: false,
    },
    entities: {},
    registry: { itemsByName: { oak_log: {} } },
    inventory: { items: () => [] },
    health: 20,
    food: 20,
    foodSaturation: 5,
    time: { timeOfDay: 6000 },
    game: { dimension: 'overworld' },
    pathfinderOwner: {
      currentOwner: () => null,
      isIdle: () => true,
    },
  };
}

function safeSnapshot(overrides = {}) {
  return {
    position: { x: 0, y: 64, z: 0, dimension: 'overworld' },
    health: 20,
    food: 20,
    reactiveState: 'NORMAL',
    currentSkill: null,
    queueLength: 0,
    pathfinder: { owner: null, idle: true },
    hazardFlags: {
      inWater: false,
      oxygenLow: false,
      falling: false,
      usingHeldItem: false,
      autoEatEating: false,
    },
    nearbyHostiles: [],
    ...overrides,
  };
}

class FakeExecutor extends EventEmitter {
  constructor(runImpl = async () => {}) {
    super();
    this.queue = [];
    this.clears = 0;
    this.enqueued = [];
    this.runCalls = 0;
    this.runImpl = runImpl;
  }

  clear() {
    this.clears += 1;
    this.queue = [];
  }

  enqueue(plan) {
    this.enqueued.push(plan);
    this.queue = [...plan];
  }

  async runUntilDone() {
    this.runCalls += 1;
    await this.runImpl(this);
  }
}

async function withMockedLlm(responses, fn) {
  const calls = [];
  setLlmCall(async (messages) => {
    calls.push(messages);
    if (responses.length === 0) throw new Error('unexpected mocked LLM call');
    return responses.shift();
  });
  try {
    return await fn(calls);
  } finally {
    setLlmCall(null);
  }
}

async function captureLogRecords(fn) {
  const records = [];
  function recordChunk(chunk) {
    const text = Buffer.isBuffer(chunk) ? chunk.toString('utf8') : String(chunk);
    for (const line of text.split(/\r?\n/)) {
      if (!line.trim().startsWith('{')) continue;
      try {
        records.push(JSON.parse(line));
      } catch {}
    }
  }
  const originalStdoutWrite = process.stdout.write;
  const originalStderrWrite = process.stderr.write;
  process.stdout.write = function write(chunk, ...args) {
    recordChunk(chunk);
    return originalStdoutWrite.call(process.stdout, chunk, ...args);
  };
  process.stderr.write = function write(chunk, ...args) {
    recordChunk(chunk);
    return originalStderrWrite.call(process.stderr, chunk, ...args);
  };
  try {
    return { value: await fn(), records };
  } finally {
    process.stdout.write = originalStdoutWrite;
    process.stderr.write = originalStderrWrite;
  }
}

test('mocked advisor e2e repairs malformed initial response before executor activation', async () => {
  const acceptedPlan = [{ skill: 'observe', params: {} }];
  await withMockedLlm([
    'not json',
    JSON.stringify({ plan: acceptedPlan }),
  ], async (llmCalls) => {
    const executor = new FakeExecutor();
    const agent = new AdvisorAgent(makeBot(), executor, {
      buildSnapshot: () => safeSnapshot(),
    });

    const { value: result, records } = await captureLogRecords(() => (
      agent.pursue('inspect current state')
    ));

    assert.equal(result.ok, true);
    assert.equal(result.replans, 0);
    assert.equal(executor.clears, 1);
    assert.equal(executor.runCalls, 1);
    assert.deepEqual(executor.enqueued, [acceptedPlan]);

    assert.equal(llmCalls.length, 2);
    assert.equal(llmCalls[0][0].role, 'system');
    assert.equal(llmCalls[0][1].role, 'user');
    assert.doesNotMatch(llmCalls[0][0].content, /^- recover_drops:/m);

    const firstUser = JSON.parse(llmCalls[0][1].content);
    assert.equal(firstUser.goal, 'inspect current state');
    assert.equal(firstUser.request, 'Produce the initial plan.');
    assert.equal(firstUser.currentState.position.x, 0);
    assert.equal(firstUser.activation.normalWorkAllowed, true);

    const repairUser = JSON.parse(llmCalls[1][1].content);
    assert.equal(repairUser.previousResponse, 'not json');
    assert.match(repairUser.error, /^JSON parse:/);

    assert.ok(records.some((record) => (
      record.loop === 'advisor'
      && record.evt === 'plan.bad-json'
      && record.label === 'initial'
    )));
    assert.ok(records.some((record) => (
      record.loop === 'advisor'
      && record.evt === 'plan.accepted'
      && record.label === 'initial'
      && record.attempt === 1
    )));
    assert.ok(records.some((record) => (
      record.loop === 'advisor'
      && record.evt === 'goal.complete'
      && record.goal === 'inspect current state'
    )));
  });
});

test('advisor repairs idle item plans before activation on both initial and replacement plans', async () => {
  const goal = 'collect two oak logs';
  const collect = { skill: 'collect', params: { block: 'oak_log', count: 1 } };
  const idle = '{"plan":[{"skill":"observe","params":{}}]}';
  const work = JSON.stringify({ plan: [collect] });
  await withMockedLlm(['{"plan":[]}', work, idle, work], async (calls) => {
    const bot = makeBot();
    const stacks = [];
    bot.inventory.items = () => stacks;
    const executor = new FakeExecutor(async () => {
      stacks.push({ name: 'oak_log', count: 1 });
    });
    const agent = new AdvisorAgent(bot, executor, { buildSnapshot: () => safeSnapshot(), maxReplans: 1 });

    const result = await agent.pursue(goal);
    assert.equal(result.ok, true);
    assert.equal(result.replans, 1);
    assert.deepEqual(executor.enqueued, [[collect], [collect]]);
    assert.equal(calls.length, 4);
    const users = calls.map(([, user]) => JSON.parse(user.content));
    assert.ok(users.every((user) => user.goal === goal));
    assert.match(users[1].error, /oak_log.*0\/2/);
    assert.equal(users[2].lastFailure.skill, 'goal_completion');
    assert.equal(users[3].previousResponse, idle);
    assert.match(users[3].error, /oak_log.*1\/2/);
  });
});

test('idle item responses share the malformed response retry budget', async () => {
  await withMockedLlm(['bad json', '{"plan":[]}', '{"plan":[]}'], async (calls) => {
    const executor = new FakeExecutor();
    const agent = new AdvisorAgent(makeBot(), executor, { buildSnapshot: () => safeSnapshot() });
    const result = await agent.pursue('collect an oak log');
    assert.equal(result.ok, false);
    assert.equal(calls.length, 3);
    assert.match(result.reason, /invalid output 3 times/);
    assert.equal(executor.clears, 0);
  });
});

test('idle replies are left to activation when a shortage is uncertain or survival takes priority', async () => {
  const idle = '{"plan":[{"skill":"observe","params":{}}]}';
  const run = (goal, items, health = 20, after = health) => withMockedLlm([idle], async (calls) => {
    const bot = makeBot();
    bot.inventory.items = items;
    const agent = new AdvisorAgent(bot, new FakeExecutor(), {
      buildSnapshot: () => safeSnapshot({ inventory: [], health: calls.length ? after : health }),
      maxReplans: 0,
    });
    const result = await agent.pursue(goal);
    assert.equal(calls.length, 1);
    return result;
  });
  const goal = 'collect an oak log';
  assert.ok((await run(goal, () => [{ name: 'oak_log', count: 1 }])).ok);
  assert.ok((await run('get back to camp', () => [])).ok);
  assert.ok((await run('collect an oak log then deposit it', () => [])).ok);
  assert.match((await run(goal, () => { throw new Error('offline'); })).reason, /inventory unavailable/);
  assert.match((await run(goal, () => [], 5)).reason, /gave up after 1 re-plans/);
  assert.match((await run(goal, () => [], 20, 5)).reason, /stale plan activation/);
});

test('mocked advisor e2e rejects stale accepted plans before enqueueing', async () => {
  const collectPlan = [{ skill: 'collect', params: { block: 'oak_log', count: 1 } }];
  await withMockedLlm([
    JSON.stringify({ plan: collectPlan }),
  ], async (llmCalls) => {
    const snapshots = [
      safeSnapshot(),
      safeSnapshot({ position: { x: 5, y: 64, z: 0, dimension: 'overworld' } }),
    ];
    const executor = new FakeExecutor();
    const agent = new AdvisorAgent(makeBot(), executor, {
      buildSnapshot: () => snapshots.shift() || safeSnapshot({
        position: { x: 5, y: 64, z: 0, dimension: 'overworld' },
      }),
    });

    const { value: result } = await captureLogRecords(() => (
      agent.pursue('collect one oak log')
    ));

    assert.equal(result.ok, false);
    assert.match(result.reason, /plan activation rejected: stale plan activation/);
    assert.deepEqual(result.activation.staleReasons, ['position drift 5 > 2']);
    assert.equal(executor.clears, 0);
    assert.equal(executor.enqueued.length, 0);
    assert.equal(executor.runCalls, 0);

    assert.equal(llmCalls.length, 1);
    const firstUser = JSON.parse(llmCalls[0][1].content);
    assert.deepEqual(firstUser.currentState.position, { x: 0, y: 64, z: 0, dimension: 'overworld' });
  });
});

test('mocked advisor e2e replans through the real planner after queue failure', async () => {
  const failingCall = { skill: 'collect', params: { block: 'oak_log', count: 1 } };
  const recoveryCall = { skill: 'collect', params: { block: 'oak_log', count: 1, maxDistance: 96 } };
  await withMockedLlm([
    JSON.stringify({ plan: [failingCall] }),
    JSON.stringify({ plan: [recoveryCall] }),
  ], async (llmCalls) => {
    const bot = makeBot();
    const executor = new FakeExecutor(async (self) => {
      if (self.runCalls === 1) {
        self.emit('queue:failure', {
          call: failingCall,
          result: { ok: false, reason: 'no reachable oak logs' },
        });
      } else {
        bot.inventory.items = () => [{ name: 'oak_log', count: 1 }];
      }
    });
    const agent = new AdvisorAgent(bot, executor, {
      buildSnapshot: () => safeSnapshot(),
      maxReplans: 1,
    });

    const { value: result, records } = await captureLogRecords(() => (
      agent.pursue('collect one oak log')
    ));

    assert.equal(result.ok, true);
    assert.equal(result.replans, 1);
    assert.equal(executor.clears, 2);
    assert.equal(executor.runCalls, 2);
    assert.deepEqual(executor.enqueued, [[failingCall], [recoveryCall]]);

    assert.equal(llmCalls.length, 2);
    const replanUser = JSON.parse(llmCalls[1][1].content);
    assert.deepEqual(replanUser.lastFailure, {
      skill: 'collect',
      params: { block: 'oak_log', count: 1 },
      reason: 'no reachable oak logs',
    });
    assert.deepEqual(replanUser.remainingQueueDropped, [failingCall]);
    assert.match(replanUser.request, /previous skill in the plan failed/i);

    assert.ok(records.some((record) => (
      record.loop === 'advisor'
      && record.evt === 'goal.replan'
      && record.attempt === 1
    )));
    assert.ok(records.some((record) => (
      record.loop === 'advisor'
      && record.evt === 'plan.accepted'
      && record.label === 'replan'
    )));
  });
});
