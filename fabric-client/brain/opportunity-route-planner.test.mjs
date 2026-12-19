import assert from 'node:assert/strict';
import test from 'node:test';

import { planOpportunityRoutes } from '@vasilisdragon/opportunity-route-planner';

function ledger(deficit = {}) {
  return {
    owned: {},
    reserved: { planks: 6 },
    deficit,
  };
}

function baseline(overrides = {}) {
  return {
    choiceId: 'proven_baseline',
    p75Seconds: 600,
    reliability: 0.9,
    failureUpperBound: 0.1,
    components: [],
    ...overrides,
  };
}

function opportunity(id, overrides = {}) {
  return {
    id,
    kind: 'village',
    safe: true,
    ready: true,
    feasible: true,
    reliability: 0.95,
    failureUpperBound: 0.02,
    travelP75Seconds: 20,
    executionP75Seconds: 20,
    uncertaintyPenaltySeconds: 5,
    estimatedGain: {},
    ...overrides,
  };
}

function resourceBaseline(deficit, components, overrides = {}) {
  return {
    ledger: ledger(deficit),
    baseline: baseline({ components, ...overrides }),
  };
}

test('adjacent valuable village beats baseline while the same distant village does not', () => {
  const model = resourceBaseline({ nutrition: 18 }, [
    { id: 'food', resource: 'nutrition', mode: 'proportional', p75Seconds: 480 },
  ]);
  const near = opportunity('village:near', {
    travelP75Seconds: 15,
    executionP75Seconds: 35,
    estimatedGain: { nutrition: 18 },
  });
  const far = opportunity('village:far', {
    travelP75Seconds: 500,
    executionP75Seconds: 35,
    estimatedGain: { nutrition: 18 },
  });
  const result = planOpportunityRoutes({ ...model, opportunities: [far, near] });

  assert.equal(result.shouldSwitch, true);
  assert.deepEqual(result.recommendation.opportunityIds, ['village:near']);
  assert.ok(result.recommendation.conservativeBenefitSeconds >= 45);
  const farPlan = result.candidates.find((entry) => entry.opportunityIds.join() === 'village:far');
  assert.equal(farPlan.thresholdEligible, false);
});

test('village hay retains value when its inspected chest is empty', () => {
  const model = resourceBaseline({ nutrition: 18 }, [
    { id: 'food', resource: 'nutrition', mode: 'proportional', p75Seconds: 420 },
  ]);
  const hay = opportunity('village:hay', {
    estimatedGain: { nutrition: 18 },
    travelP75Seconds: 25,
    executionP75Seconds: 45,
  });
  const emptyChest = opportunity('village:empty_chest', {
    kind: 'container',
    estimatedGain: {},
    travelP75Seconds: 5,
    executionP75Seconds: 10,
  });
  const result = planOpportunityRoutes({ ...model, opportunities: [emptyChest, hay] });

  assert.equal(result.shouldSwitch, true);
  assert.deepEqual(result.recommendation.opportunityIds, ['village:hay']);
  const emptyOnly = result.candidates.find((entry) => entry.opportunityIds.join() === 'village:empty_chest');
  assert.equal(emptyOnly.conservativeBenefitSeconds < 0, true);
});

test('verified iron-pickaxe chest eliminates its modeled baseline step but remains unowned', () => {
  const model = resourceBaseline({ ironPickaxe: 1 }, [
    { id: 'iron_tool', resource: 'ironPickaxe', mode: 'all_or_nothing', p75Seconds: 500 },
  ]);
  const result = planOpportunityRoutes({
    ...model,
    opportunities: [opportunity('chest:smith', {
      kind: 'verified_container',
      estimatedGain: { ironPickaxe: 1 },
      travelP75Seconds: 25,
      executionP75Seconds: 20,
    })],
  });

  assert.equal(result.shouldSwitch, true);
  assert.equal(result.recommendation.baselineRemainingTimeSeconds, 100);
  assert.equal(result.recommendation.estimatedDeficitClearedForRanking, true);
  assert.equal(result.recommendation.authoritativeGoalSatisfied, false);
  assert.deepEqual(result.recommendation.authoritativeDeficit, { ironPickaxe: 1 });
  assert.equal(result.recommendation.requiresAuthoritativeVerification, true);
  assert.equal(Object.hasOwn(result.recommendation, 'estimatedGoalSatisfied'), false);
});

test('partial ingots reduce baseline continuation without falsely completing it', () => {
  const model = resourceBaseline({ ironIngots: 24 }, [
    { id: 'armor_iron', resource: 'ironIngots', mode: 'proportional', p75Seconds: 480 },
  ]);
  const result = planOpportunityRoutes({
    ...model,
    opportunities: [opportunity('chest:partial_iron', {
      estimatedGain: { ironIngots: 6 },
      travelP75Seconds: 10,
      executionP75Seconds: 10,
    })],
  });
  const plan = result.candidates[0];

  assert.equal(plan.estimatedResidualDeficit.ironIngots, 18);
  assert.equal(plan.baselineRemainingTimeSeconds, 480);
  assert.equal(plan.estimatedDeficitClearedForRanking, false);
  assert.equal(plan.authoritativeGoalSatisfied, false);
});

test('three guaranteed golem iron is modeled as partial yield, never owned completion', () => {
  const model = resourceBaseline({ ironIngots: 24 }, [
    { id: 'armor_iron', resource: 'ironIngots', mode: 'proportional', p75Seconds: 540 },
  ]);
  const result = planOpportunityRoutes({
    ...model,
    opportunities: [opportunity('golem:uuid', {
      kind: 'golem',
      conservativeEstimatedGain: { ironIngots: 3 },
      travelP75Seconds: 10,
      executionP75Seconds: 30,
    })],
  });
  const plan = result.candidates[0];

  assert.equal(plan.estimatedGain.ironIngots, 3);
  assert.equal(plan.estimatedResidualDeficit.ironIngots, 21);
  assert.deepEqual(plan.authoritativeDeficit, { ironIngots: 24 });
  assert.equal(plan.estimatedDeficitClearedForRanking, false);
});

test('exposed iron can remove an all-or-nothing descent step only in the cost model', () => {
  const model = resourceBaseline({ rawIron: 3 }, [
    { id: 'descend_for_iron', resource: 'rawIron', mode: 'all_or_nothing', p75Seconds: 500 },
  ]);
  const result = planOpportunityRoutes({
    ...model,
    opportunities: [opportunity('ore:exposed_iron', {
      kind: 'exposed_iron',
      estimatedGain: { rawIron: 3 },
      travelP75Seconds: 12,
      executionP75Seconds: 20,
    })],
  });

  assert.equal(result.shouldSwitch, true);
  assert.equal(result.recommendation.baselineRemainingTimeSeconds, 100);
  assert.equal(result.recommendation.estimatedDeficitClearedForRanking, true);
  assert.equal(result.recommendation.authoritativeGoalSatisfied, false);
});

test('unsafe night village and less-reliable shortcut are hard-vetoed', () => {
  const result = planOpportunityRoutes({
    ledger: ledger({ nutrition: 18 }),
    baseline: baseline(),
    opportunities: [
      opportunity('village:night', {
        safe: false,
        safety: { safe: false, reason: 'night hostiles' },
        estimatedGain: { nutrition: 18 },
      }),
      opportunity('village:risky', {
        reliability: 0.89,
        estimatedGain: { nutrition: 18 },
      }),
    ],
  });

  assert.equal(result.shouldSwitch, false);
  assert.deepEqual(result.rejectedOpportunities, [
    { id: 'village:night', reason: 'unsafe:night_hostiles' },
    { id: 'village:risky', reason: 'reliability_below_baseline' },
  ]);
});

test('both fifteen-percent and forty-five-second conservative thresholds are mandatory', () => {
  const percentageMiss = planOpportunityRoutes({
    ledger: ledger({ logs: 1 }),
    baseline: baseline({ p75Seconds: 400, components: [
      { id: 'wood', resource: 'logs', mode: 'all_or_nothing', p75Seconds: 50 },
    ] }),
    opportunities: [opportunity('small_percent', {
      failureUpperBound: 0,
      uncertaintyPenaltySeconds: 0,
      travelP75Seconds: 0,
      executionP75Seconds: 0,
      estimatedGain: { logs: 1 },
    })],
  });
  assert.equal(percentageMiss.candidates[0].conservativeBenefitSeconds, 50);
  assert.equal(percentageMiss.candidates[0].thresholdEligible, false);

  const secondsMiss = planOpportunityRoutes({
    ledger: ledger({ logs: 1 }),
    baseline: baseline({ p75Seconds: 200, components: [
      { id: 'wood', resource: 'logs', mode: 'all_or_nothing', p75Seconds: 40 },
    ] }),
    opportunities: [opportunity('small_seconds', {
      failureUpperBound: 0,
      uncertaintyPenaltySeconds: 0,
      travelP75Seconds: 0,
      executionP75Seconds: 0,
      estimatedGain: { logs: 1 },
    })],
  });
  assert.equal(secondsMiss.candidates[0].conservativeBenefitFraction, 0.2);
  assert.equal(secondsMiss.candidates[0].thresholdEligible, false);
});
