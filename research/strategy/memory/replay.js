import { pathToFileURL } from 'node:url';

// Synthetic observations about one portal room and its east passage.
export const example = [
  { type: 'inventory', item: 'minecraft:ender_eye', count: 12 },
  { type: 'room_seen' },
  { type: 'passage_blocked' },
  { type: 'inventory', item: 'eyes_of_ender', count: 8 },
  { type: 'inventory', item: 'ender_eye', count: 12 },
];

const eyeNames = new Set(['ender_eye', 'eye_of_ender', 'eyes_of_ender', 'ender_eyes']);
const reserve = 12;
const historyLimit = 120;
const validCount = (value) => Number.isSafeInteger(value) && value >= 0;

function propose({ resourceLedger, roomSeen, passageBlocked }) {
  const eyes = resourceLedger.ender_eye;
  if (eyes === undefined) return 'Check the eye count';
  if (eyes < reserve) return `Restock eyes (${reserve - eyes} short)`;
  if (!roomSeen) return 'Locate the portal room';
  if (passageBlocked) return 'Find another approach to the portal room';
  return 'Check the east passage to the portal room';
}

function observe(state, event) {
  switch (event?.type) {
    case 'inventory':
      if (typeof event.item !== 'string' || !eyeNames.has(event.item.replace(/^minecraft:/, ''))
          || !validCount(event.count)) {
        throw new TypeError('Expected an eye count as a non-negative integer');
      }
      // Each count is a fresh total, including zero. Never add it to the prior count.
      return { ...state, resourceLedger: { ender_eye: event.count } };
    case 'room_seen':
      return { ...state, roomSeen: true };
    case 'passage_blocked':
    case 'passage_clear':
      if (!state.roomSeen) throw new Error('The passage requires a known room');
      return { ...state, passageBlocked: event.type === 'passage_blocked' };
    default:
      throw new TypeError('Unknown observation');
  }
}

function validateCheckpoint({ state, journal }) {
  const ledger = state?.resourceLedger;
  if (!ledger || typeof ledger !== 'object' || Array.isArray(ledger)
      || Object.entries(ledger).some(([item, count]) => item !== 'ender_eye' || !validCount(count))) {
    throw new TypeError('Invalid strategy state inventory');
  }
  if (typeof state.roomSeen !== 'boolean' || typeof state.passageBlocked !== 'boolean'
      || (state.passageBlocked && !state.roomSeen)) {
    throw new TypeError('Invalid strategy state');
  }
  const validEntry = (entry) => typeof entry?.trigger === 'string' && entry.trigger.length > 0
    && typeof entry.nextSubgoal === 'string' && entry.nextSubgoal.length > 0
    && (entry.eyes === null || validCount(entry.eyes));
  if (!Array.isArray(journal) || !journal.every(validEntry)) {
    throw new TypeError('Invalid decision journal');
  }
}

// Never use an earlier proposal as evidence that an action actually happened.
export function replay(events, checkpoint = {
  state: { resourceLedger: {}, roomSeen: false, passageBlocked: false },
  journal: [],
}) {
  if (!Array.isArray(events)) throw new TypeError('Expected an array of observations');
  validateCheckpoint(checkpoint);
  let { state } = checkpoint;
  const journal = checkpoint.journal.slice(-historyLimit);
  for (const event of events) {
    state = observe(state, event);
    journal.push({ trigger: event.type, eyes: state.resourceLedger.ender_eye ?? null, nextSubgoal: propose(state) });
    if (journal.length > historyLimit) journal.shift();
  }
  return { state, journal };
}

export function summarize(checkpoint) {
  validateCheckpoint(checkpoint);
  const { state, journal } = checkpoint;
  return { ...state, nextSubgoal: propose(state), recentJournal: journal.slice(-10) };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  console.log('Synthetic observations and proposed next steps');
  for (const { trigger, eyes, nextSubgoal } of summarize(replay(example)).recentJournal) {
    console.log(trigger.padEnd(17), String(eyes).padStart(2), 'eyes', nextSubgoal);
  }
}
