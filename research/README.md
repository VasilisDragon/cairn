# The bot made the pickaxe. Why did it give up?

A quick thank-you to the folks behind [HimahimaAgent](https://github.com/koebiko/HimahimaAgent-release).
I had no idea anyone had built on Cairn for a Minecraft AI competition.
Finding your entry made my day and got me digging through the results I'd
left on my computer. I hope these save the next person a few evenings of
watching a bot get stuck in the same spot.

If you're comparing raw actions with higher-level skills, start with
[what the old runs can tell you](comparing-skills.md). For an example of
a pickup that looked successful for the wrong reason, see the separate
[Fabric experiment](owned-drop/README.md).

I also [checked the setup for 840 navigation attempts](navigation/README.md).
For 190 of the 400 attempts with start logs, the controller saw the player
more than 20 blocks from the requested area. Every one of those attempts
failed. The notes separate those cases from the repeated route tests.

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
