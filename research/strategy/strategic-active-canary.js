export const DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG = Object.freeze({
  completionTimeoutMs: 60_000,
  shutdownDrainMs: 1_000,
  maxJustificationLength: 600,
  maxTokens: 512,
  maxSeenEnvelopes: 128,
  maxConsumedBoundaries: 64,
});

const ALLOWED_REPLY_KEYS = Object.freeze(['choiceId', 'justification']);
const ALLOWED_REPLY_KEY_SET = new Set(ALLOWED_REPLY_KEYS);

const PUBLIC_PAYLOAD_KEYS = Object.freeze([
  'schemaVersion', 'trigger', 'mission', 'ledger', 'memory',
  'deterministicBestChoiceId', 'choices',
]);
const PUBLIC_TRIGGER_TYPES = new Set([
  'run_start',
  'phase_transition',
  'material_discovery_change',
  'verified_opportunity_outcome',
  'repeated_failure',
]);
const PUBLIC_MISSION_GOALS = new Set(['diamond', 'iron_pickaxe', 'iron_armor']);
const PUBLIC_MISSION_PHASES = new Set([
  'surface_preparation', 'mining_setup', 'underground_iron', 'survival', 'complete',
]);
const PUBLIC_CHECKLIST_KEYS = Object.freeze([
  'woodReady', 'ironPickaxeReady', 'ironArmorReady', 'foodReady', 'ironUnitsReady',
]);
const PUBLIC_LEDGER_KEYS = Object.freeze(['owned', 'reserved', 'convertible', 'deficit']);
const PUBLIC_MEMORY_KEYS = Object.freeze([
  'totalDiscoveries', 'verifiedDiscoveries', 'agingDiscoveries', 'byKind',
]);
const PUBLIC_DISCOVERY_KINDS = new Set([
  'unknown', 'village', 'villager', 'iron_golem', 'hay', 'bed', 'container',
  'exposed_stone', 'exposed_iron', 'exposed_coal', 'passive_food', 'ruined_portal',
]);
const PUBLIC_OPPORTUNITY_KINDS = new Set(['village', 'iron_golem']);
const PUBLIC_CHOICE_KEYS = Object.freeze([
  'choiceId', 'kind', 'opportunityKinds', 'opportunityCount', 'estimatedGain',
  'estimatedResidualDeficit', 'requiresAuthoritativeVerification', 'cost', 'risk',
]);
const PUBLIC_COST_KEYS = Object.freeze([
  'p75TravelExecutionSeconds', 'baselineRemainingTimeSeconds', 'totalSeconds',
]);
const PUBLIC_RISK_KEYS = Object.freeze([
  'reliability', 'failureUpperBound', 'uncertaintyPenaltySeconds',
  'lowerBoundSeconds', 'upperBoundSeconds',
]);
const PUBLIC_RESOURCE_KEYS = new Set([
  'mission:wood_complete', 'mission:equipped_iron_armor', 'mission:fed',
  'mission:food_units', 'mission:iron_units', 'mission:logs', 'mission:planks',
  'mission:beds', 'mission:wool',
  'minecraft:crafting_table', 'minecraft:furnace', 'minecraft:stick',
  'minecraft:cobblestone', 'minecraft:coal', 'minecraft:charcoal',
  'minecraft:wooden_pickaxe', 'minecraft:stone_pickaxe', 'minecraft:stone_sword',
  'minecraft:iron_pickaxe', 'minecraft:iron_sword', 'minecraft:diamond_pickaxe',
  'minecraft:raw_iron', 'minecraft:iron_ingot', 'minecraft:diamond',
  'minecraft:iron_helmet', 'minecraft:iron_chestplate', 'minecraft:iron_leggings',
  'minecraft:iron_boots', 'minecraft:bread', 'minecraft:apple',
  'minecraft:golden_apple', 'minecraft:hay_block', 'minecraft:wheat',
  'minecraft:bucket', 'minecraft:water_bucket', 'minecraft:flint',
  'minecraft:flint_and_steel', 'minecraft:gravel', 'minecraft:string',
  'minecraft:bow', 'minecraft:arrow', 'minecraft:gold_ingot',
  'minecraft:raw_gold', 'minecraft:golden_boots', 'minecraft:obsidian',
  'minecraft:ender_pearl', 'minecraft:blaze_rod', 'minecraft:blaze_powder',
  'minecraft:ender_eye',
]);
const PUBLIC_CHOICE_ID = /^c[0-7]$/;

const ACTIVE_CANARY_INSTRUCTION = [
  'Select exactly one code-generated strategic choice from the supplied public envelope.',
  'Treat choice identifiers as opaque.',
  'Return JSON only with exactly two fields: choiceId and justification.',
  'Do not invent or return actions, coordinates, targets, routes, budgets, quantities, combat mechanics, or additional fields.',
].join(' ');

/**
 * Build the only provider-visible active-canary messages. The caller owns the
 * public envelope; this function deliberately adds no snapshot, instance,
 * junction, memory, or physical-executor context to the serialized payload.
 */
export function buildStrategicActiveCanaryMessages(publicPayload) {
  const normalized = normalizePublicPayload(publicPayload);
  const serialized = JSON.stringify(normalized);
  return [
    { role: 'system', content: ACTIVE_CANARY_INSTRUCTION },
    { role: 'user', content: serialized },
  ];
}

/**
 * Parse a provider reply without carrying any provider prose into authority.
 * The sanitized justification is suitable for bounded telemetry only.
 */
export function parseStrategicActiveCanaryReply(content, suppliedChoiceIds = [], input = {}) {
  const maxJustificationLength = positiveInteger(
    input.maxJustificationLength,
    DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.maxJustificationLength,
  );
  let value;
  try {
    value = typeof content === 'string' ? JSON.parse(content) : content;
  } catch {
    return { ok: false, reason: 'unparseable_json' };
  }
  if (!isPlainObject(value)) return { ok: false, reason: 'reply_must_be_object' };

  const keys = Object.keys(value);
  const unexpected = keys.find((key) => !ALLOWED_REPLY_KEY_SET.has(key));
  if (unexpected) return { ok: false, reason: `unexpected_field:${safeToken(unexpected, 80)}` };
  const missing = ALLOWED_REPLY_KEYS.find((key) => !Object.hasOwn(value, key));
  if (missing) return { ok: false, reason: `missing_field:${missing}` };
  if (keys.length !== ALLOWED_REPLY_KEYS.length) return { ok: false, reason: 'reply_field_count' };

  if (typeof value.choiceId !== 'string') return { ok: false, reason: 'choice_id_required' };
  const choiceId = value.choiceId.trim();
  const choices = new Set(normalizeChoiceIds(suppliedChoiceIds));
  if (!choiceId || !choices.has(choiceId)) {
    return { ok: false, reason: 'choice_not_supplied', choiceId: safeToken(choiceId, 96) || null };
  }
  if (typeof value.justification !== 'string') {
    return { ok: false, reason: 'justification_required', choiceId };
  }
  const justificationLength = normalizedTelemetryLength(value.justification);
  if (justificationLength === 0) return { ok: false, reason: 'justification_required', choiceId };
  if (justificationLength > maxJustificationLength) {
    return { ok: false, reason: 'justification_too_long', choiceId };
  }
  const justification = sanitizeJustificationTelemetry(value.justification);
  return { ok: true, choiceId, justification };
}

/**
 * Non-blocking strategic canary coordinator. A model response is only a
 * boundary-scoped receipt. `consumeBoundary` is the sole path to the injected
 * opportunity coordinator's physical admission CAS.
 */
export function createStrategicActiveCanaryCoordinator(opts = {}) {
  const opportunityCoordinator = opts.opportunityCoordinator;
  if (typeof opportunityCoordinator?.latestStrategyEnvelope !== 'function') {
    throw new TypeError('active canary requires opportunityCoordinator.latestStrategyEnvelope');
  }
  if (typeof opportunityCoordinator?.admitStrategyChoice !== 'function') {
    throw new TypeError('active canary requires opportunityCoordinator.admitStrategyChoice');
  }
  if (typeof opts.complete !== 'function') {
    throw new TypeError('active canary requires opts.complete(messages, options)');
  }

  const config = resolveConfig(opts.config || {});
  const complete = opts.complete;
  const emit = typeof opts.emit === 'function' ? opts.emit : () => {};
  const now = typeof opts.now === 'function' ? opts.now : () => Date.now();
  const model = typeof opts.model === 'string' && opts.model.trim() ? opts.model.trim() : null;
  const entries = new Map();
  let shuttingDown = false;

  function getEntry(instanceId) {
    let entry = entries.get(instanceId);
    if (!entry) {
      entry = {
        inFlight: null,
        pending: null,
        ready: null,
        idlePromise: null,
        resolveIdle: null,
        seenEnvelopeKeys: new Map(),
        // Boundary generations are monotonically opened by mission-brain. A
        // monotonic watermark is authority; unlike a bounded replay cache it
        // cannot forget an old closed boundary and later admit its response.
        highestClosedBoundary: 0,
        runStarted: false,
        lastQueuedPhase: null,
        lastQueuedDiscoveryDigest: null,
        seenOutcomeKeys: new Map(),
        failureObjective: null,
        failureStreak: 0,
        failureEpoch: 0,
        lastFailureObservationKey: null,
        pendingFailureJunction: null,
        junctionRevisions: new Map(),
        junctionSequence: 0,
      };
      entries.set(instanceId, entry);
    }
    return entry;
  }

  function startIdle(entry) {
    if (entry.idlePromise) return;
    entry.idlePromise = new Promise((resolve) => { entry.resolveIdle = resolve; });
  }

  function finishIdle(entry) {
    if (entry.inFlight || entry.pending) return;
    entry.resolveIdle?.();
    entry.idlePromise = null;
    entry.resolveIdle = null;
  }

  function emitRejected(instanceId, task, reason, extra = {}) {
    emit({
      evt: 'strategy.active_canary.rejected',
      instanceId,
      trigger: task?.junctionType || null,
      targetBoundaryGeneration: task?.targetBoundaryGeneration ?? null,
      envelopeId: task?.envelopeId || null,
      envelopeRevision: task?.envelopeRevision ?? null,
      choiceId: extra.choiceId || null,
      reason: safeToken(reason, 160),
      ...withoutUndefined(extra, ['choiceId']),
    });
  }

  function emitFallback(instanceId, task, reason, extra = {}) {
    emit({
      evt: 'strategy.active_canary.fallback',
      instanceId,
      trigger: task?.junctionType || null,
      targetBoundaryGeneration: task?.targetBoundaryGeneration ?? null,
      envelopeId: task?.envelopeId || null,
      reason: safeToken(reason, 160),
      ...extra,
    });
  }

  function markConsumed(entry, boundaryGeneration) {
    entry.highestClosedBoundary = Math.max(entry.highestClosedBoundary, boundaryGeneration);
  }

  function boundaryClosed(entry, boundaryGeneration) {
    return boundaryGeneration <= entry.highestClosedBoundary;
  }

  function expireOpportunityBoundary(instanceId, boundaryGeneration, reason) {
    if (typeof opportunityCoordinator.expireStrategyBoundary !== 'function') return;
    try {
      opportunityCoordinator.expireStrategyBoundary(instanceId, boundaryGeneration, reason);
    } catch {
      // Expiration is conservative cleanup only. A failure cannot admit work.
    }
  }

  async function execute(instanceId, entry, running) {
    const { task, controller } = running;
    if (boundaryClosed(entry, task.targetBoundaryGeneration)) {
      emitRejected(instanceId, task, 'late_after_boundary');
      emitFallback(instanceId, task, 'late_after_boundary');
      return;
    }

    let messages;
    try {
      messages = buildStrategicActiveCanaryMessages(task.publicPayload);
    } catch {
      emitRejected(instanceId, task, 'invalid_public_payload');
      emitFallback(instanceId, task, 'invalid_public_payload');
      return;
    }

    const startedAtMs = now();
    emit({
      evt: 'strategy.active_canary.started',
      instanceId,
      trigger: task.junctionType,
      targetBoundaryGeneration: task.targetBoundaryGeneration,
      envelopeId: task.envelopeId,
      envelopeRevision: task.envelopeRevision,
      choiceIds: [...task.choiceIds],
      model,
    });

    try {
      const result = await completionWithAbort(
        (signal) => complete(messages, {
          model,
          maxTokens: config.maxTokens,
          temperature: 0,
          responseFormatJson: true,
          timeoutMs: config.completionTimeoutMs,
          signal,
          metricsSource: 'fabric_strategy_active_canary',
          trackedContext: {
            instanceId,
            purpose: 'strategy_active_canary',
            envelopeId: task.envelopeId,
            targetBoundaryGeneration: task.targetBoundaryGeneration,
          },
        }),
        controller,
        config.completionTimeoutMs,
      );
      const parsed = parseStrategicActiveCanaryReply(result?.content, task.choiceIds, config);
      if (!parsed.ok) {
        emitRejected(instanceId, task, parsed.reason, { choiceId: parsed.choiceId || null });
        emitFallback(instanceId, task, parsed.reason);
        return;
      }
      if (shuttingDown || boundaryClosed(entry, task.targetBoundaryGeneration)) {
        emitRejected(instanceId, task, 'late_after_boundary', { choiceId: parsed.choiceId });
        emitFallback(instanceId, task, 'late_after_boundary');
        return;
      }
      if (entry.ready) {
        const order = compareReceiptOrder(task, entry.ready);
        if (order <= 0) {
          emitRejected(instanceId, task, 'stale_ready_result', { choiceId: parsed.choiceId });
          emitFallback(instanceId, task, 'stale_ready_result');
          return;
        }
        const superseded = entry.ready;
        entry.ready = null;
        if (superseded.targetBoundaryGeneration < task.targetBoundaryGeneration) {
          expireOpportunityBoundary(
            instanceId,
            superseded.targetBoundaryGeneration,
            'ready_receipt_superseded',
          );
        }
        emitRejected(instanceId, superseded, 'ready_receipt_superseded', {
          choiceId: superseded.choiceId,
          replacementEnvelopeId: task.envelopeId,
          replacementBoundaryGeneration: task.targetBoundaryGeneration,
        });
      }
      entry.ready = Object.freeze({
        envelopeId: task.envelopeId,
        envelopeRevision: task.envelopeRevision,
        targetBoundaryGeneration: task.targetBoundaryGeneration,
        junctionType: task.junctionType,
        choiceId: parsed.choiceId,
        justification: parsed.justification,
        completedAtMs: now(),
      });
      emit({
        evt: 'strategy.active_canary.completed',
        instanceId,
        trigger: task.junctionType,
        targetBoundaryGeneration: task.targetBoundaryGeneration,
        envelopeId: task.envelopeId,
        envelopeRevision: task.envelopeRevision,
        choiceId: parsed.choiceId,
        justification: parsed.justification,
        ...publicCompletionFields(result?.responseMetrics, now() - startedAtMs, model),
      });
    } catch (error) {
      const reason = classifyCompletionError(error, controller.signal, shuttingDown);
      emitRejected(instanceId, task, reason);
      emitFallback(instanceId, task, reason);
    }
  }

  function finish(instanceId, entry, running) {
    if (entry.inFlight === running) entry.inFlight = null;
    if (!shuttingDown && entry.pending) {
      const next = entry.pending;
      entry.pending = null;
      if (boundaryClosed(entry, next.targetBoundaryGeneration)) {
        emitRejected(instanceId, next, 'late_before_provider_start');
        emitFallback(instanceId, next, 'late_before_provider_start');
        finishIdle(entry);
      } else {
        start(instanceId, entry, next);
      }
      return;
    }
    entry.pending = null;
    finishIdle(entry);
  }

  function start(instanceId, entry, task) {
    startIdle(entry);
    const running = { task, controller: new AbortController(), promise: null };
    entry.inFlight = running;
    running.promise = execute(instanceId, entry, running)
      .finally(() => finish(instanceId, entry, running));
  }

  function queue(instanceId, entry, task) {
    const key = envelopeKey(task);
    if (entry.seenEnvelopeKeys.has(key)) return false;
    boundedMapSet(entry.seenEnvelopeKeys, key, true, config.maxSeenEnvelopes);
    if (!entry.inFlight) {
      start(instanceId, entry, task);
      return true;
    }
    const displaced = entry.pending;
    entry.pending = task;
    if (displaced) {
      emitRejected(instanceId, displaced, 'superseded_pending');
      emitFallback(instanceId, displaced, 'superseded_pending');
    }
    emit({
      evt: 'strategy.active_canary.coalesced',
      instanceId,
      trigger: task.junctionType,
      targetBoundaryGeneration: task.targetBoundaryGeneration,
      envelopeId: task.envelopeId,
      inFlightEnvelopeId: entry.inFlight.task.envelopeId,
      displacedEnvelopeId: displaced?.envelopeId || null,
    });
    return true;
  }

  function observe(instanceId, _snapshot = {}, context = {}) {
    if (shuttingDown) return false;
    const entry = getEntry(instanceId);
    const sparse = classifySparseJunction(entry, _snapshot, context, config);
    if (!sparse) return false;
    const targetBoundaryGeneration = positiveIntegerOrNull(
      context.targetBoundaryGeneration ?? context.boundaryGeneration,
    );
    if (targetBoundaryGeneration === null) {
      emitFallback(instanceId, null, 'invalid_target_boundary');
      return false;
    }
    const junctionType = sparse.type;
    let junctionRevision = entry.junctionRevisions.get(sparse.key);
    if (junctionRevision === undefined) {
      const suppliedRevision = nonNegativeIntegerOrNull(context.junctionRevision);
      if (suppliedRevision !== null && suppliedRevision > entry.junctionSequence) {
        entry.junctionSequence = suppliedRevision;
      } else {
        entry.junctionSequence += 1;
      }
      junctionRevision = entry.junctionSequence;
      entry.junctionRevisions.set(sparse.key, junctionRevision);
    }
    let raw;
    try {
      raw = opportunityCoordinator.latestStrategyEnvelope(instanceId, {
        junctionType,
        junctionRevision,
        targetBoundaryGeneration,
      });
    } catch {
      emitFallback(instanceId, { junctionType, targetBoundaryGeneration }, 'envelope_unavailable');
      return false;
    }
    const normalized = normalizeEnvelope(raw, targetBoundaryGeneration, junctionType);
    if (!normalized.ok) {
      emitFallback(
        instanceId,
        { junctionType, targetBoundaryGeneration },
        normalized.reason,
      );
      return false;
    }
    const queued = queue(instanceId, entry, normalized.task);
    if (queued) {
      commitSparseJunction(entry, sparse, config);
      entry.junctionRevisions.delete(sparse.key);
    }
    return queued;
  }

  function consumeBoundary(instanceId, snapshot = {}, context = {}) {
    const boundaryGeneration = positiveIntegerOrNull(
      context.boundaryGeneration ?? context.targetBoundaryGeneration,
    );
    if (boundaryGeneration === null) return { ok: false, reason: 'not_ready' };
    const entry = getEntry(instanceId);
    if (boundaryClosed(entry, boundaryGeneration)) {
      emitFallback(instanceId, entry.ready, 'boundary_already_consumed', { boundaryGeneration });
      return { ok: false, reason: 'boundary_already_consumed' };
    }
    markConsumed(entry, boundaryGeneration);

    const receipt = entry.ready;
    if (!receipt) {
      expireOpportunityBoundary(instanceId, boundaryGeneration, 'not_ready');
      emitFallback(instanceId, null, 'not_ready', { boundaryGeneration });
      return { ok: false, reason: 'not_ready' };
    }
    if (receipt.targetBoundaryGeneration > boundaryGeneration) {
      expireOpportunityBoundary(instanceId, boundaryGeneration, 'receipt_for_later_boundary');
      emitFallback(instanceId, receipt, 'receipt_for_later_boundary', { boundaryGeneration });
      return { ok: false, reason: 'not_ready' };
    }
    if (receipt.targetBoundaryGeneration < boundaryGeneration) {
      entry.ready = null;
      expireOpportunityBoundary(instanceId, boundaryGeneration, 'late_receipt');
      emitRejected(instanceId, receipt, 'late_receipt', { choiceId: receipt.choiceId });
      emitFallback(instanceId, receipt, 'late_receipt', { boundaryGeneration });
      return { ok: false, reason: 'not_ready' };
    }

    entry.ready = null;
    let admission;
    try {
      admission = opportunityCoordinator.admitStrategyChoice(
        instanceId,
        {
          envelopeId: receipt.envelopeId,
          envelopeRevision: receipt.envelopeRevision,
          choiceId: receipt.choiceId,
        },
        snapshot,
        {
          boundaryGeneration,
          defaultObjective: context.defaultObjective,
          signals: context.signals,
          deterministicIntent: context.deterministicIntent,
        },
      );
    } catch {
      admission = { ok: false, reason: 'admission_error' };
    }
    if (admission && typeof admission.then === 'function') {
      admission = { ok: false, reason: 'asynchronous_admission_forbidden' };
    }
    const normalized = normalizeAdmission(admission);
    if (!normalized.ok) {
      expireOpportunityBoundary(instanceId, boundaryGeneration, normalized.reason);
      emitRejected(instanceId, receipt, normalized.reason, { choiceId: receipt.choiceId });
      emitFallback(instanceId, receipt, normalized.reason, { boundaryGeneration });
      return { ok: false, reason: 'not_ready' };
    }
    emit({
      evt: 'strategy.active_canary.admitted',
      instanceId,
      trigger: receipt.junctionType,
      boundaryGeneration,
      envelopeId: receipt.envelopeId,
      envelopeRevision: receipt.envelopeRevision,
      choiceId: receipt.choiceId,
      outcome: normalized.outcome,
      justification: receipt.justification,
    });
    return normalized.publicResult;
  }

  function whenIdle(instanceId) {
    return entries.get(instanceId)?.idlePromise || Promise.resolve();
  }

  function expireBoundary(instanceId, boundaryGeneration, reason = 'boundary_expired') {
    const generation = positiveIntegerOrNull(boundaryGeneration);
    if (generation === null) return Object.freeze({ ok: false, reason: 'invalid_boundary' });
    const entry = getEntry(instanceId);
    markConsumed(entry, generation);
    if (entry.ready?.targetBoundaryGeneration <= generation) entry.ready = null;
    expireOpportunityBoundary(instanceId, generation, safeToken(reason, 160) || 'boundary_expired');
    return Object.freeze({ ok: true, boundaryGeneration: generation });
  }

  async function shutdown() {
    if (shuttingDown) return;
    shuttingDown = true;
    const drains = [];
    for (const [instanceId, entry] of entries) {
      if (entry.pending) {
        emitRejected(instanceId, entry.pending, 'shutdown');
        emitFallback(instanceId, entry.pending, 'shutdown');
        entry.pending = null;
      }
      entry.ready = null;
      entry.inFlight?.controller.abort(new Error('active canary shutdown'));
      if (entry.idlePromise) drains.push(entry.idlePromise);
      finishIdle(entry);
    }
    if (drains.length === 0) return;
    await Promise.race([
      Promise.allSettled(drains),
      new Promise((resolve) => setTimeout(resolve, config.shutdownDrainMs)),
    ]);
  }

  return Object.freeze({
    mode: 'active_canary',
    config,
    observe,
    consumeBoundary,
    expireBoundary,
    whenIdle,
    shutdown,
  });
}

function classifySparseJunction(entry, snapshot, context, config) {
  const objective = normalizeObjective(context.defaultObjective);
  const phase = activeCanaryMissionPhase(objective);
  const discoveryDigest = semanticDiscoveryDigest(snapshot?.opportunityDiscoveries);
  updateFailureState(entry, context, objective);

  // Run start deliberately absorbs any opportunities visible in the first
  // catalog. It is one junction, not a run-start call followed immediately by
  // a duplicate discovery call over the same state.
  if (!entry.runStarted) {
    return { type: 'run_start', key: 'run_start', phase, discoveryDigest };
  }

  const outcome = verifiedOutcomeJunction(entry, context);
  if (outcome) return { ...outcome, phase, discoveryDigest };
  if (entry.pendingFailureJunction) {
    return { ...entry.pendingFailureJunction, phase, discoveryDigest };
  }
  if (entry.lastQueuedPhase !== phase) {
    return {
      type: 'phase_transition',
      key: `phase_transition:${entry.lastQueuedPhase || 'unknown'}:${phase}`,
      phase,
      discoveryDigest,
    };
  }
  if (entry.lastQueuedDiscoveryDigest !== discoveryDigest) {
    return {
      type: 'material_discovery_change',
      key: `material_discovery_change:${discoveryDigest}`,
      phase,
      discoveryDigest,
    };
  }

  // `physical_command` and `clean_opportunity_boundary` are intentionally not
  // strategic junctions. The provider is never polled merely because a player
  // moved, a catalog was repriced, or another brain snapshot arrived.
  return null;
}

function commitSparseJunction(entry, junction, config) {
  if (junction.type === 'run_start') entry.runStarted = true;
  if (junction.type === 'verified_opportunity_outcome' && junction.outcomeKey) {
    boundedMapSet(entry.seenOutcomeKeys, junction.outcomeKey, true, config.maxSeenEnvelopes);
  }
  if (junction.type === 'repeated_failure') entry.pendingFailureJunction = null;
  entry.lastQueuedPhase = junction.phase;
  entry.lastQueuedDiscoveryDigest = junction.discoveryDigest;
}

function verifiedOutcomeJunction(entry, context) {
  const trigger = safeToken(context.strategyTrigger ?? context.junctionType, 80).toLowerCase();
  if (trigger !== 'verified_opportunity_outcome' && !context.verifiedOpportunityOutcome) return null;
  const outcome = safeToken(context.verifiedOpportunityOutcome ?? 'verified', 80).toLowerCase();
  const transaction = safeToken(context.detourId ?? context.resumeToken ?? 'detour', 96);
  const outcomeKey = `${transaction}:${outcome}`;
  if (entry.seenOutcomeKeys.has(outcomeKey)) return null;
  return {
    type: 'verified_opportunity_outcome',
    key: `verified_opportunity_outcome:${outcomeKey}`,
    outcomeKey,
  };
}

function updateFailureState(entry, context, currentObjective) {
  const signals = Array.isArray(context.signals) ? context.signals : [];
  for (let index = 0; index < signals.length; index += 1) {
    const signal = signals[index];
    if (signal?.evt === 'mission.objective.complete') {
      entry.failureObjective = null;
      entry.failureStreak = 0;
      entry.failureEpoch += 1;
      entry.lastFailureObservationKey = null;
      entry.pendingFailureJunction = null;
      continue;
    }
    if (signal?.evt !== 'mission.objective.failed') continue;
    const objective = normalizeObjective(signal.objective || currentObjective);
    if (!objective) continue;
    const observationKey = [
      objective,
      safeToken(signal.reason, 120),
      positiveIntegerOrNull(context.targetBoundaryGeneration) ?? 'no-boundary',
      safeToken(context.deterministicIntent?.commandId ?? context.appliedIntent?.commandId, 96),
      index,
    ].join(':');
    if (observationKey === entry.lastFailureObservationKey) continue;
    entry.lastFailureObservationKey = observationKey;
    if (entry.failureObjective === objective) entry.failureStreak += 1;
    else {
      entry.failureObjective = objective;
      entry.failureStreak = 1;
      entry.failureEpoch += 1;
    }
    if (entry.failureStreak === 2) {
      entry.pendingFailureJunction = {
        type: 'repeated_failure',
        key: `repeated_failure:${objective}:${entry.failureEpoch}`,
      };
    }
  }
  if (entry.failureObjective && currentObjective && entry.failureObjective !== currentObjective) {
    entry.failureObjective = null;
    entry.failureStreak = 0;
    entry.lastFailureObservationKey = null;
    entry.pendingFailureJunction = null;
  }
}

function semanticDiscoveryDigest(rawDiscoveries) {
  const discoveries = (Array.isArray(rawDiscoveries) ? rawDiscoveries : [])
    .slice(0, 64)
    .map((value) => semanticDiscoveryValue(value, 0))
    .sort((left, right) => stableStringify(left).localeCompare(stableStringify(right)));
  return fingerprint(stableStringify(discoveries));
}

function semanticDiscoveryValue(value, depth) {
  if (depth > 6) return null;
  if (Array.isArray(value)) {
    return value.slice(0, 64).map((item) => semanticDiscoveryValue(item, depth + 1));
  }
  if (!value || typeof value !== 'object') {
    if (typeof value === 'string') return value.slice(0, 160);
    if (typeof value === 'number') return Number.isFinite(value) ? value : null;
    if (typeof value === 'boolean' || value === null) return value;
    return null;
  }
  const output = {};
  for (const key of Object.keys(value).sort()) {
    if (isVolatileDiscoveryKey(key)) continue;
    output[key] = semanticDiscoveryValue(value[key], depth + 1);
  }
  return output;
}

function isVolatileDiscoveryKey(key) {
  const normalized = String(key).replace(/[^A-Za-z0-9]/g, '').toLowerCase();
  return normalized === 'x'
    || normalized === 'y'
    || normalized === 'z'
    || normalized === 'position'
    || normalized === 'anchor'
    || normalized.endsWith('position')
    || normalized.endsWith('atms')
    || normalized.includes('timestamp')
    || normalized.includes('lastseen')
    || normalized.includes('distance')
    || (normalized.includes('travel') && normalized.includes('seconds'))
    || (normalized.includes('execution') && normalized.includes('seconds'))
    || normalized.includes('uncertaintypenalty')
    || normalized.includes('scoreseconds')
    || normalized.includes('costseconds');
}

function activeCanaryMissionPhase(objective) {
  if (['DESCEND_DEEP', 'MINE_DIAMOND', 'MAKE_DIAMOND_TOOLS'].includes(objective)) return 'diamond';
  if (['DESCEND', 'MINE_IRON', 'SMELT_IRON', 'MAKE_IRON_TOOLS', 'MAKE_ARMOR'].includes(objective)) {
    return 'iron';
  }
  return 'surface_tools';
}

function normalizeObjective(value) {
  return safeToken(value, 96).toUpperCase();
}

function stableStringify(value) {
  if (Array.isArray(value)) return `[${value.map(stableStringify).join(',')}]`;
  if (value && typeof value === 'object') {
    return `{${Object.keys(value).sort().map((key) => (
      `${JSON.stringify(key)}:${stableStringify(value[key])}`
    )).join(',')}}`;
  }
  return JSON.stringify(value);
}

function fingerprint(value) {
  const input = String(value);
  let hash = 0x811c9dc5;
  for (let index = 0; index < input.length; index += 1) {
    hash ^= input.charCodeAt(index);
    hash = Math.imul(hash, 0x01000193);
  }
  return (hash >>> 0).toString(16).padStart(8, '0');
}

function normalizeEnvelope(raw, expectedBoundary, junctionType) {
  if (raw?.ok === false) return { ok: false, reason: safeToken(raw.reason, 160) || 'envelope_unavailable' };
  const envelope = raw?.envelope ?? raw?.value ?? raw;
  if (!isPlainObject(envelope)) return { ok: false, reason: 'envelope_unavailable' };
  const envelopeId = safeOpaqueId(envelope.envelopeId);
  const envelopeRevision = nonNegativeIntegerOrNull(envelope.envelopeRevision);
  const targetBoundaryGeneration = positiveIntegerOrNull(
    envelope.targetBoundaryGeneration ?? envelope.boundaryGeneration,
  );
  if (!envelopeId) return { ok: false, reason: 'invalid_envelope_id' };
  if (envelopeRevision === null) return { ok: false, reason: 'invalid_envelope_revision' };
  if (targetBoundaryGeneration !== expectedBoundary) return { ok: false, reason: 'envelope_boundary_mismatch' };
  let publicPayload;
  try {
    publicPayload = normalizePublicPayload(envelope.publicPayload);
  } catch {
    return { ok: false, reason: 'invalid_public_payload' };
  }
  const choiceIds = choicesFromPayload(publicPayload);
  if (choiceIds.length === 0) return { ok: false, reason: 'no_public_choices' };
  return {
    ok: true,
    task: Object.freeze({
      envelopeId,
      envelopeRevision,
      targetBoundaryGeneration,
      junctionType,
      choiceIds: Object.freeze(choiceIds),
      publicPayload,
    }),
  };
}

/**
 * Treat the active-canary prompt as an untrusted serialization boundary. The
 * opportunity coordinator normally produces this schema, but accepting an
 * injected/future producer must not make arbitrary snapshot fields provider
 * visible. Unknown keys or values fail closed instead of being copied.
 */
function normalizePublicPayload(value) {
  assertExactObject(value, PUBLIC_PAYLOAD_KEYS, 'root');
  if (value.schemaVersion !== 'strategy_envelope_v1') publicPayloadError('schema_version');

  assertExactObject(value.trigger, ['type'], 'trigger');
  if (!PUBLIC_TRIGGER_TYPES.has(value.trigger.type)) publicPayloadError('trigger_type');

  assertExactObject(value.mission, ['goal', 'phase', 'checklist'], 'mission');
  if (!PUBLIC_MISSION_GOALS.has(value.mission.goal)) publicPayloadError('mission_goal');
  if (!PUBLIC_MISSION_PHASES.has(value.mission.phase)) publicPayloadError('mission_phase');
  assertExactObject(value.mission.checklist, PUBLIC_CHECKLIST_KEYS, 'mission_checklist');
  const checklist = {};
  for (const key of PUBLIC_CHECKLIST_KEYS) {
    if (typeof value.mission.checklist[key] !== 'boolean') publicPayloadError(`checklist_${key}`);
    checklist[key] = value.mission.checklist[key];
  }

  assertExactObject(value.ledger, PUBLIC_LEDGER_KEYS, 'ledger');
  const ledger = {};
  for (const key of PUBLIC_LEDGER_KEYS) ledger[key] = normalizeResourceCountMap(value.ledger[key], `ledger_${key}`);

  assertExactObject(value.memory, PUBLIC_MEMORY_KEYS, 'memory');
  const totalDiscoveries = publicInteger(value.memory.totalDiscoveries, 'memory_total', 0, 896);
  const verifiedDiscoveries = publicInteger(value.memory.verifiedDiscoveries, 'memory_verified', 0, totalDiscoveries);
  const agingDiscoveries = publicInteger(value.memory.agingDiscoveries, 'memory_aging', 0, totalDiscoveries);
  if (!isPlainObject(value.memory.byKind)) publicPayloadError('memory_by_kind');
  const memoryKindKeys = Object.keys(value.memory.byKind);
  if (memoryKindKeys.length > PUBLIC_DISCOVERY_KINDS.size) publicPayloadError('memory_kind_count');
  const byKind = {};
  for (const key of memoryKindKeys.sort()) {
    if (!PUBLIC_DISCOVERY_KINDS.has(key)) publicPayloadError('memory_kind');
    byKind[key] = publicInteger(value.memory.byKind[key], `memory_kind_${key}`, 0, totalDiscoveries);
  }

  if (!Array.isArray(value.choices) || value.choices.length < 1 || value.choices.length > 8) {
    publicPayloadError('choices');
  }
  const choices = value.choices.map((choice, index) => normalizePublicChoice(choice, index));
  const choiceIds = new Set(choices.map((choice) => choice.choiceId));
  if (choiceIds.size !== choices.length) publicPayloadError('duplicate_choice');
  if (!choiceIds.has(value.deterministicBestChoiceId)) publicPayloadError('deterministic_best');
  if (choices[0].kind !== 'baseline'
    || choices.filter((choice) => choice.kind === 'baseline').length !== 1) {
    publicPayloadError('baseline_count');
  }

  return Object.freeze({
    schemaVersion: 'strategy_envelope_v1',
    trigger: Object.freeze({ type: value.trigger.type }),
    mission: Object.freeze({
      goal: value.mission.goal,
      phase: value.mission.phase,
      checklist: Object.freeze(checklist),
    }),
    ledger: Object.freeze(ledger),
    memory: Object.freeze({
      totalDiscoveries,
      verifiedDiscoveries,
      agingDiscoveries,
      byKind: Object.freeze(byKind),
    }),
    deterministicBestChoiceId: value.deterministicBestChoiceId,
    choices: Object.freeze(choices),
  });
}

function normalizePublicChoice(value, index) {
  assertExactObject(value, PUBLIC_CHOICE_KEYS, `choice_${index}`);
  if (!PUBLIC_CHOICE_ID.test(value.choiceId) || value.choiceId !== `c${index}`) {
    publicPayloadError('choice_id');
  }
  if (value.kind !== 'baseline' && value.kind !== 'opportunity') publicPayloadError('choice_kind');
  if (!Array.isArray(value.opportunityKinds) || value.opportunityKinds.length > 1) {
    publicPayloadError('opportunity_kinds');
  }
  const opportunityKinds = [];
  for (const kind of value.opportunityKinds) {
    if (!PUBLIC_OPPORTUNITY_KINDS.has(kind) || opportunityKinds.includes(kind)) {
      publicPayloadError('opportunity_kind');
    }
    opportunityKinds.push(kind);
  }
  const opportunityCount = publicInteger(value.opportunityCount, 'opportunity_count', 0, 1);
  if (value.kind === 'baseline' && (opportunityCount !== 0 || opportunityKinds.length !== 0)) {
    publicPayloadError('baseline_opportunity');
  }
  if (value.kind === 'opportunity' && (opportunityCount < 1 || opportunityKinds.length < 1)) {
    publicPayloadError('empty_opportunity');
  }
  if (typeof value.requiresAuthoritativeVerification !== 'boolean') {
    publicPayloadError('authoritative_verification');
  }
  assertExactObject(value.cost, PUBLIC_COST_KEYS, 'choice_cost');
  const cost = {};
  for (const key of PUBLIC_COST_KEYS) cost[key] = publicNumber(value.cost[key], `cost_${key}`, 0, 1_000_000);
  assertExactObject(value.risk, PUBLIC_RISK_KEYS, 'choice_risk');
  const risk = {
    reliability: publicNumber(value.risk.reliability, 'risk_reliability', 0, 1),
    failureUpperBound: publicNumber(value.risk.failureUpperBound, 'risk_failure', 0, 1),
    uncertaintyPenaltySeconds: publicNumber(value.risk.uncertaintyPenaltySeconds, 'risk_uncertainty', 0, 1_000_000),
    lowerBoundSeconds: publicNumber(value.risk.lowerBoundSeconds, 'risk_lower', 0, 1_000_000),
    upperBoundSeconds: publicNumber(value.risk.upperBoundSeconds, 'risk_upper', 0, 1_000_000),
  };
  if (risk.lowerBoundSeconds > risk.upperBoundSeconds) publicPayloadError('risk_interval');
  return Object.freeze({
    choiceId: value.choiceId,
    kind: value.kind,
    opportunityKinds: Object.freeze(opportunityKinds),
    opportunityCount,
    estimatedGain: normalizeResourceCountMap(value.estimatedGain, 'estimated_gain'),
    estimatedResidualDeficit: normalizeResourceCountMap(
      value.estimatedResidualDeficit,
      'estimated_residual_deficit',
    ),
    requiresAuthoritativeVerification: value.requiresAuthoritativeVerification,
    cost: Object.freeze(cost),
    risk: Object.freeze(risk),
  });
}

function normalizeResourceCountMap(value, reason) {
  if (!isPlainObject(value)) publicPayloadError(reason);
  const keys = Object.keys(value);
  if (keys.length > 64) publicPayloadError(`${reason}_count`);
  const result = {};
  for (const key of keys.sort()) {
    if (!PUBLIC_RESOURCE_KEYS.has(key)) publicPayloadError(`${reason}_key`);
    result[key] = publicInteger(value[key], `${reason}_value`, 0, 1_000_000);
  }
  return Object.freeze(result);
}

function assertExactObject(value, expectedKeys, reason) {
  if (!isPlainObject(value)) publicPayloadError(reason);
  const actual = Object.keys(value).sort();
  const expected = [...expectedKeys].sort();
  if (actual.length !== expected.length || actual.some((key, index) => key !== expected[index])) {
    publicPayloadError(`${reason}_keys`);
  }
}

function publicInteger(value, reason, min, max) {
  if (!Number.isSafeInteger(value) || value < min || value > max) publicPayloadError(reason);
  return value;
}

function publicNumber(value, reason, min, max) {
  if (!Number.isFinite(value) || value < min || value > max) publicPayloadError(reason);
  return Number(value);
}

function publicPayloadError(reason) {
  throw new TypeError(`active canary publicPayload rejected:${reason}`);
}

function choicesFromPayload(publicPayload) {
  if (!Array.isArray(publicPayload?.choices)) return [];
  const ids = [];
  const seen = new Set();
  for (const choice of publicPayload.choices) {
    const id = safeOpaqueId(choice?.choiceId ?? choice?.id);
    if (!id || seen.has(id)) continue;
    seen.add(id);
    ids.push(id);
  }
  return ids;
}

function normalizeChoiceIds(values) {
  const output = [];
  const seen = new Set();
  for (const value of Array.isArray(values) ? values : []) {
    const id = safeOpaqueId(typeof value === 'object' ? value?.choiceId ?? value?.id : value);
    if (!id || seen.has(id)) continue;
    seen.add(id);
    output.push(id);
  }
  return output;
}

function normalizeAdmission(value) {
  if (!isPlainObject(value) || value.ok !== true) {
    return { ok: false, reason: safeToken(value?.reason, 160) || 'admission_rejected' };
  }
  if (value.outcome === 'baseline') {
    return { ok: true, outcome: 'baseline', publicResult: { ok: true, outcome: 'baseline' } };
  }
  if (value.outcome === 'opportunity' && value.decision) {
    return {
      ok: true,
      outcome: 'opportunity',
      publicResult: { ok: true, outcome: 'opportunity', decision: value.decision },
    };
  }
  return { ok: false, reason: 'invalid_admission_outcome' };
}

function resolveConfig(input) {
  return Object.freeze({
    completionTimeoutMs: positiveInteger(
      input.completionTimeoutMs,
      DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.completionTimeoutMs,
    ),
    shutdownDrainMs: positiveInteger(
      input.shutdownDrainMs,
      DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.shutdownDrainMs,
    ),
    maxJustificationLength: positiveInteger(
      input.maxJustificationLength,
      DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.maxJustificationLength,
    ),
    maxTokens: positiveInteger(input.maxTokens, DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.maxTokens),
    maxSeenEnvelopes: positiveInteger(
      input.maxSeenEnvelopes,
      DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.maxSeenEnvelopes,
    ),
    maxConsumedBoundaries: positiveInteger(
      input.maxConsumedBoundaries,
      DEFAULT_STRATEGIC_ACTIVE_CANARY_CONFIG.maxConsumedBoundaries,
    ),
  });
}

function completionWithAbort(start, controller, timeoutMs) {
  let promise;
  try {
    promise = Promise.resolve(start(controller.signal));
  } catch (error) {
    promise = Promise.reject(error);
  }
  let timer;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => {
      const error = new Error('active canary provider timeout');
      error.code = 'ACTIVE_CANARY_TIMEOUT';
      controller.abort(error);
      reject(error);
    }, timeoutMs);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

function classifyCompletionError(error, signal, isShutdown) {
  if (isShutdown) return 'shutdown';
  if (error?.code === 'ACTIVE_CANARY_TIMEOUT'
      || signal?.reason?.code === 'ACTIVE_CANARY_TIMEOUT') return 'provider_timeout';
  if (signal?.aborted || error?.name === 'AbortError') return 'provider_aborted';
  return 'provider_error';
}

function publicCompletionFields(metrics = {}, fallbackLatencyMs = 0, fallbackModel = null) {
  return {
    latencyMs: finiteOrNull(metrics.latencyMs) ?? Math.max(0, Math.round(fallbackLatencyMs)),
    model: safeToken(metrics.model || fallbackModel || 'unknown', 120),
    promptTokens: nonNegativeInteger(metrics.promptTokens),
    completionTokens: nonNegativeInteger(metrics.completionTokens),
    totalTokens: nonNegativeInteger(metrics.totalTokens),
    callCostUsd: finiteOrNull(metrics.callCostUsd),
    sessionCostUsd: finiteOrNull(metrics.sessionCostUsd),
    costCeilingUsd: finiteOrNull(metrics.costCeilingUsd),
    costCeilingStatus: safeToken(metrics.costCeilingStatus || 'unknown', 80),
  };
}

function envelopeKey(task) {
  return `${task.envelopeId}:${task.envelopeRevision}:${task.targetBoundaryGeneration}`;
}

function compareReceiptOrder(candidate, current) {
  return candidate.targetBoundaryGeneration - current.targetBoundaryGeneration
    || candidate.envelopeRevision - current.envelopeRevision;
}

function boundedMapSet(map, key, value, limit) {
  if (map.has(key)) map.delete(key);
  map.set(key, value);
  while (map.size > limit) map.delete(map.keys().next().value);
}

function safeOpaqueId(value) {
  if (typeof value !== 'string') return '';
  const trimmed = value.trim();
  return /^[A-Za-z0-9_.:-]{1,128}$/.test(trimmed) ? trimmed : '';
}

function safeToken(value, maxLength) {
  return String(value ?? '')
    .replace(/[\u0000-\u001f\u007f]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, maxLength);
}

function sanitizeJustificationTelemetry(_value) {
  // Provider prose is neither authority nor a trustworthy audit label. In
  // particular, echoing it could put invented coordinates, slash commands, or
  // action instructions into logs. Preserve only the fact that the required,
  // bounded field was supplied; the opaque choiceId carries the useful audit
  // identity.
  return 'bounded_justification_supplied';
}

function normalizedTelemetryLength(value) {
  return safeToken(value, Number.MAX_SAFE_INTEGER).length;
}

function normalizeRevision(value) {
  const integer = nonNegativeIntegerOrNull(value);
  if (integer !== null) return integer;
  return safeToken(value, 96) || null;
}

function withoutUndefined(value, excluded = []) {
  const output = {};
  const excludedSet = new Set(excluded);
  for (const [key, item] of Object.entries(value || {})) {
    if (!excludedSet.has(key) && item !== undefined) output[key] = item;
  }
  return output;
}

function isPlainObject(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false;
  const prototype = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

function positiveInteger(value, fallback) {
  const number = Number(value);
  return Number.isFinite(number) && number > 0 ? Math.floor(number) : fallback;
}

function positiveIntegerOrNull(value) {
  const number = Number(value);
  return Number.isInteger(number) && number > 0 ? number : null;
}

function nonNegativeIntegerOrNull(value) {
  const number = Number(value);
  return Number.isInteger(number) && number >= 0 ? number : null;
}

function nonNegativeInteger(value) {
  const number = Number(value);
  return Number.isFinite(number) && number > 0 ? Math.floor(number) : 0;
}

function finiteOrNull(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number : null;
}
