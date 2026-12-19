import assert from 'node:assert/strict';
import test from 'node:test';

import {
  buildStrategicActiveCanaryMessages,
  createStrategicActiveCanaryCoordinator,
  parseStrategicActiveCanaryReply,
} from './strategic-active-canary.js';

function publicEnvelope(id = 'e1', boundary = 1, overrides = {}) {
  return {
    envelopeId: id,
    envelopeRevision: Number(id.replace(/\D/g, '')) || boundary,
    targetBoundaryGeneration: boundary,
    publicPayload: {
      schemaVersion: 'strategy_envelope_v1',
      trigger: { type: 'run_start' },
      mission: {
        goal: 'iron_armor',
        phase: 'surface_preparation',
        checklist: {
          woodReady: false,
          ironPickaxeReady: false,
          ironArmorReady: false,
          foodReady: true,
          ironUnitsReady: false,
        },
      },
      ledger: {
        owned: { 'mission:logs': 4 },
        reserved: { 'mission:planks': 6 },
        convertible: {},
        deficit: { 'mission:iron_units': 27 },
      },
      memory: {
        totalDiscoveries: 1,
        verifiedDiscoveries: 1,
        agingDiscoveries: 0,
        byKind: { village: 1 },
      },
      deterministicBestChoiceId: 'c0',
      choices: [
        {
          choiceId: 'c0',
          kind: 'baseline',
          opportunityKinds: [],
          opportunityCount: 0,
          estimatedGain: {},
          estimatedResidualDeficit: { 'mission:iron_units': 27 },
          requiresAuthoritativeVerification: true,
          cost: {
            p75TravelExecutionSeconds: 0,
            baselineRemainingTimeSeconds: 600,
            totalSeconds: 600,
          },
          risk: {
            reliability: 0.95,
            failureUpperBound: 0.05,
            uncertaintyPenaltySeconds: 0,
            lowerBoundSeconds: 600,
            upperBoundSeconds: 600,
          },
        },
        {
          choiceId: 'c1',
          kind: 'opportunity',
          opportunityKinds: ['village'],
          opportunityCount: 1,
          estimatedGain: { 'mission:food_units': 18 },
          estimatedResidualDeficit: { 'mission:iron_units': 27 },
          requiresAuthoritativeVerification: true,
          cost: {
            p75TravelExecutionSeconds: 60,
            baselineRemainingTimeSeconds: 500,
            totalSeconds: 570,
          },
          risk: {
            reliability: 0.94,
            failureUpperBound: 0.06,
            uncertaintyPenaltySeconds: 10,
            lowerBoundSeconds: 560,
            upperBoundSeconds: 580,
          },
        },
      ],
      ...overrides,
    },
  };
}

function completed(choiceId = 'c0', justification = 'The baseline is safer.') {
  return {
    content: JSON.stringify({ choiceId, justification }),
    responseMetrics: {
      model: 'fake-deepseek',
      latencyMs: 5,
      promptTokens: 20,
      completionTokens: 8,
      totalTokens: 28,
      callCostUsd: 0,
      sessionCostUsd: 0,
      costCeilingUsd: 1,
      costCeilingStatus: 'normal',
    },
  };
}

function context(boundary = 1, overrides = {}) {
  return {
    defaultObjective: 'GATHER_WOOD',
    targetBoundaryGeneration: boundary,
    junctionRevision: boundary,
    strategyTrigger: boundary === 1 ? 'pre_mission_setup' : 'physical_command',
    signals: [],
    ...overrides,
  };
}

function snapshot(overrides = {}) {
  return {
    x: 10,
    y: 70,
    z: -2,
    worldIdentity: 'private-world-id',
    opportunityDiscoveries: [],
    ...overrides,
  };
}

function createHarness(overrides = {}) {
  const events = [];
  const latestCalls = [];
  const admissions = [];
  const expirations = [];
  const providerCalls = [];
  const opportunityCoordinator = {
    latestStrategyEnvelope(instanceId, junction) {
      latestCalls.push({ instanceId, junction });
      return publicEnvelope(`e${junction.targetBoundaryGeneration}`, junction.targetBoundaryGeneration);
    },
    admitStrategyChoice(instanceId, request, liveSnapshot, admissionContext) {
      admissions.push({ instanceId, request, liveSnapshot, admissionContext });
      if (request.choiceId === 'c0') return { ok: true, outcome: 'baseline' };
      return { ok: true, outcome: 'opportunity', decision: { decisionId: 'private-decision' } };
    },
    expireStrategyBoundary(instanceId, boundaryGeneration, reason) {
      expirations.push({ instanceId, boundaryGeneration, reason });
      return { expired: 1 };
    },
    ...overrides.opportunityCoordinator,
  };
  const complete = overrides.complete || (async (messages, options) => {
    providerCalls.push({ messages, options });
    return completed(overrides.choiceId || 'c0', overrides.justification);
  });
  const coordinator = createStrategicActiveCanaryCoordinator({
    opportunityCoordinator,
    complete,
    emit: (event) => events.push(event),
    model: 'fake-deepseek',
    config: {
      completionTimeoutMs: 100,
      shutdownDrainMs: 100,
      maxJustificationLength: 80,
      ...(overrides.config || {}),
    },
  });
  return {
    coordinator,
    events,
    latestCalls,
    admissions,
    expirations,
    providerCalls,
    opportunityCoordinator,
  };
}

test('message builder serializes only the exact active-canary schema and no private context', () => {
  const payload = publicEnvelope().publicPayload;
  const messages = buildStrategicActiveCanaryMessages(payload);
  assert.equal(messages.length, 2);
  assert.deepEqual(JSON.parse(messages[1].content), payload);
  assert.equal(messages[1].content, JSON.stringify(payload));
  assert.match(messages[0].content, /exactly two fields: choiceId and justification/);
  const serialized = JSON.stringify(messages);
  assert.doesNotMatch(serialized, /private-world-id|instanceId|junctionRevision|targetBoundaryGeneration/);
  assert.throws(() => buildStrategicActiveCanaryMessages([]), /publicPayload rejected:root/);
  assert.throws(() => buildStrategicActiveCanaryMessages({ value: 1n }), /publicPayload rejected:root_keys/);
  for (const injected of [
    { ...payload, worldId: 'PRIVATE_WORLD' },
    { ...payload, position: { x: 1, y: 2, z: 3 } },
    { ...payload, action: 'PRIVATE_ACTION' },
    { ...payload, budget: 99 },
  ]) {
    assert.throws(() => buildStrategicActiveCanaryMessages(injected), /publicPayload rejected:root_keys/);
  }
  assert.throws(() => buildStrategicActiveCanaryMessages({
    ...payload,
    ledger: { ...payload.ledger, owned: { PRIVATE_WORLD: 1 } },
  }), /ledger_owned_key/);
  assert.throws(() => buildStrategicActiveCanaryMessages({
    ...payload,
    choices: payload.choices.map((choice, index) => (
      index === 0 ? { ...choice, action: 'PRIVATE_ACTION' } : choice
    )),
  }), /choice_0_keys/);
});

test('strict reply parser accepts only a supplied opaque choice and sanitized bounded justification', () => {
  const accepted = parseStrategicActiveCanaryReply(JSON.stringify({
    choiceId: 'c1',
    justification: '  Village\nvalue\u0000 is verified.  ',
  }), ['c0', 'c1'], { maxJustificationLength: 80 });
  assert.deepEqual(accepted, {
    ok: true,
    choiceId: 'c1',
    justification: 'bounded_justification_supplied',
  });
  const operational = parseStrategicActiveCanaryReply({
    choiceId: 'c0',
    justification: 'Run /kill @e, then mine at x=12 y=64 z=-4 with command tp.',
  }, ['c0'], { maxJustificationLength: 80 });
  assert.equal(operational.ok, true);
  assert.equal(operational.justification, 'bounded_justification_supplied');
  assert.doesNotMatch(operational.justification, /kill|mine|x=|y=|z=|tp|12|64/i);
  assert.equal(parseStrategicActiveCanaryReply('bad', ['c0']).reason, 'unparseable_json');
  assert.equal(parseStrategicActiveCanaryReply([], ['c0']).reason, 'reply_must_be_object');
  assert.equal(parseStrategicActiveCanaryReply({ choiceId: 'c0' }, ['c0']).reason, 'missing_field:justification');
  assert.equal(parseStrategicActiveCanaryReply({ choiceId: 'c0', justification: 'ok', x: 1 }, ['c0']).reason, 'unexpected_field:x');
  assert.equal(parseStrategicActiveCanaryReply({ choiceId: 'unknown', justification: 'ok' }, ['c0']).reason, 'choice_not_supplied');
  assert.equal(parseStrategicActiveCanaryReply({ choiceId: 'c0', justification: '' }, ['c0']).reason, 'justification_required');
  assert.equal(parseStrategicActiveCanaryReply({ choiceId: 'c0', justification: 'x'.repeat(81) }, ['c0'], {
    maxJustificationLength: 80,
  }).reason, 'justification_too_long');
});

test('provider-invented coordinates, commands, and actions never enter canary telemetry', async () => {
  const harness = createHarness({
    choiceId: 'c0',
    justification: 'Run /kill @e, then mine at x=12 y=64 z=-4 with command tp.',
  });
  harness.coordinator.observe('telemetry', snapshot(), context(1));
  await harness.coordinator.whenIdle('telemetry');
  harness.coordinator.consumeBoundary('telemetry', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });
  const telemetry = JSON.stringify(harness.events);
  assert.doesNotMatch(telemetry, /\/kill|then mine|x=12|y=64|z=-4|command tp/i);
  assert.ok(harness.events.some((event) => (
    event.evt === 'strategy.active_canary.completed'
      && event.justification === 'bounded_justification_supplied'
  )));
});

test('a ready receipt admits only through the exact boundary CAS and justification stays telemetry-only', async () => {
  const harness = createHarness({ choiceId: 'c1', justification: '  Verified\nvalue.  ' });
  assert.equal(harness.coordinator.mode, 'active_canary');
  assert.equal(harness.coordinator.observe('bot-1', snapshot(), context(1, { junctionRevision: 11 })), true);
  await harness.coordinator.whenIdle('bot-1');

  assert.deepEqual(harness.latestCalls, [{
    instanceId: 'bot-1',
    junction: { junctionType: 'run_start', junctionRevision: 11, targetBoundaryGeneration: 1 },
  }]);
  assert.equal(harness.providerCalls.length, 1);
  assert.equal(harness.providerCalls[0].messages[1].content, JSON.stringify(publicEnvelope('e1', 1).publicPayload));
  assert.equal(Object.hasOwn(harness.providerCalls[0].options.trackedContext, 'snapshot'), false);

  const live = snapshot({ x: 11 });
  const result = harness.coordinator.consumeBoundary('bot-1', live, {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
    signals: [{ evt: 'diagnostic' }],
    deterministicIntent: { action: 'gather_tree' },
  });
  assert.deepEqual(result, {
    ok: true,
    outcome: 'opportunity',
    decision: { decisionId: 'private-decision' },
  });
  assert.equal(Object.hasOwn(result, 'justification'), false);
  assert.equal(harness.admissions.length, 1);
  assert.deepEqual(harness.admissions[0].request, {
    envelopeId: 'e1',
    envelopeRevision: 1,
    choiceId: 'c1',
  });
  assert.equal(harness.admissions[0].liveSnapshot, live);
  const admitted = harness.events.find((event) => event.evt === 'strategy.active_canary.admitted');
  assert.equal(admitted.justification, 'bounded_justification_supplied');
  assert.deepEqual(harness.coordinator.consumeBoundary('bot-1', live, { boundaryGeneration: 1 }), {
    ok: false,
    reason: 'boundary_already_consumed',
  });
});

test('baseline admission suppresses opportunity without exposing a physical decision', async () => {
  const harness = createHarness({ choiceId: 'c0' });
  harness.coordinator.observe('baseline', snapshot(), context(1));
  await harness.coordinator.whenIdle('baseline');
  assert.deepEqual(harness.coordinator.consumeBoundary('baseline', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: true, outcome: 'baseline' });
  assert.equal(harness.admissions.length, 1);
});

test('ordinary polling and position-only discovery churn cannot trigger provider calls', async () => {
  const discovery = {
    id: 'village-a',
    type: 'village',
    x: 40,
    y: 70,
    z: 80,
    observedAtMs: 100,
    travelP75Seconds: 20,
    signals: ['access_proven', 'hazard_free', 'executor_ready'],
    contentsKnown: false,
  };
  const harness = createHarness();
  harness.coordinator.observe('poll', snapshot({ opportunityDiscoveries: [discovery] }), context(1));
  await harness.coordinator.whenIdle('poll');
  harness.coordinator.consumeBoundary('poll', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });

  for (let index = 0; index < 20; index += 1) {
    const changedOnlyByMotion = {
      ...discovery,
      x: 40 + index,
      y: 69 + (index % 2),
      z: 80 - index,
      observedAtMs: 200 + index,
      travelP75Seconds: 20 + index,
    };
    assert.equal(harness.coordinator.observe('poll', snapshot({
      x: 10 + index,
      opportunityDiscoveries: [changedOnlyByMotion],
    }), context(2, { strategyTrigger: 'physical_command' })), false,
    `index=${index} latest=${JSON.stringify(harness.latestCalls.at(-1))}`);
  }
  assert.equal(harness.latestCalls.length, 1);
  assert.equal(harness.providerCalls.length, 1);

  const inspected = { ...discovery, contentsKnown: true, items: { 'minecraft:iron_ingot': 3 } };
  assert.equal(harness.coordinator.observe('poll', snapshot({ opportunityDiscoveries: [inspected] }), context(2)), true);
  await harness.coordinator.whenIdle('poll');
  assert.equal(harness.providerCalls.length, 2);
  assert.equal(harness.latestCalls[1].junction.junctionType, 'material_discovery_change');
});

test('broad phase change queues once while same-phase objective changes do not', async () => {
  const harness = createHarness();
  harness.coordinator.observe('phase', snapshot(), context(1));
  await harness.coordinator.whenIdle('phase');
  harness.coordinator.consumeBoundary('phase', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });
  assert.equal(harness.coordinator.observe('phase', snapshot(), context(2, {
    defaultObjective: 'MINE_STONE',
  })), false);
  assert.equal(harness.coordinator.observe('phase', snapshot(), context(2, {
    defaultObjective: 'DESCEND',
  })), true);
  await harness.coordinator.whenIdle('phase');
  assert.equal(harness.latestCalls.at(-1).junction.junctionType, 'phase_transition');
  harness.coordinator.consumeBoundary('phase', snapshot(), {
    boundaryGeneration: 2,
    defaultObjective: 'DESCEND',
  });
  assert.equal(harness.coordinator.observe('phase', snapshot(), context(3, {
    defaultObjective: 'MINE_IRON',
  })), false);
});

test('only the second distinct failure of one objective queues a repeated-failure call', async () => {
  const harness = createHarness();
  harness.coordinator.observe('failure', snapshot(), context(1));
  await harness.coordinator.whenIdle('failure');
  harness.coordinator.consumeBoundary('failure', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });
  const failed = (commandId, reason) => context(2, {
    strategyTrigger: 'physical_command',
    deterministicIntent: { commandId },
    signals: [{ evt: 'mission.objective.failed', objective: 'GATHER_WOOD', reason }],
  });
  assert.equal(harness.coordinator.observe('failure', snapshot(), failed('cmd-1', 'terrain')), false);
  assert.equal(harness.coordinator.observe('failure', snapshot(), failed('cmd-1', 'terrain')), false);
  assert.equal(harness.coordinator.observe('failure', snapshot(), failed('cmd-2', 'timeout')), true);
  await harness.coordinator.whenIdle('failure');
  assert.equal(harness.latestCalls.length, 2);
  assert.equal(harness.latestCalls.at(-1).junction.junctionType, 'repeated_failure');
  assert.equal(harness.coordinator.observe('failure', snapshot(), failed('cmd-3', 'blocked')), false);
});

test('verified opportunity outcome queues once for its stable outcome identity', async () => {
  const harness = createHarness();
  harness.coordinator.observe('outcome', snapshot(), context(1));
  await harness.coordinator.whenIdle('outcome');
  harness.coordinator.consumeBoundary('outcome', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });
  const outcome = context(2, {
    strategyTrigger: 'verified_opportunity_outcome',
    verifiedOpportunityOutcome: 'complete',
    detourId: 'detour-1',
  });
  assert.equal(harness.coordinator.observe('outcome', snapshot(), outcome), true);
  await harness.coordinator.whenIdle('outcome');
  assert.equal(harness.coordinator.observe('outcome', snapshot(), outcome), false);
  assert.equal(harness.latestCalls.at(-1).junction.junctionType, 'verified_opportunity_outcome');
});

test('one in-flight request retains only the latest pending sparse junction', async () => {
  let resolveFirst;
  let calls = 0;
  const first = new Promise((resolve) => { resolveFirst = resolve; });
  const harness = createHarness({
    complete: async () => {
      calls += 1;
      return calls === 1 ? first : completed('c0', `call ${calls}`);
    },
  });
  assert.equal(harness.coordinator.observe('queue', snapshot(), context(1)), true);
  assert.equal(harness.coordinator.observe('queue', snapshot({ opportunityDiscoveries: [{
    id: 'hay-1', type: 'hay', count: 1,
  }] }), context(2)), true);
  assert.equal(harness.coordinator.observe('queue', snapshot({ opportunityDiscoveries: [{
    id: 'hay-1', type: 'hay', count: 2,
  }] }), context(3)), true);
  resolveFirst(completed('c0', 'first'));
  await harness.coordinator.whenIdle('queue');
  assert.equal(calls, 2);
  assert.equal(harness.latestCalls.length, 3);
  assert.equal(harness.events.filter((event) => event.evt === 'strategy.active_canary.coalesced').length, 2);
  assert.ok(harness.events.some((event) => (
    event.evt === 'strategy.active_canary.rejected' && event.reason === 'superseded_pending'
  )));
  assert.ok(harness.events.some((event) => (
    event.evt === 'strategy.active_canary.rejected' && event.reason === 'ready_receipt_superseded'
  )));
  assert.deepEqual(harness.coordinator.consumeBoundary('queue', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.deepEqual(harness.coordinator.consumeBoundary('queue', snapshot(), {
    boundaryGeneration: 2,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.deepEqual(harness.coordinator.consumeBoundary('queue', snapshot(), {
    boundaryGeneration: 3,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: true, outcome: 'baseline' });
});

test('a strictly newer same-boundary pending result replaces an older ready receipt', async () => {
  let resolveFirst;
  let providerCall = 0;
  let envelopeRevision = 0;
  const first = new Promise((resolve) => { resolveFirst = resolve; });
  const harness = createHarness({
    opportunityCoordinator: {
      latestStrategyEnvelope(_instanceId, junction) {
        envelopeRevision += 1;
        return publicEnvelope(`e${envelopeRevision}`, junction.targetBoundaryGeneration);
      },
    },
    complete: async () => {
      providerCall += 1;
      return providerCall === 1 ? first : completed('c1', 'newer receipt');
    },
  });
  assert.equal(harness.coordinator.observe('same-boundary', snapshot(), context(1)), true);
  assert.equal(harness.coordinator.observe('same-boundary', snapshot({
    opportunityDiscoveries: [{ id: 'hay-1', type: 'hay', count: 2 }],
  }), context(1)), true);
  resolveFirst(completed('c0', 'older receipt'));
  await harness.coordinator.whenIdle('same-boundary');
  const result = harness.coordinator.consumeBoundary('same-boundary', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  });
  assert.deepEqual(result, {
    ok: true,
    outcome: 'opportunity',
    decision: { decisionId: 'private-decision' },
  });
  assert.deepEqual(harness.admissions[0].request, {
    envelopeId: 'e2',
    envelopeRevision: 2,
    choiceId: 'c1',
  });
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'ready_receipt_superseded'));
});

test('an exact boundary with an unfinished provider falls back immediately and late output cannot apply', async () => {
  let resolveProvider;
  const pending = new Promise((resolve) => { resolveProvider = resolve; });
  const harness = createHarness({ complete: () => pending });
  harness.coordinator.observe('late', snapshot(), context(1));
  assert.deepEqual(harness.coordinator.consumeBoundary('late', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.deepEqual(harness.expirations, [{
    instanceId: 'late', boundaryGeneration: 1, reason: 'not_ready',
  }]);
  resolveProvider(completed('c1', 'too late'));
  await harness.coordinator.whenIdle('late');
  assert.equal(harness.admissions.length, 0);
  assert.ok(harness.events.some((event) => (
    event.evt === 'strategy.active_canary.rejected' && event.reason === 'late_after_boundary'
  )));
});

test('the monotonic closed-boundary watermark rejects very late output beyond replay-cache history', async () => {
  let resolveProvider;
  const pending = new Promise((resolve) => { resolveProvider = resolve; });
  let providerCalls = 0;
  const harness = createHarness({
    complete: async () => {
      providerCalls += 1;
      return providerCalls === 1 ? pending : completed('c0', 'fresh boundary');
    },
  });
  harness.coordinator.observe('watermark', snapshot(), context(1));
  for (let boundary = 1; boundary <= 80; boundary += 1) {
    const result = harness.coordinator.consumeBoundary('watermark', snapshot(), {
      boundaryGeneration: boundary,
      defaultObjective: 'GATHER_WOOD',
    });
    assert.equal(result.ok, false);
  }
  resolveProvider(completed('c1', 'obsolete boundary one result'));
  await harness.coordinator.whenIdle('watermark');
  assert.equal(harness.admissions.length, 0);
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'late_after_boundary'));

  assert.equal(harness.coordinator.observe('watermark', snapshot({
    opportunityDiscoveries: [{ id: 'village-new', type: 'village', contentsKnown: false }],
  }), context(81)), true);
  await harness.coordinator.whenIdle('watermark');
  assert.deepEqual(harness.coordinator.consumeBoundary('watermark', snapshot(), {
    boundaryGeneration: 81,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: true, outcome: 'baseline' });
  assert.equal(harness.admissions.length, 1);
  assert.equal(harness.admissions[0].request.envelopeId, 'e81');
});

test('an earlier boundary keeps a future receipt; a later boundary expires an old receipt', async () => {
  const future = createHarness();
  future.coordinator.observe('future', snapshot(), context(2));
  await future.coordinator.whenIdle('future');
  assert.deepEqual(future.coordinator.consumeBoundary('future', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.deepEqual(future.coordinator.consumeBoundary('future', snapshot(), {
    boundaryGeneration: 2,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: true, outcome: 'baseline' });

  const old = createHarness();
  old.coordinator.observe('old', snapshot(), context(1));
  await old.coordinator.whenIdle('old');
  assert.deepEqual(old.coordinator.consumeBoundary('old', snapshot(), {
    boundaryGeneration: 2,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.equal(old.admissions.length, 0);
  assert.ok(old.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'late_receipt'));
});

test('provider errors, malformed replies, and unknown choices fail closed', async (t) => {
  const cases = [
    ['provider_error', async () => { throw new Error('secret provider detail'); }],
    ['unparseable_json', async () => ({ content: 'not json' })],
    ['choice_not_supplied', async () => completed('invented', 'unsafe')],
  ];
  for (const [expected, complete] of cases) {
    await t.test(expected, async () => {
      const harness = createHarness({ complete });
      harness.coordinator.observe(expected, snapshot(), context(1));
      await harness.coordinator.whenIdle(expected);
      assert.equal(harness.admissions.length, 0);
      assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
        && event.reason === expected));
      assert.doesNotMatch(JSON.stringify(harness.events), /secret provider detail/);
      assert.deepEqual(harness.coordinator.consumeBoundary(expected, snapshot(), {
        boundaryGeneration: 1,
      }), { ok: false, reason: 'not_ready' });
    });
  }
});

test('provider timeout aborts the request and leaves no admissible receipt', async () => {
  let aborted = false;
  const harness = createHarness({
    config: { completionTimeoutMs: 5 },
    complete(_messages, options) {
      return new Promise((_resolve, reject) => {
        options.signal.addEventListener('abort', () => {
          aborted = true;
          const error = new Error('timed out');
          error.name = 'AbortError';
          reject(error);
        }, { once: true });
      });
    },
  });
  harness.coordinator.observe('timeout', snapshot(), context(1));
  await harness.coordinator.whenIdle('timeout');
  assert.equal(aborted, true);
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'provider_timeout'));
  assert.deepEqual(harness.coordinator.consumeBoundary('timeout', snapshot(), {
    boundaryGeneration: 1,
  }), { ok: false, reason: 'not_ready' });
});

test('a failed code-side admission expires the boundary and falls back without leaking the receipt', async () => {
  const harness = createHarness({
    choiceId: 'c1',
    opportunityCoordinator: {
      admitStrategyChoice() {
        return { ok: false, reason: 'stale_ledger' };
      },
    },
  });
  harness.coordinator.observe('cas', snapshot(), context(1));
  await harness.coordinator.whenIdle('cas');
  assert.deepEqual(harness.coordinator.consumeBoundary('cas', snapshot(), {
    boundaryGeneration: 1,
    defaultObjective: 'GATHER_WOOD',
  }), { ok: false, reason: 'not_ready' });
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'stale_ledger'));
  assert.equal(harness.expirations.at(-1).reason, 'stale_ledger');
});

test('invalid or unavailable envelopes never invoke the provider', () => {
  const harness = createHarness({
    opportunityCoordinator: {
      latestStrategyEnvelope() { return null; },
    },
  });
  assert.equal(harness.coordinator.observe('none', snapshot(), context(1)), false);
  assert.equal(harness.providerCalls.length, 0);
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.fallback'
    && event.reason === 'envelope_unavailable'));
});

test('shutdown aborts the in-flight provider, discards latest pending work, and drains', async () => {
  let providerCalls = 0;
  let sawAbort = false;
  const harness = createHarness({
    complete(_messages, options) {
      providerCalls += 1;
      return new Promise((resolve, reject) => {
        options.signal.addEventListener('abort', () => {
          sawAbort = true;
          const error = new Error('aborted');
          error.name = 'AbortError';
          reject(error);
        }, { once: true });
      });
    },
  });
  harness.coordinator.observe('shutdown', snapshot(), context(1));
  harness.coordinator.observe('shutdown', snapshot({ opportunityDiscoveries: [{
    id: 'bed-1', type: 'bed', count: 1,
  }] }), context(2));
  await harness.coordinator.shutdown();
  assert.equal(sawAbort, true);
  assert.equal(providerCalls, 1);
  await harness.coordinator.whenIdle('shutdown');
  assert.equal(harness.coordinator.observe('shutdown', snapshot(), context(3)), false);
  assert.ok(harness.events.some((event) => event.evt === 'strategy.active_canary.rejected'
    && event.reason === 'shutdown'));
});
