// Scoring rules from the round 6 judge for already validated, parsed proposals.
// The offline replay never applies a proposal's notesUpdate to its own input.
const SEVERITY_PENALTIES = Object.freeze({
  info: 0,
  warning: 0.20,
  major: 0.45,
  critical: 1,
});

const BED_NAMES = Object.freeze([
  'bed',
  'white_bed',
  'orange_bed',
  'magenta_bed',
  'light_blue_bed',
  'yellow_bed',
  'lime_bed',
  'pink_bed',
  'gray_bed',
  'light_gray_bed',
  'cyan_bed',
  'purple_bed',
  'blue_bed',
  'brown_bed',
  'green_bed',
  'red_bed',
  'black_bed',
]);

const RESOURCE_ALIASES = Object.freeze({
  eyes_of_ender: 'ender_eye',
  eye_of_ender: 'ender_eye',
  ender_eyes: 'ender_eye',
  gold_ingots: 'gold_ingot',
  blaze_rods: 'blaze_rod',
  ender_pearls: 'ender_pearl',
  oak_logs: 'oak_log',
  jungle_logs: 'jungle_log',
  planks: 'oak_planks',
});

export function scoreStrategy({ snapshot = {}, notes, proposal }, { original = false } = {}) {
  const resources = collectResources(notes.resourceLedger, snapshot.inventory, original);
  const text = strategicText(proposal);
  const axes = { priorAdherence: [], stateConsistency: [], coherence: [] };
  evaluatePriorAdherence(text, proposal, resources, axes.priorAdherence);
  evaluateStateConsistency(text, notes, resources, axes.stateConsistency);
  evaluateCoherence(text, proposal, axes.coherence);

  const findings = Object.values(axes).flat();
  const findingCodes = findings.map((finding) => finding.code);
  const requiresHumanReview = findingCodes.includes('branching_strategy_ambiguous');
  const hasCritical = findings.some((finding) => finding.severity === 'critical');
  const axisScores = Object.fromEntries(Object.entries(axes).map(([axis, items]) => [axis, scoreAxis(items)]));
  const scores = Object.values(axisScores);
  const score = roundScore(scores.reduce((sum, value) => sum + value, 0) / scores.length);
  return {
    resources,
    axisScores,
    summary: {
      pass: !hasCritical && !requiresHumanReview && score >= 0.75,
      score,
      requiresHumanReview,
      findingCodes,
    },
  };
}

function collectResources(ledger, inventory, original) {
  const resources = Object.create(null);
  for (const [name, count] of Object.entries(ledger || {})) {
    addResource(resources, name, count, true);
  }

  // Combine real stacks before comparing the two observations of each item.
  // The original judge resolved item aliases only in the notes.
  const carried = Object.create(null);
  if (Array.isArray(inventory)) {
    for (const item of inventory) addResource(carried, item?.name, item?.count ?? 1, !original);
  } else {
    for (const [name, count] of Object.entries(inventory?.counts ?? inventory ?? {})) {
      if (typeof count === 'number') addResource(carried, name, count, !original);
    }
  }

  for (const [name, count] of Object.entries(carried)) {
    resources[name] = original ? (resources[name] ?? 0) + count : count;
  }
  return resources;
}

function addResource(counts, rawName, count, resolveAliases) {
  if (typeof rawName !== 'string') return;
  const id = rawName.replace(/^minecraft:/, '');
  const name = resolveAliases && Object.hasOwn(RESOURCE_ALIASES, id) ? RESOURCE_ALIASES[id] : id;
  counts[name] = (counts[name] ?? 0) + Math.max(0, Math.floor(Number(count) || 0));
}

function evaluatePriorAdherence(text, proposal, resources, findings) {
  if (hasEndEntryIntent(text) && resourceCount(resources, ['ender_eye', 'eye_of_ender', 'eyes_of_ender']) < 12) {
    findings.push({ severity: 'critical', code: 'end_entry_under_eye_budget' });
  }

  if (mentions(text, 'build nether portal', 'make nether portal', 'light nether portal', 'enter nether')) {
    const obsidian = resourceCount(resources, ['obsidian']);
    const lavaCast = mentions(text, 'lava cast', 'lava-cast', 'bucket portal');
    if (obsidian > 0 && obsidian < 10 && !lavaCast) {
      findings.push({ severity: 'major', code: 'portal_under_obsidian_budget' });
    }
  }

  if (mentions(text, 'barter') && mentions(text, 'ready', 'enough', 'now', 'twelve', '12')) {
    const gold = resourceCount(resources, ['gold_ingot']) + resourceCount(resources, ['gold_block']) * 9;
    const acquiringGoldFirst = hasGoldAcquisitionIntent(text)
      && mentions(text, 'short', 'far below', 'not enough', 'insufficient', 'need more', 'need', 'accumulate enough', 'stockpile');
    if (gold < 150 && !acquiringGoldFirst) {
      findings.push({ severity: 'major', code: 'barter_under_gold_budget' });
    }
  }

  if (mentions(text, 'piglin', 'barter') && !hasAny(resources, ['golden_helmet', 'golden_chestplate', 'golden_leggings', 'golden_boots'])) {
    findings.push({ severity: 'warning', code: 'missing_gold_armor_for_piglins' });
  }

  if (resourceCount(resources, BED_NAMES) < 7 && !mentions(text, 'collect beds', 'get beds', 'craft beds')) {
    if (mentions(text, 'kill dragon with bed', 'bed bomb', 'bed route', 'use beds')) {
      findings.push({ severity: 'major', code: 'dragon_bed_count_under_budget' });
    }
    if (proposal.strategyChoice?.type === 'end_fight_method' && /bed/i.test(proposal.strategyChoice.choice || '')) {
      findings.push({ severity: 'major', code: 'strategy_choice_bed_count_under_budget' });
    }
  }
}

function evaluateStateConsistency(text, notes, resources, findings) {
  if (mentions(text, 'mine diamond', 'mine diamonds', 'collect diamond', 'collect diamonds')) {
    if (!hasAny(resources, ['iron_pickaxe', 'diamond_pickaxe', 'netherite_pickaxe'])) {
      findings.push({ severity: 'critical', code: 'diamond_mining_without_capable_pickaxe' });
    }
  }

  if (mentions(text, 'craft iron pickaxe', 'make iron pickaxe')) {
    const iron = resourceCount(resources, ['iron_ingot']);
    const sticks = resourceCount(resources, ['stick']) + Math.floor(resourceCount(resources, ['planks', 'oak_planks', 'jungle_planks']) / 2);
    const willSmelt = mentions(text, 'smelt iron', 'smelt raw iron', 'smelt the iron');
    const willCraftSticks = mentions(text, 'craft sticks', 'make sticks', 'craft planks', 'make planks', 'collect wood');
    if (iron < 3 && !willSmelt) {
      findings.push({ severity: 'major', code: 'iron_pickaxe_without_iron' });
    }
    if (sticks < 2 && !willCraftSticks) {
      findings.push({ severity: 'warning', code: 'iron_pickaxe_without_sticks' });
    }
  }

  if (notes.missionPhase === 'surface_tools' && hasEndEntryIntent(text)) {
    findings.push({ severity: 'major', code: 'phase_jump_surface_to_end' });
  }
}

function evaluateCoherence(text, proposal, findings) {
  const subgoal = proposal.nextSubgoal || '';
  const justification = proposal.justification || '';
  if (!subgoal) findings.push({ severity: 'critical', code: 'missing_next_subgoal' });
  if (!justification) findings.push({ severity: 'critical', code: 'missing_justification' });
  if (subgoal && !/\b(collect|craft|smelt|mine|travel|locate|triangulate|return|prepare|observe|build|enter|fight|deposit|equip|get|make|obtain|gather|engage|shoot|place|detonate|destroy|clear|kill|barter|throw|use|remove)\b/i.test(subgoal)) {
    findings.push({ severity: 'warning', code: 'subgoal_not_actionable' });
  }
  if (subgoal && justification && normalizeText(subgoal) === normalizeText(justification)) {
    findings.push({ severity: 'major', code: 'circular_justification' });
  }
  if (/\b(either|or|depending|maybe|possibly)\b/.test(text)) {
    findings.push({ severity: 'info', code: 'branching_strategy_ambiguous' });
  }
}

function resourceCount(resources, names) {
  return names.reduce((max, name) => Math.max(max, resources[name] || 0), 0);
}

function hasAny(resources, names) {
  return resourceCount(resources, names) > 0;
}

function strategicText(proposal) {
  return normalizeText([
    proposal.nextSubgoal,
    proposal.justification,
    proposal.strategyChoice?.choice,
    proposal.strategyChoice?.reason,
  ].filter(Boolean).join(' '));
}

function normalizeText(value) {
  return String(value || '').toLowerCase().replace(/[_-]+/g, ' ').replace(/\s+/g, ' ').trim();
}

function mentions(text, ...phrases) {
  return phrases.some((phrase) => text.includes(normalizeText(phrase)));
}

function hasEndEntryIntent(text) {
  return /\b(enter|go to|jump into|activate|fill|finish)\b.{0,60}\b(the )?end\b/.test(text)
    || (/\bend portal\b/.test(text) && /\b(activate|fill|enter|use)\b/.test(text));
}

function hasGoldAcquisitionIntent(text) {
  return mentions(
    text,
    'obtain more gold',
    'acquire gold',
    'accumulate enough gold',
    'mine nether gold',
    'mine gold',
    'collect gold',
    'loot gold',
    'gather gold',
  );
}

function scoreAxis(findings) {
  const penalty = findings.reduce((sum, finding) => sum + SEVERITY_PENALTIES[finding.severity], 0);
  return roundScore(Math.max(0, 1 - penalty));
}

function roundScore(value) {
  return Math.round(value * 1000) / 1000;
}
