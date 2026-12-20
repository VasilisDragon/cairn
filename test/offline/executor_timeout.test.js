import test from 'node:test';
import assert from 'node:assert/strict';

import config from '../../src/config.js';
import { SkillExecutor } from '../../src/executor/queue.js';
import interrupts from '../../src/reactive/interrupts.js';
import { SKILLS, SKILL_REGISTRY } from '../../src/skills/index.js';

function makeBot() {
  return {
    pathfinderOwner: {
      bindSkillSignal(controller) {
        this.controller = controller;
      },
      unbindSkillSignal() {
        this.controller = null;
      },
      isIdle() {
        return true;
      },
    },
  };
}

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function waitImmediate() {
  return new Promise((resolve) => setImmediate(resolve));
}

async function captureStdoutRecords(fn) {
  const writes = [];
  const originalWrite = process.stdout.write;
  process.stdout.write = function write(chunk, ...args) {
    const text = String(chunk);
    if (text.trim().startsWith('{')) {
      writes.push(text);
      if (typeof args.at(-1) === 'function') args.at(-1)();
      return true;
    }
    return originalWrite.call(process.stdout, chunk, ...args);
  };

  let value;
  try {
    value = await fn();
  } finally {
    process.stdout.write = originalWrite;
  }

  const records = writes
    .flatMap((chunk) => chunk.split(/\r?\n/))
    .filter((line) => line.trim().startsWith('{'))
    .map((line) => JSON.parse(line));
  return { value, records };
}

test('executor converts a hung skill into a terminal timeout failure', async (t) => {
  const originalObserve = SKILL_REGISTRY.observe;
  const originalTimeout = config.executor.skillTimeoutMs;
  const bot = makeBot();
  const executor = new SkillExecutor(bot);
  t.after(() => executor.dispose());
  const failures = [];
  interrupts.lastReleasedAt = Date.now() - 5000;

  SKILL_REGISTRY.observe = async () => new Promise(() => {});
  config.executor.skillTimeoutMs = 25;
  executor.on('queue:failure', (event) => failures.push(event));

  try {
    executor.enqueue([{ skill: 'observe', params: {} }]);
    await executor.runUntilDone();
  } finally {
    SKILL_REGISTRY.observe = originalObserve;
    config.executor.skillTimeoutMs = originalTimeout;
  }

  assert.equal(failures.length, 1);
  assert.equal(failures[0].call.skill, 'observe');
  assert.equal(failures[0].result.ok, false);
  assert.equal(failures[0].result.reason, 'skill threw: skill timed out');
  assert.equal(executor.queue.length, 0);
  assert.equal(bot.pathfinderOwner.controller, null);
});

test('progression gets its full schema timeout and invalid overrides fall back to the executor deadline', async (t) => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const bot = makeBot();
  const executor = new SkillExecutor(bot);
  const progression = SKILLS.mine_with_progression;
  const originalTimeout = progression.timeoutMs;
  const lastReleasedAt = interrupts.lastReleasedAt;
  t.after(() => {
    executor.dispose();
    progression.timeoutMs = originalTimeout;
    interrupts.lastReleasedAt = lastReleasedAt;
  });
  interrupts.lastReleasedAt = 0;
  const mine = t.mock.method(SKILL_REGISTRY, 'mine_with_progression', async () => new Promise(() => {}));

  const defaultMs = config.executor.skillTimeoutMs;
  assert.equal(originalTimeout, 360000);
  for (const [override, deadline] of [
    [originalTimeout, originalTimeout],
    [0, defaultMs],
    [1.5, defaultMs],
    ['360000', defaultMs],
    [2 ** 31, defaultMs],
  ]) {
    progression.timeoutMs = override;
    executor.enqueue({ skill: 'mine_with_progression', params: { ores: ['iron_ore'], count: 1 } });
    const running = executor.runUntilDone();
    await waitImmediate();
    const { signal } = mine.mock.calls.at(-1).arguments[2];
    assert.equal(signal, bot.pathfinderOwner.controller.signal);
    t.mock.timers.tick(deadline - 1);
    assert.equal(signal.aborted, false, `early abort for ${JSON.stringify(override)}`);
    t.mock.timers.tick(1);
    assert.equal(signal.reason, 'skill timed out', `missing abort for ${JSON.stringify(override)}`);
    await running;
    assert.equal(bot.pathfinderOwner.controller, null);
  }
});

for (const skill of ['fish_until', 'fish_and_deposit']) {
  test(`${skill} shares one 15-minute timeout across reactive interruptions`, async (t) => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: Date.now() });
    const bot = makeBot();
    const executor = new SkillExecutor(bot);
    t.after(() => executor.dispose());
    const cast = deferred();
    const fish = t.mock.method(SKILL_REGISTRY, skill, () => new Promise(() => {}));
    fish.mock.mockImplementationOnce(() => cast.promise);
    const params = { catches: 5 };
    if (skill === 'fish_and_deposit') params.depositChest = { x: 0, y: 64, z: 1 };
    executor.enqueue({ skill, params });
    const running = executor.runUntilDone();
    await waitImmediate();
    t.mock.timers.tick(180000);
    assert.equal(bot.pathfinderOwner.controller.signal.aborted, false);
    cast.resolve({ preempted: true });
    await waitImmediate();
    assert.equal(fish.mock.callCount(), 2);
    const { signal } = bot.pathfinderOwner.controller;
    t.mock.timers.tick(720000 - 1);
    assert.equal(signal.aborted, false);
    t.mock.timers.tick(1);
    assert.equal(signal.reason, 'skill timed out');
    await running;
  });
}

test('a shorter return deadline ends fishing even when a resume supplies more time', async (t) => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: Date.now() });
  const bot = makeBot();
  const budget = { startedAtMs: Date.now(), durationMs: 60000, returnReserveMs: 15000 };
  const executor = new SkillExecutor(bot, { context: { taskBudget: budget } });
  t.after(() => executor.dispose());
  const fish = t.mock.method(SKILL_REGISTRY, 'fish_until', async () => ({ ok: true }));
  fish.mock.mockImplementationOnce(async () => ({ preempted: true }));
  executor.once('skill:preempted', () => {
    t.mock.timers.tick(45000);
    budget.durationMs = 120000;
  });
  let failure;
  executor.on('queue:failure', ({ result }) => { failure = result.reason; });
  executor.enqueue({ skill: 'fish_until', params: { catches: 1 } });
  await executor.runUntilDone();
  assert.equal(fish.mock.callCount(), 1);
  assert.equal(failure, 'skill threw: skill timed out');
});

test('executor aborts the in-flight skill signal when a skill times out', async (t) => {
  const originalObserve = SKILL_REGISTRY.observe;
  const originalTimeout = config.executor.skillTimeoutMs;
  const bot = makeBot();
  const executor = new SkillExecutor(bot);
  t.after(() => executor.dispose());
  interrupts.lastReleasedAt = Date.now() - 5000;

  let signalAborted = false;
  let abortReason = null;
  SKILL_REGISTRY.observe = async (_bot, _params, ctx) => new Promise(() => {
    ctx.signal.addEventListener('abort', () => {
      signalAborted = true;
      abortReason = ctx.signal.reason;
    });
  });
  config.executor.skillTimeoutMs = 25;

  try {
    executor.enqueue([{ skill: 'observe', params: {} }]);
    await executor.runUntilDone();
  } finally {
    SKILL_REGISTRY.observe = originalObserve;
    config.executor.skillTimeoutMs = originalTimeout;
  }

  assert.equal(signalAborted, true);
  assert.equal(abortReason, 'skill timed out');
  assert.equal(bot.pathfinderOwner.controller, null);
});

test('executor ignores and logs a skill result that arrives after timeout', async (t) => {
  const originalObserve = SKILL_REGISTRY.observe;
  const originalTimeout = config.executor.skillTimeoutMs;
  const bot = makeBot();
  const executor = new SkillExecutor(bot);
  const late = deferred();
  t.after(() => executor.dispose());
  interrupts.lastReleasedAt = Date.now() - 5000;

  const results = [];
  const failures = [];
  let emptyCount = 0;
  SKILL_REGISTRY.observe = async () => late.promise;
  config.executor.skillTimeoutMs = 25;
  executor.on('skill:result', (event) => results.push(event));
  executor.on('queue:failure', (event) => failures.push(event));
  executor.on('queue:empty', () => { emptyCount += 1; });

  let records;
  try {
    ({ records } = await captureStdoutRecords(async () => {
      executor.enqueue([{ skill: 'observe', params: {} }]);
      await executor.runUntilDone();

      assert.equal(results.length, 1);
      assert.equal(results[0].result.ok, false);
      assert.equal(results[0].result.reason, 'skill threw: skill timed out');
      assert.equal(failures.length, 1);
      assert.equal(emptyCount, 0);
      assert.equal(executor.queue.length, 0);

      late.resolve({ ok: true, reason: 'late success ignored' });
      await waitImmediate();
    }));
  } finally {
    SKILL_REGISTRY.observe = originalObserve;
    config.executor.skillTimeoutMs = originalTimeout;
  }

  assert.equal(results.length, 1);
  assert.equal(failures.length, 1);
  assert.equal(emptyCount, 0);
  const lateLog = records.find((record) => record.evt === 'skill.timeout-late-result');
  assert.ok(lateLog);
  assert.equal(lateLog.skill, 'observe');
  assert.equal(lateLog.ok, true);
  assert.equal(lateLog.reason, 'late success ignored');
});

test('executor logs a skill rejection that arrives after timeout', async (t) => {
  const originalObserve = SKILL_REGISTRY.observe;
  const originalTimeout = config.executor.skillTimeoutMs;
  const bot = makeBot();
  const executor = new SkillExecutor(bot);
  const late = deferred();
  t.after(() => executor.dispose());
  interrupts.lastReleasedAt = Date.now() - 5000;

  SKILL_REGISTRY.observe = async () => late.promise;
  config.executor.skillTimeoutMs = 25;

  let records;
  try {
    ({ records } = await captureStdoutRecords(async () => {
      executor.enqueue([{ skill: 'observe', params: {} }]);
      await executor.runUntilDone();

      late.reject(new Error('late boom ignored'));
      await waitImmediate();
    }));
  } finally {
    SKILL_REGISTRY.observe = originalObserve;
    config.executor.skillTimeoutMs = originalTimeout;
  }

  const lateLog = records.find((record) => record.evt === 'skill.timeout-late-error');
  assert.ok(lateLog);
  assert.equal(lateLog.skill, 'observe');
  assert.equal(lateLog.err, 'late boom ignored');
});
