// Shared synthetic choice between gathering wood and visiting a village.
export function publicEnvelope(id = 'e1', boundary = 1, overrides = {}) {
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
