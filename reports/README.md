# Reports

Evidence artifacts from live verifier runs and earlier offline calibration.

## Canonical acceptance set

[`overnight-phase2/iron-tier-reliability.md`](overnight-phase2/iron-tier-reliability.md)
is the canonical close-out matrix for iron-tier autonomous progression.
The five `iron_tier_verified` runs under `overnight-phase2/` are the
headline acceptance set. Per-run reports there carry `status:
iron_tier_verified` and `outcome: success` when the close-out criteria
(itemGoal.met, noBotDeath, pluginTelemetryClosed) hold.

## Earlier phase 1 reports

`overnight-phase1/` holds the earlier from-empty and constrained
iron-tier proofs. These predate the dedicated iron-tier verifier and
may preserve legacy `live_plan_*` status fields even when
`itemGoal.met=true`. They are retained as historical evidence, not
part of the headline acceptance set; the canonical matrix is the
authoritative claim.

## Advisor calibration

In all five runs the bot had to gather 10 oak logs.
The [four controlled cases](advisor-live-calibration-evidence.json) were
recorded on May 24, 2026 (UTC). The [accepted plan](advisor-live-plan.json)
comes from a separate May 25 run. Check the summaries offline from the
repository root with `node scripts/advisor-live-calibration.js --dry-run`.
Coverage of 5/5 means each proposal class has an example. These selected
runs cannot tell us how often the bot succeeds. They predate the v2
evidence format, so a generated report still marks provenance incomplete.

In each of the four cases a one-step plan passed schema validation.
The controller stopped three of them before any skill ran. Those three
records show `finalOutcome.ok: false` because the gathering goal failed.

- **Rejected and unsafe** both used a zombie to trigger flight. In both
  runs the survival controller owned the pathfinder. The unsafe case also
  recorded a nearby zombie and a retreat decision.
- **Stale** had two signals after a teleport. The bot had moved 8 blocks
  against a limit of 2 and recent damage had changed its combat state.
- **Recovery** began when a fatal fall interrupted collection. The bot
  ran `recover_drops` once after respawn and finished gathering without
  replanning. The two distinct skills in `skillsExecuted` account for
  three invocations, one preemption and two results. A successful recovery
  result does not establish that the bot retrieved every item.

Two earlier recovery attempts explain the setup. Water escape repeatedly
interrupted the first attempt, prompting a fix to stop retrying. In the
second, the bot already had the logs. The retained run started with those
logs cleared and a nearby spawn point.

For new live trials, pass a separate `--evidence` path to the case runner
to keep the archived examples intact.

## What can I reproduce?

The [first-call replay](advisor-first-call-replay.md) and
[F3 replay](advisor-f3-replay.md) summarize historical checks. Their
original response files stayed private. A fresh checkout can inspect the
outcomes but cannot replay those calls. The fishing, mining and recovery
captures also describe earlier server sessions.

For a replay with the inputs included, try [six saved strategy replies](../research/strategy/README.md#six-case-strategy-replay).
The [research guide](../research/README.md) also links the run tables
and offline simulations.

Running `npm run test:det` can overwrite tracked reports here, including
the two replay summaries. Use a disposable checkout to compare a fresh
evaluation with the archived files.
