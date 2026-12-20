import { pathToFileURL } from 'node:url';

import {
  buildStrategicActiveCanaryMessages,
  parseStrategicActiveCanaryReply,
} from './strategic-active-canary.js';

const PRIORITY = ['run_start', 'phase_transition', 'repeated_failure',
  'material_discovery_change', 'verified_opportunity_outcome'];
const CHOICES = new Set(Array.from({ length: 8 }, (_, index) => `c${index}`));

// Project persisted rows back onto the same bounded fields as new comparisons.
function decision({ revision, trigger, deterministicBestChoiceId, choiceId }) {
  if (!Number.isSafeInteger(revision) || revision < 0 || !PRIORITY.includes(trigger)
    || !CHOICES.has(deterministicBestChoiceId) || !CHOICES.has(choiceId)) {
    throw new Error('Invalid journal entry');
  }
  return Object.freeze({
    revision, trigger, deterministicBestChoiceId, choiceId,
    wouldOverride: choiceId !== deterministicBestChoiceId,
  });
}

const TIMEOUT = Symbol('timeout');

async function bounded(operation, timeoutMs) {
  const controller = new AbortController();
  let timer;
  const deadline = new Promise((_, reject) => {
    timer = setTimeout(() => {
      reject(TIMEOUT);
      controller.abort();
    }, timeoutMs);
  });
  try {
    return await Promise.race([operation(controller.signal), deadline]);
  } finally {
    clearTimeout(timer);
  }
}

// One observer per run. It receives no planner or executor callbacks.
export function createStrategyShadow({ complete, store, capacity = 32, timeoutMs = 60_000 }) {
  if (typeof complete !== 'function') throw new TypeError('Expected a completion function');
  if (!Number.isSafeInteger(capacity) || capacity < 1 || capacity > 256) throw new RangeError('Invalid capacity');
  if (!Number.isSafeInteger(timeoutMs) || timeoutMs < 1 || timeoutMs > 2_147_483_647) {
    throw new RangeError('Invalid timeout');
  }

  const counts = { coalesced: 0, invalidReply: 0, providerError: 0, timeout: 0 };
  let journal = [];
  let storeError = null;
  let latest = -1;
  let running = null;
  let pending = null;

  async function restore() {
    try {
      const rows = await bounded((signal) => store.load(signal), timeoutMs);
      const saved = rows.slice(-capacity).map(decision);
      if (saved.some((row, i) => i > 0 && row.revision <= saved[i - 1].revision)) {
        throw new Error('Out of order journal');
      }
      journal = saved;
      latest = Math.max(latest, journal.at(-1)?.revision ?? -1);
    } catch {
      // Never replace an unreadable history with the in-memory fallback.
      storeError = 'load_failed';
    }
  }

  async function compare(task) {
    let reply;
    try {
      const response = await bounded((signal) => complete(task.messages, { signal, timeoutMs }), timeoutMs);
      reply = parseStrategicActiveCanaryReply(response?.content, task.choices);
    } catch (error) {
      counts[error === TIMEOUT ? 'timeout' : 'providerError']++;
      return;
    }
    if (!reply.ok) {
      counts.invalidReply++;
      return;
    }
    journal.push(decision({ ...task, choiceId: reply.choiceId }));
    if (journal.length > capacity) journal.shift();
    if (store && !storeError) {
      try {
        await bounded((signal) => store.save(journal.slice(), signal), timeoutMs);
      } catch {
        // A timed-out write could still finish. Do not race it with another save.
        storeError = 'save_failed';
      }
    }
  }

  async function drain(task, first) {
    try {
      if (store && first) await restore();
      while (task) {
        if (task.revision > (journal.at(-1)?.revision ?? -1)) await compare(task);
        task = pending;
        pending = null;
      }
    } finally {
      running = null;
    }
  }

  function observe(envelope) {
    const revision = envelope?.envelopeRevision;
    if (!Number.isSafeInteger(revision) || revision <= latest) return false;
    let messages;
    try {
      messages = buildStrategicActiveCanaryMessages(envelope.publicPayload);
    } catch {
      return false;
    }
    // Compare against the exact choices presented, even if the caller moves on.
    const { trigger, deterministicBestChoiceId, choices } = JSON.parse(messages[1].content);
    const task = { revision, trigger: trigger.type, deterministicBestChoiceId, choices, messages };
    const first = latest === -1;
    latest = revision;
    if (!running) {
      running = Promise.resolve().then(() => drain(task, first));
    } else {
      if (pending) {
        counts.coalesced++;
        if (PRIORITY.indexOf(task.trigger) < PRIORITY.indexOf(pending.trigger)) return false;
      }
      pending = task;
    }
    return true;
  }

  return {
    observe,
    whenIdle: () => running ?? Promise.resolve(),
    report: () => ({ journal: journal.slice(), counts: { ...counts }, storeError }),
  };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const { publicEnvelope } = await import('./example-envelope.js');
  const observer = createStrategyShadow({
    complete: async () => ({ content: { choiceId: 'c1', justification: 'Try the village for food.' } }),
  });
  const envelope = publicEnvelope();
  observer.observe(envelope);
  console.log('Planner continues gathering wood with', envelope.publicPayload.deterministicBestChoiceId);
  await observer.whenIdle();
  console.log(JSON.stringify(observer.report(), null, 2));
}
