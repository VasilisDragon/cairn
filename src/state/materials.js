import {
  DEFAULT_FUEL_TICKS,
  buildRecipeBook,
  countItems,
  fuelTicksForItem,
  mergeCounts,
  missingItems,
  normalizeCounts,
  planToolForBlock,
  recipeRequirements,
  selectRecipeForInventory,
  toolKindFromItemName,
  toolTier,
} from '@vasilisdragon/minecraft-material-planner';

export * from '@vasilisdragon/minecraft-material-planner';

export function countBotInventory(bot) {
  return countItems(bot?.inventory?.items?.() || []);
}

export function readBotInventoryItems(bot) {
  try {
    return { ok: true, items: bot?.inventory?.items?.() || [] };
  } catch (err) {
    return { ok: false, items: [], error: errorMessage(err) };
  }
}

export function readBotInventoryCounts(bot) {
  const result = readBotInventoryItems(bot);
  if (!result.ok) return { ok: false, inventory: {}, error: result.error };
  return { ok: true, inventory: countItems(result.items) };
}

export function planMiningToolProgression({
  oreTargets = [],
  inventory = {},
  registry = null,
  recipes = null,
  recipeBook = null,
  requiredCrafts = [],
  optionalCrafts = ['iron_sword'],
  fuelTicks = DEFAULT_FUEL_TICKS,
  woodBlock = 'oak_log',
  smeltFuel = null,
  furnaceAccess = false,
  craftingTableAccess = false,
} = {}) {
  const inventoryCounts = normalizeCounts(inventory);
  const book = recipeBook || buildRecipeBook(recipes, registry);
  const normalizedTargets = [...new Set((oreTargets || []).map((name) => String(name || '').trim()).filter(Boolean))];
  const targetPlans = normalizedTargets.map((block) => planToolForBlock(block, inventoryCounts, registry));
  const harvestableTargets = targetPlans
    .filter((plan) => plan.ok)
    .map((plan) => ({
      block: plan.block,
      selectedTool: plan.selectedTool,
      toolKind: plan.toolKind,
    }));
  const blockedTargets = targetPlans
    .filter((plan) => !plan.ok)
    .map((plan) => ({
      block: plan.block || plan.requirements?.block || null,
      reason: plan.reason || (
        plan.missingTools?.length
          ? `requires one of ${plan.missingTools.join(', ')}`
          : 'requires an unavailable harvest tool'
      ),
      toolKind: plan.toolKind || plan.requirements?.toolKind || null,
      missingTools: [...(plan.missingTools || plan.requirements?.harvestTools || [])],
    }));

  const requiredTools = expandRequiredToolChain(firstRequiredTools(blockedTargets), inventoryCounts);
  const toolPlans = [];
  const woodLog = isWoodLog(woodBlock) ? woodBlock : 'oak_log';
  const craftOptions = { recipeBook: book, registry, fuelTicks, woodLog, smeltFuel };
  let simulatedInventory = { ...inventoryCounts };

  for (const tool of requiredTools) {
    const planned = planToolCrafting(tool, {
      ...craftOptions,
      inventory: simulatedInventory,
      optional: false,
    });
    toolPlans.push(planned);
    simulatedInventory = planned.projectedInventory;
  }

  const requiredCraftPlans = [];
  for (const item of requiredCrafts || []) {
    if (!item || (simulatedInventory[item] || 0) > 0) continue;
    const planned = planToolCrafting(item, {
      ...craftOptions,
      inventory: simulatedInventory,
      optional: false,
    });
    requiredCraftPlans.push(planned);
    simulatedInventory = planned.projectedInventory;
  }

  const optionalPlans = [];
  for (const item of optionalCrafts || []) {
    const planned = planToolCrafting(item, {
      ...craftOptions,
      inventory: simulatedInventory,
      optional: true,
    });
    if (planned.ok && planned.resourceReady) {
      optionalPlans.push(planned);
      simulatedInventory = planned.projectedInventory;
    } else {
      optionalPlans.push({
        item,
        ok: false,
        optional: true,
        reason: planned.reason,
        missing: planned.missing,
      });
    }
  }

  const plans = [...toolPlans, ...requiredCraftPlans, ...optionalPlans].filter(plan => plan.steps?.length);
  const fieldKitExpanded = addWorkstationLifecycleSteps(plans, inventoryCounts, {
    furnaceAccess,
    craftingTableAccess,
    woodLog,
    smeltFuel,
    fuelTicks,
  });
  if (fieldKitExpanded.ok === false) return fieldKitExpanded;
  const steps = fieldKitExpanded.steps;

  return {
    ok: true,
    inventory: inventoryCounts,
    targets: {
      requested: normalizedTargets,
      harvestable: harvestableTargets,
      blocked: blockedTargets,
    },
    requiredTools,
    requiredToolPlans: toolPlans,
    requiredCraftPlans,
    optionalToolPlans: optionalPlans,
    steps,
    projectedInventory: normalizeCounts(fieldKitExpanded.projectedInventory || simulatedInventory),
    fieldKit: planMiningFieldKit({
      steps,
      inventory: inventoryCounts,
      furnaceAccess,
      craftingTableAccess,
    }),
  };
}

export function planMiningFieldKit({
  steps = [],
  inventory = {},
  furnaceAccess = false,
  craftingTableAccess = false,
} = {}) {
  const inventoryCounts = normalizeCounts(inventory);
  const craftSteps = (steps || []).filter((step) => step?.action === 'craft');
  const smeltSteps = (steps || []).filter((step) => step?.action === 'smelt');
  const needsCraftingTable = !craftingTableAccess && (craftSteps.some((step) => craftRequiresTable(step.item)) || smeltSteps.length > 0);
  const needsFurnace = !furnaceAccess && smeltSteps.length > 0;
  const toolSteps = craftSteps.filter(step => step.item !== 'crafting_table' && step.item !== 'stick');
  const { sticks: stickDemand, planks: toolPlanks } = futureCraftDemand(toolSteps, 0, inventoryCounts);
  const plankFuel = smeltSteps.flatMap(step => step.fuelPlan || [])
    .reduce((sum, fuel) => sum + (isWoodPlanks(fuel.item) ? fuel.count : 0), 0);
  const plankDemand = plankFuel + toolPlanks + (
    needsCraftingTable && !inventoryCounts.crafting_table ? 4 : 0
  );
  const availablePlanks = woodPlankCount(inventoryCounts) + woodLogCount(inventoryCounts) * 4;
  const missingPlanks = Math.max(0, plankDemand - availablePlanks);
  const missingWoodLogs = Math.ceil(missingPlanks / 4);
  const cobblestoneDemand = needsFurnace && !inventoryCounts.furnace ? 8 : 0;
  const missingCobblestone = Math.max(0, cobblestoneDemand - (inventoryCounts.cobblestone || 0));
  const missingPortableSupplies = {};
  if (missingWoodLogs > 0) missingPortableSupplies.wood_log = missingWoodLogs;
  if (missingCobblestone > 0) missingPortableSupplies.cobblestone = missingCobblestone;

  const recommendedCarry = {};
  if (plankDemand > 0) recommendedCarry.wood_log = Math.ceil(plankDemand / 4);
  if (cobblestoneDemand > 0) recommendedCarry.cobblestone = cobblestoneDemand;

  const blockers = [];
  for (const [item, count] of Object.entries(missingPortableSupplies)) {
    blockers.push(`missing portable supply ${item}:${count}`);
  }

  return {
    required: needsCraftingTable || needsFurnace,
    needsCraftingTable,
    needsFurnace,
    stickDemand,
    plankDemand,
    cobblestoneDemand,
    recommendedCarry: normalizeCounts(recommendedCarry),
    missingPortableSupplies: normalizeCounts(missingPortableSupplies),
    execution: {
      selfContainedInFieldReady: blockers.length === 0,
      blockers,
    },
    reasoning: miningFieldKitReasoning({
      needsCraftingTable,
      needsFurnace,
      stickDemand,
      plankDemand,
      cobblestoneDemand,
      missingPortableSupplies,
    }),
  };
}

function miningFieldKitReasoning(plan) {
  const thoughts = [];
  if (plan.needsCraftingTable) {
    thoughts.push('mission has crafting steps, so it needs crafting-table access or portable crafting-table support');
  }
  if (plan.needsFurnace) {
    thoughts.push('mission has smelting steps, so it needs furnace access, fuel, and enough cobblestone for a portable furnace if no furnace is already available');
  }
  if (plan.stickDemand > 0) {
    thoughts.push(`tool crafting needs ${plan.stickDemand} stick, so reserve wood/planks instead of spending all wood as fuel`);
  }
  if (plan.plankDemand > 0) {
    thoughts.push(`carry or collect enough wood for ${plan.plankDemand} plank-equivalent crafting demand`);
  }
  if (plan.cobblestoneDemand > 0) {
    thoughts.push(`carry or collect ${plan.cobblestoneDemand} cobblestone for a portable furnace option`);
  }
  if (Object.keys(plan.missingPortableSupplies || {}).length > 0) {
    thoughts.push('portable field kit is not fully stocked from current inventory');
  }
  return thoughts;
}

function firstRequiredTools(blockedTargets) {
  const seen = new Set();
  const out = [];
  for (const target of blockedTargets || []) {
    const tool = target?.missingTools?.[0];
    if (!tool || seen.has(tool)) continue;
    seen.add(tool);
    out.push(tool);
  }
  return out;
}

function expandRequiredToolChain(requiredTools, inventory) {
  const out = [];
  const planned = { ...normalizeCounts(inventory) };
  for (const tool of requiredTools || []) {
    for (const needed of prerequisiteToolChain(tool)) {
      if (hasToolAtLeast(planned, needed)) continue;
      if (!out.includes(needed)) out.push(needed);
      planned[needed] = (planned[needed] || 0) + 1;
    }
  }
  return out;
}

function prerequisiteToolChain(tool) {
  const kind = toolKindFromItemName(tool);
  if (kind !== 'pickaxe') return [tool];
  const tier = toolTier(tool);
  const chain = [];
  if (tier >= toolTier('stone_pickaxe')) chain.push('wooden_pickaxe');
  if (tier >= toolTier('iron_pickaxe')) chain.push('stone_pickaxe');
  if (!chain.includes(tool)) chain.push(tool);
  return chain;
}

function hasToolAtLeast(inventory, tool) {
  const kind = toolKindFromItemName(tool);
  const tier = toolTier(tool);
  return Object.entries(inventory || {}).some(([name, count]) => (
    count > 0
    && toolKindFromItemName(name) === kind
    && toolTier(name) >= tier
  ));
}

function planToolCrafting(item, opts) {
  const inventory = normalizeCounts(opts.inventory);
  const recipe = selectRecipeForInventory(opts.recipeBook?.[item], opts.registry, inventory);
  if (!recipe) {
    return {
      item,
      ok: false,
      optional: opts.optional === true,
      reason: `no recipe for ${item}`,
      missing: { [item]: 1 },
      steps: [],
      projectedInventory: inventory,
    };
  }

  const requirements = planningRecipeRequirements(item, recipe, opts.registry);
  const ironDemand = requirements.iron_ingot || 0;
  const stickDemand = requirements.stick || 0;
  const plankDemand = requirements.wood_planks || 0;
  const cobblestoneDemand = requirements.cobblestone || 0;
  const allowGathering = opts.optional !== true;
  const iron = planIronIngredientDemand(ironDemand, inventory, opts.fuelTicks, { allowGathering, smeltFuel: opts.smeltFuel });
  const wood = planWoodSupport({ stickDemand, plankDemand }, inventory);
  const cobblestone = planCobblestoneSupport(cobblestoneDemand, inventory, { allowGathering });
  const missing = mergeCounts(
    iron.missing,
    wood.missing,
    cobblestone.missing,
    missingItems(unsupportedCraftRequirements(requirements), inventory)
  );
  const resourceReady = Object.keys(missing).length === 0;
  const projected = { ...inventory };
  const steps = [];

  if (!allowGathering && !resourceReady) {
    return {
      item,
      ok: true,
      optional: true,
      resourceReady: false,
      reason: `skip optional ${item}; missing materials`,
      requires: requirements,
      missing,
      steps: [],
      projectedInventory: inventory,
    };
  }

  if (iron.collectRawIron > 0) {
    steps.push({
      action: 'mine',
      block: 'iron_ore',
      item: 'raw_iron',
      count: iron.collectRawIron,
      reason: `${item} requires ${ironDemand} iron_ingot`,
    });
    projected.raw_iron = (projected.raw_iron || 0) + iron.collectRawIron;
  }
  if (iron.collectFuelCoal > 0) {
    steps.push({
      action: 'mine',
      block: 'coal_ore',
      item: 'coal',
      count: iron.collectFuelCoal,
      reason: `fuel for smelting ${iron.smeltCount} raw_iron`,
    });
    projected.coal = (projected.coal || 0) + iron.collectFuelCoal;
  }
  if (wood.collectLogs > 0) {
    steps.push({
      action: 'carry_or_collect',
      item: 'wood_log',
      block: opts.woodLog,
      count: wood.collectLogs,
      reason: `${item} requires ${stickDemand} stick`,
    });
    projected[opts.woodLog] = (projected[opts.woodLog] || 0) + wood.collectLogs;
  }
  if (cobblestone.collectCobblestone > 0) {
    steps.push({
      action: 'collect',
      block: 'cobblestone',
      item: 'cobblestone',
      count: cobblestone.collectCobblestone,
      reason: `${item} requires ${cobblestoneDemand} cobblestone`,
    });
    projected.cobblestone = (projected.cobblestone || 0) + cobblestone.collectCobblestone;
  }
  if (iron.smeltCount > 0) {
    const effectiveSmeltCount = Math.max(
      iron.smeltCount,
      Math.min(projected.raw_iron || 0, Math.floor(iron.fuel.totalTicks / 200))
    );
    steps.push({
      action: 'smelt',
      input: 'raw_iron',
      output: 'iron_ingot',
      count: effectiveSmeltCount,
      fuelPlan: [iron.fuel],
    });
    projected.raw_iron = Math.max(0, (projected.raw_iron || 0) - effectiveSmeltCount);
    projected.iron_ingot = (projected.iron_ingot || 0) + effectiveSmeltCount;
    projected[iron.fuel.item] -= iron.fuel.count;
  }

  steps.push({
    action: 'craft',
    item,
    count: 1,
    requires: requirements,
    optional: opts.optional === true,
  });
  consumeCraftRequirements(projected, requirements);
  projected[item] = (projected[item] || 0) + 1;

  return {
    item,
    ok: true,
    optional: opts.optional === true,
    resourceReady,
    reason: resourceReady ? `craft ${item}` : `craft ${item} after gathering missing materials`,
    requires: requirements,
    missing,
    steps,
    projectedInventory: normalizeCounts(projected),
  };
}

function addWorkstationLifecycleSteps(plans, inventory, opts = {}) {
  const steps = plans.flatMap(plan => plan.steps);
  const out = [];
  const projected = { ...normalizeCounts(inventory) };
  let craftingTableReady = opts.craftingTableAccess === true;
  let furnaceReady = opts.furnaceAccess === true;

  let index = 0;
  for (const plan of plans) {
    const start = out.length;
    let coalIndex = -1;
    for (const step of plan.steps) {
      if (step.action === 'mine' && step.item === 'coal') coalIndex = out.length;
      if (step.action === 'smelt') {
        ensureFurnace(index);
        // Save a gathering trip, or budget the specific planks requested by the caller.
        if (isWoodPlanks(opts.smeltFuel) || (coalIndex >= 0 && !opts.smeltFuel)) {
          const fuel = sparePlankFuel(step, index);
          if (fuel) {
            if (coalIndex >= 0) {
              const [coalMine] = out.splice(coalIndex, 1);
              projected.coal -= coalMine.count;
            }
            step.count = Math.min(step.count, Math.floor(fuel.totalTicks / 200));
            step.fuelPlan = [fuel];
          }
        }
        const fuel = step.fuelPlan[0];
        if (opts.smeltFuel && (fuel.item !== opts.smeltFuel || !(projected[fuel.item] >= fuel.count))) {
          return { ok: false, reason: `insufficient or unsupported smelt fuel: ${opts.smeltFuel}`, steps: [] };
        }
      }
      if (step.action === 'craft') {
        if (craftRequiresTable(step.item)) ensureCraftingTable(index);
        ensureCraftInputs(step);
      }
      out.push(step);
      applyProgressionStep(projected, step);
      index++;
    }
    plan.steps = out.slice(start);
    plan.projectedInventory = normalizeCounts(projected);
  }

  return { steps: out, projectedInventory: normalizeCounts(projected) };

  function ensureCraftingTable(stepIndex = 0) {
    if (craftingTableReady) return;
    if ((projected.crafting_table || 0) < 1) {
      const pending = futureCraftDemand(steps, stepIndex, projected);
      ensurePlanks(4 + pending.planks, 'crafting_table plus pending tool crafts require plank-equivalent supplies');
      const craftTable = {
        action: 'craft',
        item: 'crafting_table',
        count: 1,
        requires: { wood_planks: 4 },
        reason: 'portable crafting_table for field crafting',
      };
      out.push(craftTable);
      applyProgressionStep(projected, craftTable);
    }
    const placeTable = {
      action: 'place_workstation',
      item: 'crafting_table',
      workstation: 'crafting_table',
      workstationAction: 'place',
      reason: 'place portable crafting_table for field crafting',
    };
    out.push(placeTable);
    applyProgressionStep(projected, placeTable);
    craftingTableReady = true;
  }

  function ensureCraftInputs(step) {
    const requires = step.requires || {};
    if (requires.stick > 0) ensureSticks(requires.stick, `${step.item} requires stick support`);
    if (requires.wood_planks > 0) ensurePlanks(requires.wood_planks, `${step.item} requires plank support`);
  }

  function sparePlankFuel(step, stepIndex) {
    const pending = futureCraftDemand(steps, stepIndex, projected);
    // A recipe can spend a different plank species than the aggregate wood budget predicts.
    const woodTypes = new Set(Object.keys(projected).filter(isWoodPlanks));
    for (const log of Object.keys(projected).filter(isWoodLog)) woodTypes.add(planksNameForLog(log));
    if (woodTypes.size > 1 && (pending.planks || out.some(s => s.requires?.wood_planks))) return null;
    // The provisional coal batch can include extra ore beyond the planned crafts.
    const needed = Math.min(step.count, pending.ingots - (projected.iron_ingot || 0));
    const tablePlanks = craftingTableReady || projected.crafting_table ? 0 : 4;
    const spare = woodPlankCount(projected) + 4 * woodLogCount(projected) - pending.planks - tablePlanks;
    if (spare <= 0) return null;
    const wood = Object.keys(projected).filter(name => projected[name] > 0).sort();
    for (const source of [...wood.filter(isWoodPlanks), ...wood.filter(isWoodLog)]) {
      const item = isWoodLog(source) ? planksNameForLog(source) : source;
      if (opts.smeltFuel && opts.smeltFuel !== item) continue;
      if (item === 'crimson_planks' || item === 'warped_planks') continue;
      const fuel = singleFuelFor(item, needed, opts.fuelTicks);
      if (!fuel || fuel.count > spare) continue;
      if (pending.sticks) ensureSticks(pending.sticks, 'reserve sticks for pending tool crafts');
      const missing = fuel.count - (projected[item] || 0);
      if (missing > 0) {
        const logs = Math.ceil(missing / 4);
        if (!isWoodLog(source) || logs > projected[source]) continue;
        craftPlanks(source, logs, 'use spare wood for smelting');
      }
      return fuel;
    }
    return null;
  }

  function ensureSticks(count, reason) {
    const needed = positiveInteger(count, 1);
    const missing = Math.max(0, needed - (projected.stick || 0));
    if (missing <= 0) return;
    const recipeCount = Math.ceil(missing / 4);
    ensurePlanks(recipeCount * 2, reason);
    const craftSticks = {
      action: 'craft',
      item: 'stick',
      count: recipeCount,
      requires: { wood_planks: recipeCount * 2 },
      reason,
    };
    out.push(craftSticks);
    applyProgressionStep(projected, craftSticks);
  }

  function ensurePlanks(count, reason) {
    const needed = positiveInteger(count, 1);
    ensurePlankEquivalent(needed, reason);
    while (woodPlankCount(projected) < needed) {
      const logName = preferredWoodLog(projected);
      if (!logName) return;
      const missing = needed - woodPlankCount(projected);
      const recipeCount = Math.min(projected[logName] || 0, Math.ceil(missing / 4));
      if (recipeCount <= 0) return;
      craftPlanks(logName, recipeCount, reason);
    }
  }

  function craftPlanks(logName, recipeCount, reason) {
    const craft = {
      action: 'craft',
      item: planksNameForLog(logName),
      count: recipeCount,
      requires: { [logName]: recipeCount },
      reason,
    };
    out.push(craft);
    applyProgressionStep(projected, craft);
  }

  function ensureFurnace(stepIndex = 0) {
    if (furnaceReady) return;
    ensureCraftingTable(stepIndex);
    if ((projected.furnace || 0) < 1) {
      const missingCobble = Math.max(0, 8 - (projected.cobblestone || 0));
      if (missingCobble > 0) {
        if (!expandPriorCobblestoneCollect(missingCobble)) {
          const collectCobble = {
            action: 'collect',
            block: 'cobblestone',
            item: 'cobblestone',
            count: missingCobble,
            reason: 'portable furnace requires 8 cobblestone',
          };
          out.push(collectCobble);
          applyProgressionStep(projected, collectCobble);
        }
      }
      const craftFurnace = {
        action: 'craft',
        item: 'furnace',
        count: 1,
        requires: { cobblestone: 8 },
        reason: 'portable furnace for field smelting',
      };
      out.push(craftFurnace);
      applyProgressionStep(projected, craftFurnace);
    }
    const placeFurnace = {
      action: 'place_workstation',
      item: 'furnace',
      workstation: 'furnace',
      workstationAction: 'place',
      reason: 'place portable furnace for field smelting',
    };
    out.push(placeFurnace);
    applyProgressionStep(projected, placeFurnace);
    furnaceReady = true;
  }

  function expandPriorCobblestoneCollect(count) {
    const extra = positiveInteger(count, 1);
    for (let i = out.length - 1; i >= 0; i -= 1) {
      const step = out[i];
      if (step?.action !== 'collect') continue;
      if (step.block !== 'cobblestone' && step.item !== 'cobblestone') continue;
      step.count = positiveInteger(step.count, 1) + extra;
      step.reason = `${step.reason || 'collect cobblestone'}; plus portable furnace requires ${extra} more cobblestone`;
      projected.cobblestone = (projected.cobblestone || 0) + extra;
      return true;
    }
    return false;
  }

  function ensurePlankEquivalent(count, reason) {
    const available = woodPlankCount(projected) + woodLogCount(projected) * 4;
    const missing = Math.max(0, count - available);
    if (missing <= 0) return;
    const collectLogs = Math.ceil(missing / 4);
    const collectWood = {
      action: 'carry_or_collect',
      item: 'wood_log',
      block: opts.woodLog,
      count: collectLogs,
      reason,
    };
    out.push(collectWood);
    applyProgressionStep(projected, collectWood);
  }
}

function futureCraftDemand(steps, startIndex, inventory) {
  let planks = 0;
  let sticks = 0;
  let ingots = 0;
  for (let i = startIndex; i < (steps || []).length; i++) {
    const step = steps[i];
    if (step?.action !== 'craft') continue;
    const requires = step.requires || {};
    planks += Number(requires.wood_planks || 0);
    sticks += Number(requires.stick || 0);
    ingots += Number(requires.iron_ingot || 0);
  }
  planks += Math.ceil(Math.max(0, sticks - (inventory.stick || 0)) / 4) * 2;
  return { planks, sticks, ingots };
}

function applyProgressionStep(inventory, step) {
  if (step.action === 'carry_or_collect' && step.item === 'wood_log') {
    inventory[step.block] = (inventory[step.block] || 0) + positiveInteger(step.count, 1);
    return;
  }
  if (step.action === 'collect' && step.item) {
    inventory[step.item] = (inventory[step.item] || 0) + positiveInteger(step.count, 1);
    return;
  }
  if (step.action === 'mine' && step.item) {
    inventory[step.item] = (inventory[step.item] || 0) + positiveInteger(step.count, 1);
    return;
  }
  if (step.action === 'smelt') {
    const count = positiveInteger(step.count, 1);
    inventory[step.input] = Math.max(0, (inventory[step.input] || 0) - count);
    inventory[step.output] = (inventory[step.output] || 0) + count;
    for (const fuel of step.fuelPlan || []) {
      inventory[fuel.item] = Math.max(0, (inventory[fuel.item] || 0) - fuel.count);
    }
    return;
  }
  if (step.action === 'craft') {
    consumeCraftRequirements(inventory, step.requires || {});
    inventory[step.item] = (inventory[step.item] || 0) + craftOutputCount(step.item, positiveInteger(step.count, 1));
    return;
  }
  if (step.action === 'place_workstation') {
    const item = step.workstation || step.item;
    inventory[item] = Math.max(0, (inventory[item] || 0) - 1);
  }
}

function craftOutputCount(item, recipeCount) {
  const count = positiveInteger(recipeCount, 1);
  if (isWoodPlanks(item)) return count * 4;
  if (item === 'stick') return count * 4;
  return count;
}

function planIronIngredientDemand(ingotCount, inventory, fuelTicks, opts = {}) {
  const allowGathering = opts.allowGathering !== false;
  const demand = Math.max(0, Math.ceil(Number(ingotCount) || 0));
  const haveIngots = inventory.iron_ingot || 0;
  const ingotsToCreate = Math.max(0, demand - haveIngots);
  const haveRaw = inventory.raw_iron || 0;
  const missingRawIron = Math.max(0, ingotsToCreate - haveRaw);
  const collectRawIron = allowGathering ? missingRawIron : 0;
  const smeltCount = ingotsToCreate;
  // A progression smelt loads just one fuel. Defer wood until workstation costs are known.
  let fuel = Object.keys(inventory)
    .filter(name => opts.smeltFuel
      ? name === opts.smeltFuel && !isWoodPlanks(name)
      : name !== 'stick' && !isWoodLog(name) && !isWoodPlanks(name))
    .map(name => singleFuelFor(name, smeltCount, fuelTicks))
    .filter(row => row && row.count <= inventory[row.item])
    .sort((a, b) => a.totalTicks - b.totalTicks || a.count - b.count || a.item.localeCompare(b.item))[0];
  let collectFuelCoal = 0;
  if (smeltCount && !fuel && allowGathering) {
    fuel = singleFuelFor('coal', smeltCount, fuelTicks) || singleFuelFor('coal', smeltCount);
    collectFuelCoal = Math.max(0, fuel.count - (inventory.coal || 0));
  }
  const missing = {
    ...(allowGathering ? {} : { raw_iron: missingRawIron }),
    ...(fuel ? {} : { fuel_ticks: smeltCount * 200 }),
  };
  return {
    smeltCount,
    collectRawIron,
    collectFuelCoal,
    fuel,
    missing: normalizeCounts(missing),
  };
}

function singleFuelFor(item, smeltCount, fuelTicks) {
  const burnTicks = fuelTicksForItem(item, fuelTicks);
  if (burnTicks <= 0 || smeltCount <= 0) return null;
  const count = Math.ceil(smeltCount * 200 / burnTicks);
  return { item, count, burnTicks, totalTicks: count * burnTicks };
}

function planWoodSupport({ stickDemand = 0, plankDemand = 0 } = {}, inventory = {}) {
  const sticksNeeded = Math.max(0, Math.ceil(Number(stickDemand) || 0));
  const planksNeeded = Math.max(0, Math.ceil(Number(plankDemand) || 0));
  const directSticks = Math.min(sticksNeeded, inventory.stick || 0);
  const missingSticks = sticksNeeded - directSticks;
  const planksForSticks = Math.ceil(missingSticks / 4) * 2;
  const totalPlankDemand = planksNeeded + planksForSticks;
  const availablePlanks = woodPlankCount(inventory) + woodLogCount(inventory) * 4;
  const missingPlanks = Math.max(0, totalPlankDemand - availablePlanks);
  const collectLogs = missingPlanks > 0 ? Math.ceil(missingPlanks / 4) : 0;
  return {
    collectLogs,
    missing: collectLogs > 0 ? { wood_log: collectLogs } : {},
  };
}

function planCobblestoneSupport(cobblestoneDemand, inventory, opts = {}) {
  const demand = Math.max(0, Math.ceil(Number(cobblestoneDemand) || 0));
  const missing = Math.max(0, demand - (inventory.cobblestone || 0));
  if (missing <= 0) return { collectCobblestone: 0, missing: {} };
  if (opts.allowGathering === false) return { collectCobblestone: 0, missing: { cobblestone: missing } };
  return { collectCobblestone: missing, missing: {} };
}

function woodLogCount(inventory) {
  return Object.entries(inventory || {})
    .filter(([name]) => isWoodLog(name))
    .reduce((sum, [, count]) => sum + count, 0);
}

function woodPlankCount(inventory) {
  return Object.entries(inventory || {})
    .filter(([name]) => isWoodPlanks(name))
    .reduce((sum, [, count]) => sum + count, 0);
}

function isWoodLog(name) {
  return /_(log|wood|stem|hyphae)$/.test(String(name || ''));
}

function isWoodPlanks(name) {
  return String(name || '').endsWith('_planks');
}

function preferredWoodLog(inventory) {
  return Object.keys(inventory || {})
    .filter((name) => isWoodLog(name) && (inventory[name] || 0) > 0)
    .sort((a, b) => woodLogPreference(a) - woodLogPreference(b) || a.localeCompare(b))[0] || null;
}

function woodLogPreference(name) {
  if (name === 'oak_log') return 0;
  if (name.endsWith('_log')) return 1;
  if (name.endsWith('_wood')) return 2;
  if (name.endsWith('_stem')) return 3;
  if (name.endsWith('_hyphae')) return 4;
  return 5;
}

function unsupportedCraftRequirements(requirements) {
  return Object.fromEntries(
    Object.entries(requirements || {}).filter(([name]) => (
      name !== 'iron_ingot'
      && name !== 'stick'
      && name !== 'wood_planks'
      && name !== 'cobblestone'
    ))
  );
}

function consumeCraftRequirements(inventory, requirements) {
  for (const [name, count] of Object.entries(requirements || {})) {
    if (name === 'stick') {
      consumeStickSupport(inventory, count);
      continue;
    }
    if (name === 'wood_planks') {
      consumeWoodPlankSupport(inventory, count);
      continue;
    }
    inventory[name] = Math.max(0, (inventory[name] || 0) - count);
  }
}

function consumeWoodPlankSupport(inventory, count) {
  let remaining = Math.max(0, Math.ceil(Number(count) || 0));
  for (const name of Object.keys(inventory).filter(isWoodPlanks).sort()) {
    if (remaining <= 0) break;
    const used = Math.min(remaining, inventory[name] || 0);
    inventory[name] = Math.max(0, (inventory[name] || 0) - used);
    remaining -= used;
  }
  for (const name of Object.keys(inventory).filter(isWoodLog).sort()) {
    if (remaining <= 0) break;
    const logsNeeded = Math.ceil(remaining / 4);
    const logs = Math.min(logsNeeded, inventory[name] || 0);
    inventory[name] = Math.max(0, (inventory[name] || 0) - logs);
    const producedPlanks = logs * 4;
    const used = Math.min(remaining, producedPlanks);
    remaining -= used;
    const surplus = producedPlanks - used;
    if (surplus > 0) inventory[planksNameForLog(name)] = (inventory[planksNameForLog(name)] || 0) + surplus;
  }
}

function consumeStickSupport(inventory, count) {
  let remaining = Math.max(0, Math.ceil(Number(count) || 0));
  const direct = Math.min(remaining, inventory.stick || 0);
  inventory.stick = Math.max(0, (inventory.stick || 0) - direct);
  remaining -= direct;
  if (remaining <= 0) return;

  for (const name of Object.keys(inventory).filter(isWoodPlanks).sort()) {
    if (remaining <= 0) break;
    const planksNeeded = Math.ceil(remaining / 4) * 2;
    const planks = Math.min(planksNeeded, Math.floor((inventory[name] || 0) / 2) * 2);
    if (planks <= 0) continue;
    inventory[name] = Math.max(0, (inventory[name] || 0) - planks);
    const sticksFromPlanks = Math.floor(planks / 2) * 4;
    const used = Math.min(remaining, sticksFromPlanks);
    remaining = Math.max(0, remaining - used);
    const surplus = sticksFromPlanks - used;
    if (surplus > 0) inventory.stick = (inventory.stick || 0) + surplus;
  }
  if (remaining <= 0) return;

  for (const name of Object.keys(inventory).filter(isWoodLog).sort()) {
    if (remaining <= 0) break;
    const logsNeeded = Math.ceil(remaining / 8);
    const logs = Math.min(logsNeeded, inventory[name] || 0);
    inventory[name] = Math.max(0, (inventory[name] || 0) - logs);
    const sticksFromLogs = logs * 8;
    const used = Math.min(remaining, sticksFromLogs);
    remaining = Math.max(0, remaining - used);
    const surplus = sticksFromLogs - used;
    if (surplus > 0) inventory.stick = (inventory.stick || 0) + surplus;
  }
}

function planningRecipeRequirements(item, recipe, registry) {
  return normalizePlanningRequirements(recipeRequirementOverride(item) || recipeRequirements(recipe, registry));
}

function recipeRequirementOverride(item) {
  if (item === 'wooden_pickaxe') return { wood_planks: 3, stick: 2 };
  if (item === 'stone_pickaxe') return { cobblestone: 3, stick: 2 };
  if (item === 'iron_pickaxe') return { iron_ingot: 3, stick: 2 };
  if (item === 'iron_sword') return { iron_ingot: 2, stick: 1 };
  if (item === 'crafting_table') return { wood_planks: 4 };
  if (item === 'furnace') return { cobblestone: 8 };
  return null;
}

function normalizePlanningRequirements(requirements) {
  const out = {};
  for (const [name, rawCount] of Object.entries(requirements || {})) {
    const count = Math.max(0, Math.ceil(Number(rawCount) || 0));
    if (count <= 0) continue;
    const normalized = planningRequirementName(name);
    out[normalized] = (out[normalized] || 0) + count;
  }
  return normalizeCounts(out);
}

function planningRequirementName(name) {
  if (isWoodPlanks(name)) return 'wood_planks';
  if (name === 'cobbled_deepslate' || name === 'blackstone') return 'cobblestone';
  return name;
}

function craftRequiresTable(item) {
  return !['crafting_table', 'stick'].includes(item) && !isWoodPlanks(item);
}

function planksNameForLog(name) {
  const text = String(name || '').replace(/^stripped_/, '');
  if (text.endsWith('_log')) return text.replace(/_log$/, '_planks');
  if (text.endsWith('_wood')) return text.replace(/_wood$/, '_planks');
  if (text.endsWith('_stem')) return text.replace(/_stem$/, '_planks');
  if (text.endsWith('_hyphae')) return text.replace(/_hyphae$/, '_planks');
  return 'oak_planks';
}

function positiveInteger(value, fallback) {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.ceil(n) : fallback;
}

function errorMessage(err) {
  return err?.message || String(err);
}
