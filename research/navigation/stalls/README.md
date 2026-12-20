# Why did nine routes stall at almost exactly 0.8 blocks?

In case 3 the bot held forward for all 80 samples in the last 8.997 seconds.
Its horizontal position never changed. It still had 2.80 blocks to go, but
its next waypoint was just **0.80000352 blocks** away. The configured
arrival radius was 0.8. Rounding the telemetry to two decimals hides the gap.

Replay the [13 recorded failures](run-10.json) from the 40 attempts in
[run 10](../README.md#a-narrower-repeatability-check). Run from the repo
root with Node.js 22 or newer. Both scripts use only built-in modules.

```sh
node research/navigation/stalls/diagnose.mjs
node --test research/navigation/stalls/stalls.test.mjs
```

| Cases | Observations | Hypothesis to investigate |
| --- | --- | --- |
| 3, 11, 13, 16, 18, 20, 27, 32, 40 | All nine ended less than 0.000004 blocks beyond the radius. Each had an active route and forward input throughout the window. Cases 13, 16 and 18 also held jump. | Check the waypoint advancement rule against the actual collision boundary. |
| 4 | The planner rejected 49 drops and three rises. | Inspect the allowed descent. |
| 19, 23, 36 | The planner rejected more rises than drops. | Inspect the allowed climb. |

The last four attempts reported `no_path`. Their counts cover rejected
edges throughout a search. They cannot identify one blocking cell. The
nine movement labels are also hypotheses. The logs give no result for a
different radius, and these May 2026 routes predate the standalone voxel library.

## Read a window

Pass your own JSON array as the first argument to [diagnose.mjs](diagnose.mjs).
Join the recorded rows to [attempts.csv](../attempts.csv) using `run-10` and
`index` (`case_index`). The CSV alone lacks the trajectories.

- Each `stuck` record includes the last 80 of 240 retained samples in order.
  `windowMs` spans the first and last sample. Both `stuck` and `timeout`
  use at most 80 samples. `repeat` (1–80, default 1) groups consecutive
  identical observations after projection. Ratios are fractions of samples.
- `x` and `z` are offsets in blocks from the first point of this **window**.
  The actual trial start is unknown. `distance` measures remaining goal
  distance, `yaw` is in degrees, and `jump` and `onGround` are booleans.
  `pushing` means forward input was active or forward movement exceeded 0.05.
- `probeFound` describes a preliminary route check. `routeLength`,
  `waypointIndex` and `waypointDistance` come from the final execution sample.
  `waypoint_boundary` requires a remaining waypoint within
  [`arriveEpsilon`, `arriveEpsilon` + 0.05], forward effort in at least
  half the samples and under 0.35 blocks of net horizontal movement.
  A near-goal miss takes precedence. Missing measurements stay unknown.
- The `multi_block_elevation` failures retain the planner's sparse
  `rejectCounts` histogram. Zero bins were omitted. Optional `rejectSamples`
  contain `fromY` and `toY`. Optional final `probe` cells can supply
  `current` (`feetY`, `surfaceY`), `ahead` or `waypoint` (`step`, `walkable`,
  `hazard`) with `feetSolid` and `headSolid`. The tests demonstrate those
  fields with synthetic data.

## Compare matched routes

[compare.mjs](compare.mjs) takes two **complete** runs. Run 10 lacks measured
starts and this extract includes only failures, so use new observations.
Here is a synthetic baseline.

```json
{
  "run": "a", "controller": "old", "world": "A", "fixture": "reset-1",
  "gameVersion": "1.21.4", "selection": "all", "startTolerance": 1,
  "clientsAfter": 0,
  "rows": [
    {
      "index": 1, "attempt": 1, "kind": "short", "start": [0, 64, 0],
      "goal": [4, 64, 0], "startSource": "observed",
      "observedStart": [0, 64, 0], "outcome": "failure"
    }
  ]
}
```

Save as `before.json`. Copy to `after.json`, change the run to `b`, controller
to `new` and outcome to `success`, then run

```sh
node research/navigation/stalls/compare.mjs before.json after.json
```

Expect one improved pair (`1/1`). Change only the observed X to 0.1 and
the candidate still scores 1/1 on its own, but the paired count drops to
zero. Each side must have a directly observed XYZ start within the
specified 3D tolerance in blocks. The two observations must match exactly.

Run IDs must differ. Match world, fixture reset, game version, selection
rules and tolerance. Both runs must confirm zero clients left after cleanup.
Inspect `blocked` before interpreting paired results. Each run lists submitted
and eligible counts and its own success rate (null for no eligible rows).
Duplicate or incomplete index/attempt keys, invalid setups, interruptions
and unknown outcomes are excluded. Only explicit `success` and `failure`
on matching routes contribute to transitions. Check `unmatched` and
`excluded` before drawing conclusions. Multiple attempts on one route
are correlated observations.
