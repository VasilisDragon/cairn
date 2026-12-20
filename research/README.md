# Cairn research and run data

The bot made an iron pickaxe. Why did it give up? [Start with two forest
runs](#start-with-these-two-runs) and compare what the server recorded
with what the controller decided. You can follow the evidence in the
CSVs without installing Minecraft or calling a model.

## Choose a question

| Question | What you can check |
| Did the fish reach the chest? | [Reconcile ten fishing runs](mineflayer/fishing/README.md) using pickups, deposit receipts and final inventories. |
| --- | --- |
| What happened during 23 minutes of silence? | [Join four mission timelines](mineflayer/timeline/README.md) and see how seven failed skills produced fourteen notices. |
| Which iron pickaxe runs counted? | [Follow all 28 attempts](../reports/overnight-phase2/iron-tier-reliability.md#follow-all-28-attempts) and see why five successes qualified. |
| Did the bot escape the water? | [Check 13 trials](mineflayer/water/README.md) and see why two escapes failed the test. |
| Did a valid reply get the bot unstuck? | Join [857 requests](mineflayer/advisor-calls.csv) to [mission outcomes](#did-the-next-accepted-reply-get-the-bot-unstuck). Compare [five advisor decisions](../reports/README.md#advisor-calibration). |
| Did the cave bot get a chance to mine? | [Compare three suffocating starts with two prepared caves](mineflayer/cave/README.md) and check a starting position offline. |
| Did the bot start in the right place? | Of [840 navigation attempts](navigation/README.md), 400 had start logs. All 190 starts over 20 blocks off target failed. See also [which shaft trials count](navigation/README.md#which-shaft-trials-count). |
| Why did nine routes stall near 0.8 blocks? | [Replay the last 80 samples](navigation/stalls/README.md) and compare two runs with verified starts. |
| What does a 158/160 navigation result tell us? | [See which routes qualified](navigation/README.md#which-routes-made-it-into-the-test) and why three worlds ran out of eligible routes. |
| Why did making charcoal fail the test? | [Compare inventory changes with controller verdicts](fabric/charcoal/README.md) across six furnace attempts. |
| Where did the Fabric missions stop? | Compare [30 fresh-world attempts](fabric/README.md) with [17 controlled workstation cases](fabric/README.md#seventeen-controlled-workstation-cases). |
| Had the bot landed when mining resumed? | [Follow three interrupted jumps](fabric/landing/README.md) and account for a missing cobblestone. |
| What did the bot actually hit? | [Check the first block in sight](../fabric-client/field-notes.md#did-the-bot-interact-with-the-right-block) and see why a successful click still needs verification. |
| Can the bot find its way back after replacing a pickaxe? | [Follow a 49-cell trail](fabric/README.md#returning-to-the-mine-after-replacing-a-tool) and compare the controlled tests with five fresh worlds. |
| Did the bot pick up the right log? | Follow a [tracked drop](owned-drop/README.md) and [a detour the bot abandoned](route-commitment/README.md). Both studies include synthetic Java examples. |
| Can the bot trust a late suggestion? | Try [two reply timings](strategy/README.md#try-both-timings) or [record a disagreement](strategy/README.md#passive-comparison) without changing the plan. |
| How did eight eyes become sixteen? | [Score six saved replies](strategy/README.md#six-case-strategy-replay) under the original and corrected inventory rules. |
| Does restocking erase a blocked route? | [Replay five synthetic observations](strategy/memory/README.md) and inspect the next proposal. |
| What should a skill remember? | Examine [six cases for comparing actions with skills](comparing-skills.md) and [what survives an interruption](state-machines.md). |

## Check the examples locally

From the repository root, use Node.js 22 or newer.

```sh
npm ci
npm run test:research
```

The offline checks use the published files. The Python examples below
recompute counts from recorded observations. The strategy replay scores
saved model replies to synthetic inputs. The timing, passive comparison
and [shaft physics](navigation/README.md#when-ground-contact-fools-a-shaft-descent)
examples simulate conditions you can vary. The two Java examples have
separate JDK 21 instructions. See [the report guide](../reports/README.md)
for the limits of reproducing older runs.

## Start with these two runs

In May 2026 I was asking a Mineflayer bot to make an iron pickaxe. Here
are two forest runs from that work. You can inspect the [server events](mineflayer/pickaxe-events.csv)
and the [controller reports](mineflayer/advisor.csv) without a Minecraft
server or a model account.

| Observation | T100 · case 12 | T101 · case 13 |
| --- | ---: | ---: |
| Iron pickaxes in the server inventory snapshot | 1 | 1 |
| Item goal met | Yes | Yes |
| Controller reported success | No | Yes |
| Advisor call records | 13 | 1 |
| Replans reported | 7 | 0 |
| Skill interruptions logged | 224 | 1 |
| Water tracking events | 653 | 0 |
| Elapsed server time | 26 min 41 s | 4 min 45 s |

**T100** passed the item check. The agent still tried to mine another three
ores, and its final message said it gave up after seven replans. In the
server data you can see three raw iron pickups, a furnace placement, then
two more raw iron pickups. The server trace alone can't tell you when the
pickaxe was crafted.

**T101** used a check for a craft goal already met during preparation.
The executor explicitly recorded that it skipped the final mining step.
It finished with zero replans. These were successive development runs.
World state, model responses and code could all vary, so the difference
in elapsed time can't be attributed to one change.

**T102** is useful for testing a third outcome. The run timed out. The
report records a missed item goal, but there is no controller verdict or
server inventory snapshot. Preserve those blanks when analyzing it.

## Read the data

The files below are overlapping views. Join on `trace`, an arbitrary
local label for a single server log. Empty cells mean unavailable. For
boolean fields `1` means true and `0` means false.

| File | Rows | What you get |
| --- | ---: | --- |
| [traces.csv](mineflayer/traces.csv) | 183 | One row per server log, covering 20,206 recorded events in total. |
| [advisor.csv](mineflayer/advisor.csv) | 125 | A single unambiguous controller report for each included advisor trace. |
| [advisor-calls.csv](mineflayer/advisor-calls.csv) | 857 | Individual requests in order, with token counts, latency and validation outcomes. |
| [phase7.csv](mineflayer/phase7.csv) | 25 | Iron pickaxe retests with terrain, experiment labels, skill runtime and server inventory evidence. |
| [pickaxe-events.csv](mineflayer/pickaxe-events.csv) | 435 | All events for T100 and T101 in recorded order, with selected fields. |

### Server observations

- `scenario` is the test harness label. `elapsed_ms` measures time from
  the scenario start to the end, or to the individual event in the
  timeline. Ties preserve recorded order.
- Columns from `bot_move` onward count events. Each trace also has one
  start and one end event. A move is a logged sample, and a pickup can
  contain more than one item. End events also occur during cleanup.
- In the timeline, `material` is the block or picked-up item with the
  `minecraft:` prefix removed. `count` is the pickup stack size.
  The snapshot event marks when the server checked the inventory.
  `server_pickaxes` in the phase table sums the iron pickaxes in that
  snapshot. Each included phase case has at most one snapshot.

### Controller observations

- `task` groups similar goal prompts. `status` preserves the report's
  top-level label, including unfinished `live_plan_running` records.
  `item_met` comes from `mission.itemGoal.met`. `mission_ok` comes from
  `finalOutcome.ok` only when the controller reported a verdict.
- `call_records` counts logged `llm.request` entries in `advisorCalls`.
  `failed_skill_count` is the executor's recorded count. `skill_preempted`
  and `water_tracking` count the diagnostic events `skill.preempted` and
  `water_escape.tracking`. For these two counters, an absent key in a populated map
  counts as zero. One incident can generate many events.
- `case` preserves the original retest number, including gaps. `terrain`
  and `experiment` come from the test names. `skill_runtime_ms` is the
  report's `totalSkillRuntimeMs`.
- In the advisor table, `terminal` groups final messages by the last
  failure, rejection, completion or timeout. `unreported` means there
  was no verdict and no timeout flag. The label `no_eligible_oak` means
  the collector ran out of eligible targets under its current constraints.
  The underlying cause might have occurred much earlier.
- `reported_replans` uses `finalOutcome.replans` or the explicit number
  in a "gave up after N re-plans" message. This is the controller's own
  count. Reconstructing it from request or event counts can give a
  different answer.

### Additional Phase 7 counters

- `no_break` counts `collect.no-break` events. The collection call returned
  while the block was still there and the inventory had not increased.
  `no_drop` counts `collect.no-drop` events. Neither measures unique blocks.
- `pickup_wait_ms` comes from `totalPickupWaitMs`. `path_stuck` and
  `bad_json` count `path.stuck` and `plan.bad-json` events. A later retry
  can still succeed.
- `placed` counts `place_workstation.placed` events. `walk_retry` and
  `clear_space` count `place_workstation.walk-retry` and
  `place_workstation.clear-space`. Clearing was available in historical
  experiments. Public placement doesn't automatically clear terrain.
- Logging changed over the series. For `no_break`, `walk_retry` and
  `clear_space` I preserved a blank when the event key was absent.
  A blank alone can't establish that the behavior never occurred.

### Find the disagreement yourself

Run this from the repository root with Python 3. It joins the three tables
and compares the recorded item result with the controller's verdict.

```python
import csv
from pathlib import Path

def rows(name):
    with (Path("research/mineflayer") / name).open(encoding="utf-8", newline="") as f:
        return {row["trace"]: row for row in csv.DictReader(f)}

server, advisor = rows("traces.csv"), rows("advisor.csv")
for trace, case in rows("phase7.csv").items():
    report = advisor[trace]
    if report["item_met"] == "1" and report["mission_ok"] == "0":
        print(trace, report["terminal"], case["server_pickaxes"], server[trace]["elapsed_ms"])
```

Expected output is `T100 ore_attempt_limit 1 1600893`.

## Did the next accepted reply get the bot unstuck?

In both T106 and T107, the second model reply hit the 2,048-token limit.
The controller rejected the JSON and accepted a one-step plan on the
next call. T107 finished the pickaxe. T106 had that same sequence four
times and eventually stopped with open air ahead.

The [call history](mineflayer/advisor-calls.csv) covers 119 of the 125
controller reports. The other six recorded zero requests. Join on
`trace` and sort by numeric `call_no` within each trace. Each row is one
request, including requests with no recorded reply. `latency_ms` measures
elapsed time. Older prompt and completion counts appear in `input_tokens`
and `output_tokens`. The `validation` field describes the controller's
response check. `rejection_stage` distinguishes bad JSON from invalid
skills. `accepted_steps` counts proposed steps before execution. Seven
older calls have only `legacy_schema_valid` for validation. A pending
result means the record has no final decision.

I grouped traces by the first request's token limit and counted calls at
that same limit. This excludes 26 calls capped at 2,048 because those
traces started at 4,096. Another 134 calls have no recorded limit.

| First limit | Traces | Calls at that limit | Hit limit | Next call had a 1,024 limit and passed validation |
| ---: | ---: | ---: | ---: | ---: |
| 1,536 | 39 | 185 | 117 | 111 |
| 2,048 | 41 | 188 | 78 | 78 |

All 189 accepted follow-ups had one step. Across the **58 traces** that
contained these pairs, the controller reported 44 failures and 11
successes. Three traces had no mission verdict. The sequence
alone cannot establish why a follow-up was made. One capped call (T115,
call 10) still shows pending. Goals, prompts and code changed across
runs, so the difference between rows cannot isolate the effect of the cap.

To reproduce the counts, run this with Python 3 from the repository root.

```python
import csv
from collections import Counter, defaultdict
from pathlib import Path

data = Path("research/mineflayer")
calls = defaultdict(list)
with (data / "advisor-calls.csv").open(newline="") as f:
    for row in csv.DictReader(f):
        calls[row["trace"]].append(row)

outcomes = Counter()
counts = defaultdict(Counter)
with (data / "advisor.csv").open(newline="") as f:
    for report in csv.DictReader(f):
        seq = sorted(calls[report["trace"]], key=lambda r: int(r["call_no"]))
        assert len(seq) == int(report["call_records"])
        if not seq or seq[0]["max_tokens"] not in ("1536", "2048"):
            continue
        cap = seq[0]["max_tokens"]
        at_cap = [i for i, r in enumerate(seq) if r["max_tokens"] == cap]
        hits = [i for i in at_cap if seq[i]["limit_hit"] == "1" and seq[i]["finish_reason"] == "length"]
        pairs = [i for i in hits if i + 1 < len(seq) and seq[i + 1]["max_tokens"] == "1024"
                 and seq[i + 1]["validation"] == "accepted"]
        counts[cap].update(traces=1, calls=len(at_cap), hits=len(hits), pairs=len(pairs))
        if pairs:
            outcomes[report["mission_ok"] or "unreported"] += 1

for cap in sorted(counts):
    print(cap, counts[cap])
print(outcomes)
```

## Where the sample came from

I matched 282 archived Paper server logs to saved reports by exact run ID.
204 IDs appeared in the development reports. I excluded 21 already referenced
in [Cairn's published reports](https://github.com/VasilisDragon/cairn/tree/d3d437fec1896875962484806f19ef48401cb7a4/reports).
All 183 retained logs have consistent run IDs and both boundary events.
Of their 128 advisor logs, 125 had exactly one matching JSON report with
the same plugin ID. Two had multiple matches and one lacked a direct match.
All three remain in the server table only.

The phase table includes 24 attempts with the same iron pickaxe prompt and
one birch-specific variant (T095). These experiments mix retries, controlled
setups, changing code and ongoing debugging. Treat them as examples for
reproducing failures. Use the [published close-out matrix](../reports/overnight-phase2/iron-tier-reliability.md)
for the original qualification criteria.

I left out account details, original IDs, coordinates, wall-clock timestamps,
raw prompts and model replies. The timelines support event analysis, but
don't contain enough information to replay a world.

For ideas about what to test next, see [What survives an interruption?](state-machines.md).

## Thanks

A quick thank-you to the folks behind [HimahimaAgent](https://github.com/koebiko/HimahimaAgent-release).
I had no idea anyone had built on Cairn for a Minecraft AI competition.
Finding your entry made my day and got me digging through the results I'd
left on my computer. I hope these save the next person a few evenings of
watching a bot get stuck in the same spot.
