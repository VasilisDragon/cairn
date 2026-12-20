# Five pickups, three catches, two fish left over

T076 passed. The server recorded five pickups across four fishing calls.
The last call reported depositing three items. The bot still carried a cod
and a pufferfish. The numbers agree once you separate the last call from
the whole run. None of these reports includes an independent count of the
chest contents.

## What counted as completion?

All three runs below asked for three catches and a deposit. The controller
reported success in each. The top-level report passed two.

| Trace | Top-level report | Reported replans | Failed skill results | Deposit reported by the skill | Final inventory besides the rod |
| --- | --- | ---: | ---: | --- | --- |
| T075 | Failed | 3 | 3 | 1 cod, 1 leather, 1 salmon | Empty |
| T076 | Completed | 3 | 3 | 2 pufferfish, 1 salmon | 1 cod, 1 pufferfish |
| T078 | Completed | 0 | 0 | 3 cod | Empty |

**T075 has a receipt.** The last entry in `timing.skillRuntime` records a
successful `fish_and_deposit` and names the transferred items. The separate
`executor.lastSkillResult` field is absent. Reading only that field would
lose the deposit. The [current reporter](../../../scripts/advisor-live-plan.js)
keeps the last result and can accept a recovered goal. The table preserves
the original verdict.

**T075 and T076 each show six failures in the advisor table.** Each had
three failed skill results and three `queue.failure` events. The reporter
counts both. Each run then had a fourth, successful fishing call.

**T074 shows why a pickup count alone is misleading.** The server recorded
five cod and three salmon. All eight were still in the final inventory.
The run ended with a stuck walk to the chest and no recorded deposit.

## Check all ten runs

Join [observations.json](observations.json) to [advisor.csv](../advisor.csv)
and [traces.csv](../traces.csv) by `trace`. These are the same ten recorded
Mineflayer runs, T069–T078. The goal changed from ten catches in the first
two runs to three in the remaining eight. Treat them as case studies.

- `targetCatches` comes from the goal. A `receipt` gives the catch count and
  deposited quantities from a successful fishing skill's result text.
  `lastSkillOk` preserves the separate executor verdict when available.
  A null receipt means the report lacks an explicit deposit result.
- `pickups` sums item quantities across the whole server trace, including
  incidental items such as dirt. The server table's `item_pickup` counts
  events. `finalInventory` comes from the bot's final inventory snapshot.
  A null value means missing evidence. T073 timed out without that snapshot.
- `failedResults` counts failed skill calls across all skills, excluding
  interruptions. Add `queueFailures` to reproduce `failed_skill_count`.
- `replanEvents` counts logged `goal.replan` events. Keep the controller's
  `reported_replans` separate. T074 logged six events and reported seven
  replans. A zero event count means the log contained no such event.

Run `node --test research/evidence.test.mjs` from the repository root.
For each available final snapshot, the check adds the reported deposits
to what the bot still held, excluding the starting rod, and compares that
sum with the server pickups by item.
