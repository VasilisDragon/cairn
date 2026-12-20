import test from 'node:test';
import assert from 'node:assert/strict';
import mcDataLoader from 'minecraft-data';

import {
  expandCraftingPlan,
  planMiningFieldKit,
  planMiningToolProgression,
  planToolForBlock,
  readBotInventoryCounts,
} from '../../src/state/materials.js';

const registry = mcDataLoader('1.21.4');

test('inventory reader reports unavailable bot inventory without throwing', () => {
  const result = readBotInventoryCounts({
    inventory: {
      items() {
        throw new Error('inventory cache unavailable');
      },
    },
  });

  assert.deepEqual(result, {
    ok: false,
    inventory: {},
    error: 'inventory cache unavailable',
  });
});

test('the planner uses matching planks across bot inventory stacks', () => {
  const { inventory } = readBotInventoryCounts({
    inventory: { items: () => [{ name: 'oak_planks', count: 3 }, { name: 'oak_planks', count: 1 }] },
  });
  const plan = expandCraftingPlan({ name: 'crafting_table' }, { inventory, registry });

  assert.equal(plan.ok, true);
  assert.deepEqual(plan.craftPlan.map(step => step.requires), [{ oak_planks: 4 }]);
  assert.deepEqual(plan.remaining, {});
});

test('mining tool progression plans iron upgrade before blocked gold and diamond targets', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['coal_ore', 'iron_ore', 'gold_ore', 'diamond_ore'],
    inventory: { stone_pickaxe: 1, cooked_beef: 32 },
    registry,
  });

  assert.equal(plan.ok, true);
  assert.deepEqual(plan.targets.harvestable.map((target) => target.block), ['coal_ore', 'iron_ore']);
  assert.deepEqual(plan.targets.blocked.map((target) => target.block), ['gold_ore', 'diamond_ore']);
  assert.deepEqual(plan.requiredTools, ['iron_pickaxe']);
  assert.equal(plan.requiredToolPlans[0].item, 'iron_pickaxe');
  assert.deepEqual(plan.requiredToolPlans[0].requires, { iron_ingot: 3, stick: 2 });
  assert.deepEqual(plan.steps.map((step) => `${step.action}:${step.item || step.input || step.block}`), [
    'mine:raw_iron',
    'carry_or_collect:wood_log',
    'carry_or_collect:wood_log',
    'craft:oak_planks',
    'craft:crafting_table',
    'place_workstation:crafting_table',
    'collect:cobblestone',
    'craft:furnace',
    'place_workstation:furnace',
    'craft:stick',
    'smelt:raw_iron',
    'craft:iron_pickaxe',
  ]);
  assert.deepEqual(plan.steps[0], {
    action: 'mine',
    block: 'iron_ore',
    item: 'raw_iron',
    count: 3,
    reason: 'iron_pickaxe requires 3 iron_ingot',
  });
  assert.deepEqual(plan.optionalToolPlans[0], {
    item: 'iron_sword',
    ok: false,
    optional: true,
    reason: 'skip optional iron_sword; missing materials',
    missing: { fuel_ticks: 400, raw_iron: 2 },
  });
  assert.equal(plan.fieldKit.required, true);
  assert.equal(plan.fieldKit.needsCraftingTable, true);
  assert.equal(plan.fieldKit.needsFurnace, true);
  assert.deepEqual(plan.fieldKit.recommendedCarry, { cobblestone: 8, wood_log: 2 });
  assert.deepEqual(plan.fieldKit.missingPortableSupplies, { cobblestone: 8, wood_log: 2 });
  assert.equal(plan.fieldKit.execution.selfContainedInFieldReady, false);
  assert.match(plan.fieldKit.reasoning.join(' '), /crafting-table access/);
});

test('mining tool progression expands from empty inventory through table, stone, furnace, and iron pickaxe', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: {},
    registry,
  });

  assert.equal(plan.ok, true);
  assert.deepEqual(plan.requiredTools, ['wooden_pickaxe', 'stone_pickaxe', 'iron_pickaxe']);
  assert.deepEqual(plan.steps.map((step) => `${step.action}:${step.item || step.input || step.block || step.workstation}`), [
    'carry_or_collect:wood_log',
    'carry_or_collect:wood_log',
    'craft:oak_planks',
    'craft:crafting_table',
    'place_workstation:crafting_table',
    'craft:stick',
    'craft:wooden_pickaxe',
    'collect:cobblestone',
    'craft:stone_pickaxe',
    'mine:raw_iron',
    'mine:coal',
    'craft:furnace',
    'place_workstation:furnace',
    'smelt:raw_iron',
    'craft:stick',
    'craft:iron_pickaxe',
  ]);
  assert.equal(plan.steps.find((step) => step.action === 'collect' && step.item === 'cobblestone')?.count, 11);
  assert.equal(plan.fieldKit.recommendedCarry.wood_log, 3);
  assert.deepEqual(plan.projectedInventory, {
    iron_pickaxe: 1,
    oak_planks: 1,
    stick: 2,
    stone_pickaxe: 1,
    wooden_pickaxe: 1,
  });
});

test('mining tool progression treats explicit required crafts as progression outputs', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['iron_ore'],
    inventory: {},
    registry,
    requiredCrafts: ['iron_pickaxe'],
    optionalCrafts: [],
  });

  assert.equal(plan.requiredCraftPlans[0].item, 'iron_pickaxe');
  assert.deepEqual(plan.requiredTools, ['wooden_pickaxe', 'stone_pickaxe']);
  assert.deepEqual(plan.steps.map((step) => `${step.action}:${step.item || step.input || step.block || step.workstation}`), [
    'carry_or_collect:wood_log',
    'carry_or_collect:wood_log',
    'craft:oak_planks',
    'craft:crafting_table',
    'place_workstation:crafting_table',
    'craft:stick',
    'craft:wooden_pickaxe',
    'collect:cobblestone',
    'craft:stone_pickaxe',
    'mine:raw_iron',
    'mine:coal',
    'craft:furnace',
    'place_workstation:furnace',
    'smelt:raw_iron',
    'craft:stick',
    'craft:iron_pickaxe',
  ]);
  assert.equal(plan.steps.find((step) => step.action === 'collect' && step.item === 'cobblestone')?.count, 11);
  assert.equal(plan.projectedInventory.iron_pickaxe, 1);
});

test('mining tool progression adds optional iron sword when surplus raw iron and wood are ready', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 5, coal: 1, oak_log: 1 },
    registry,
  });

  assert.equal(plan.ok, true);
  assert.deepEqual(plan.requiredTools, ['iron_pickaxe']);
  assert.equal(plan.requiredToolPlans[0].resourceReady, true);
  assert.equal(plan.optionalToolPlans[0].item, 'iron_sword');
  assert.equal(plan.optionalToolPlans[0].resourceReady, true);
  assert.deepEqual(plan.steps.map((step) => `${step.action}:${step.item || step.input || step.output || step.block}`), [
    'carry_or_collect:wood_log',
    'craft:oak_planks',
    'craft:crafting_table',
    'place_workstation:crafting_table',
    'collect:cobblestone',
    'craft:furnace',
    'place_workstation:furnace',
    'smelt:raw_iron',
    'craft:stick',
    'craft:iron_pickaxe',
    'craft:iron_sword',
  ]);
  assert.deepEqual(plan.projectedInventory, {
    iron_pickaxe: 1,
    iron_sword: 1,
    oak_planks: 2,
    stick: 1,
    stone_pickaxe: 1,
  });
});

test('iron smelting uses only spare matching planks after reserving future tool sticks', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 3, spruce_log: 1 },
    craftingTableAccess: true,
    furnaceAccess: true,
    registry,
  });

  assert.deepEqual(plan.steps.map(step => step.item || step.action), [
    'spruce_planks', 'stick', 'smelt', 'iron_pickaxe',
  ]);
  assert.deepEqual(plan.steps.find(step => step.action === 'smelt').fuelPlan, [
    { item: 'spruce_planks', count: 2, burnTicks: 300, totalTicks: 600 },
  ]);
  assert.deepEqual(plan.projectedInventory, { iron_pickaxe: 1, stone_pickaxe: 1, stick: 2 });
  assert.equal(plan.fieldKit.plankDemand, 4);
  assert.equal(plan.fieldKit.execution.selfContainedInFieldReady, true);
});

test('iron smelting retains coal when planks are reserved, incompatible or short', () => {
  for (const supplies of [
    { oak_planks: 6 }, // table and stick recipe
    { crafting_table: 1, oak_planks: 3 },
    { crafting_table: 1, birch_planks: 1, oak_planks: 3 }, // only oak can supply the stick recipe
    { crafting_table: 1, stick: 2, spruce_planks: 1, oak_planks: 1 },
    { crafting_table: 1, stick: 2, warped_planks: 2 },
    { crafting_table: 1, stick: 2, bamboo: 6, bowl: 3 }, // enough total heat, two fuel types
  ]) {
    const plan = planMiningToolProgression({
      oreTargets: ['diamond_ore'],
      inventory: { stone_pickaxe: 1, raw_iron: 3, ...supplies },
      furnaceAccess: true,
      registry,
    });

    assert.deepEqual(plan.steps.filter(step => step.action === 'mine').map(step => step.item), ['coal']);
    assert.equal(plan.steps.some(step => step.action === 'carry_or_collect'), false);
    assert.equal(plan.steps.find(step => step.action === 'smelt').fuelPlan[0].item, 'coal');
    assert.equal(plan.projectedInventory.iron_pickaxe, 1);
  }
});

test('explicit fuel determines the gathering trip and batch size even with other fuel on hand', () => {
  const options = {
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 8, charcoal: 1, oak_planks: 2, stick: 2 },
    craftingTableAccess: true,
    furnaceAccess: true,
    optionalCrafts: [],
    registry,
  };
  const coal = planMiningToolProgression({ ...options, smeltFuel: 'coal' });
  assert.deepEqual(coal.steps.filter(step => step.action === 'mine').map(step => step.item), ['coal']);
  assert.equal(coal.steps.find(step => step.action === 'smelt').fuelPlan[0].item, 'coal');
  const planks = planMiningToolProgression({ ...options, smeltFuel: 'oak_planks' });
  assert.equal(planks.steps.some(step => step.action === 'mine'), false);
  assert.equal(planks.steps.find(step => step.action === 'smelt').count, 3);
  assert.equal(planks.projectedInventory.raw_iron, 5);
  assert.equal(planks.projectedInventory.charcoal, 1);
});

test('plank fuel covers both iron crafts and reserves sticks before smelting extra ore', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 8, stick: 2, oak_planks: 6 },
    craftingTableAccess: true,
    furnaceAccess: true,
    registry,
  });

  const smelt = plan.steps.find(step => step.action === 'smelt');
  assert.equal(plan.steps.some(step => step.action === 'mine'), false);
  assert.equal(smelt.count, 6);
  assert.deepEqual(smelt.fuelPlan, [{ item: 'oak_planks', count: 4, burnTicks: 300, totalTicks: 1200 }]);
  assert.equal(plan.projectedInventory.iron_pickaxe, 1);
  assert.equal(plan.projectedInventory.iron_sword, 1);
  assert.equal(plan.projectedInventory.raw_iron, 2);
  assert.equal(plan.projectedInventory.stick, 3);
});

test('mining tool progression treats any wood planks as stick support', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 3, coal: 1, spruce_planks: 2 },
    registry,
  });

  assert.equal(plan.requiredToolPlans[0].resourceReady, true);
  assert.equal(plan.steps.filter((step) => step.action === 'carry_or_collect').length, 1);
  assert.deepEqual(plan.projectedInventory, {
    iron_pickaxe: 1,
    stick: 2,
    stone_pickaxe: 1,
  });
});

test('mining tool progression does not count an uncraftable single plank as stick support', () => {
  const plan = planMiningToolProgression({
    oreTargets: ['diamond_ore'],
    inventory: { stone_pickaxe: 1, raw_iron: 3, coal: 1, spruce_planks: 1 },
    registry,
  });

  assert.equal(plan.requiredToolPlans[0].resourceReady, false);
  assert.deepEqual(plan.requiredToolPlans[0].missing, { wood_log: 1 });
  assert.deepEqual(plan.steps.map((step) => `${step.action}:${step.item || step.input || step.block}`), [
    'carry_or_collect:wood_log',
    'carry_or_collect:wood_log',
    'craft:oak_planks',
    'craft:crafting_table',
    'place_workstation:crafting_table',
    'collect:cobblestone',
    'craft:furnace',
    'place_workstation:furnace',
    'smelt:raw_iron',
    'craft:stick',
    'craft:iron_pickaxe',
  ]);
  assert.deepEqual(plan.projectedInventory, {
    iron_pickaxe: 1,
    oak_planks: 2,
    spruce_planks: 1,
    stick: 2,
    stone_pickaxe: 1,
  });
});

test('tool planning prefers stone over copper as the cheap iron-tier prerequisite', () => {
  const syntheticRegistry = {
    blocksByName: {
      iron_ore: {
        name: 'iron_ore',
        harvestTools: {
          1: true,
          2: true,
          3: true,
        },
      },
    },
    items: {
      1: { name: 'copper_pickaxe' },
      2: { name: 'stone_pickaxe' },
      3: { name: 'iron_pickaxe' },
    },
  };

  const plan = planToolForBlock('iron_ore', {}, syntheticRegistry);

  assert.deepEqual(plan.missingTools, ['stone_pickaxe', 'copper_pickaxe', 'iron_pickaxe']);
});

test('mining field kit preflight reports portable workstation supplies and blockers', () => {
  const fieldKit = planMiningFieldKit({
    inventory: { oak_log: 1, cobblestone: 4 },
    steps: [
      { action: 'smelt', input: 'raw_iron', output: 'iron_ingot', count: 3 },
      { action: 'craft', item: 'iron_pickaxe', count: 1, requires: { iron_ingot: 3, stick: 2 } },
    ],
  });

  assert.equal(fieldKit.required, true);
  assert.equal(fieldKit.needsCraftingTable, true);
  assert.equal(fieldKit.needsFurnace, true);
  assert.deepEqual(fieldKit.recommendedCarry, { cobblestone: 8, wood_log: 2 });
  assert.deepEqual(fieldKit.missingPortableSupplies, { cobblestone: 4, wood_log: 1 });
  assert.equal(fieldKit.execution.selfContainedInFieldReady, false);
  assert.deepEqual(fieldKit.execution.blockers, [
    'missing portable supply wood_log:1',
    'missing portable supply cobblestone:4',
  ]);
});
