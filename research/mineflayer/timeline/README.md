# What happened during 23 minutes of silence?

In T100 the server logged a cobblestone pickup at 216,853 ms. The next
event was an inventory snapshot at 1,600,599 ms. In that gap the controller
logged **223 interruptions and seven failed skill results**. The snapshot
showed an iron pickaxe. The controller gave up.

Join the recorded server and controller streams locally with Node.js 22
or newer. Run from the repository root.

```sh
node research/mineflayer/timeline/timeline.mjs T100
node research/mineflayer/timeline/timeline.mjs T158 --events
node --test research/mineflayer/timeline/timeline.test.mjs
```

The first command prints the summary. Add `--events` to include each
timestamped observation. `untimed` holds records with missing timestamps.
All four traces already appear in [the server table](../traces.csv).

| Trace | Skill results | What the controller reported | What the server recorded |
| --- | --- | --- | --- |
| [T100](../../README.md#start-with-these-two-runs) | 224 interrupted, 7 failed | Gave up at the ore attempt limit | One iron pickaxe in the final snapshot |
| T101 | 1 interrupted, 2 succeeded | Craft goal met, skipped final mining | One iron pickaxe in the final snapshot |
| T102 | 1 failed, 1 interrupted | Run timed out without a verdict | Scenario closed without an inventory snapshot |
| T158 | 1 succeeded | Placement fixture passed | One table placed, one fewer in inventory |

## Why does the advisor table say 14 failures?

T100 has 231 skill invocations. The 224 interruptions leave seven failed
results. Seven queue failure notices bring the [reported count](../advisor.csv)
to 14. The [reporter](../../../scripts/advisor-live-plan.js) counts both
`skill.result` with `ok: false` and `queue.failure`. Here we count each
invocation once and show queue notices separately. Dividing every reported
count by two would miss cases where only the queue reported a failure.

The final failed result came at 1,599,393 ms, before the server snapshot.
Neither stream gives the time the pickaxe was crafted. Similarly, the
interruption timestamps show that the controller kept working without
telling us exactly what happened in the world between samples.

## Placement control

T158 started on a prepared floor with one supplied crafting table. The
fixture saw air above stone. The server recorded the following sequence.

| Elapsed ms | Observation |
| ---: | --- |
| 2,203 | One crafting table in inventory |
| 7,255 | Movement sample followed by a crafting table placement |
| 8,374 | Zero crafting tables in inventory |
| 8,903 | Scenario closed |

The client logged its activation fallback at 7,255 ms and skill success at
7,367 ms. The shared timestamp cannot establish which action caused the
placement. The exact invocation time is missing. The fixture's final report
at 8,386 ms includes the block it verified before cleanup. This control
tests placing a supplied table. It says nothing about gathering materials
or crafting the table from scratch.

## How to reuse the join

`joinTimeline(readMission('T101'), 45_000)` in [timeline.mjs](timeline.mjs)
returns the summary and events. Pass your own `{ outcome, skills, observations }`
with the same columns for a single trace. Times are milliseconds from the
server's scenario start. The join preserves row order within a stream on
ties. Clock skew across streams is unknown. Blanks mean unavailable.

- [skills.csv](skills.csv) has 237 invocations. For the three forest runs
  we paired queue handoffs with runtime records in order, checking skill
  names, nonoverlap and elapsed time against logged duration within 1 ms.
  `detail` groups result messages. The placement result comes from the
  fixture log. A pre-placement check cannot supply its start time.
- [observations.csv](observations.csv) adds 214 server events for T102 and
  T158 and four fixture observations. The reader reuses the 435 existing
  [pickaxe events](../pickaxe-events.csv) for T100 and T101 and adds the
  [phase table](../phase7.csv) inventory totals to their snapshots.
  `count` measures stack size for a pickup or item total for a snapshot.
- [outcomes.csv](outcomes.csv) separates run timeout, queue notices and
  controller verdict. Flags use 1 for true and 0 for false. Only T158
  supplies a timed verdict. The other reports lack that timestamp, even
  where the verdict is known. We matched each report to its server log
  and checked the scenario, elapsed duration and all ten event counts
  against the public trace.

`movement` uses server movement samples. `activity` also includes blocks,
pickups, snapshots and other server signals, including damage. It does
not measure goal completion. `maxMs` is the longest interval between two
samples. `tailMs` runs from the last sample to scenario closure. Missing
endpoints yield `null`. Gaps of at least 45 seconds trigger a warning by
default. T101 passed with 49,541 ms between the last movement sample and
closure. A warning never changes the recorded verdict.
