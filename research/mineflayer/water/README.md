# The bot got out of the water. Why did the test fail?

In **T171** the bot aimed at a blocked bank, switched to the opposite bank
and stood on dry ground. It returned to `NORMAL` with a minimum sampled
health of 20. The fixture still failed. It required a fallback swim even
though all five tracking events had a target.

The [13 recorded trials](outcomes.csv) come from four Mineflayer fixtures
on May 28, 2026. Seven passed. Nine had at least one stable dry reading
during escape and recorded a return to `NORMAL`. Two of those nine failed
for different reasons.

| Trial | What happened in the arena | Why the fixture failed |
| --- | --- | --- |
| T168 | The bot stood on the remaining step at `(1,1,0)`. It was dry on 42 of 45 checks. | No target stall occurred. The fixture timed out waiting for the bot to pick another target. |
| T171 | The tracking target changed from X=2 to X=−3. The bot reached the intended alternate bank at `(-3,1,0)`. | The assertion required at least one `water_escape.fallback-swim` event. Both the null-target and fallback counts were zero. |

The next version removed the unconditional fallback requirement. T172 and
T173 both passed with zero fallback swims. T167 started without a visible
target and logged two fallback swims before reaching the bank.
The layouts and checks changed between runs, so these
counts cannot estimate a survival rate.

## How bobbing can hide a stall

[stalls.csv](stalls.csv) contains all eight target-stall events in order
within each trace. The controller keeps two timers for each view of motion.
One measures time since movement exceeded a threshold. The other measures
time since distance to the target improved enough.

| Timers at T171's stall | Since movement | Since progress |
| --- | ---: | ---: |
| All three axes | 118 ms | 1,888 ms |
| Horizontal plane | 2,815 ms | 2,546 ms |

Vertical motion can restart the 3D timer while the bot makes no headway
toward shore. Across all eight recorded stalls, both horizontal timers
crossed 2,500 ms while both 3D timers stayed under that threshold.
See the [controller](../../../src/reactive/reactive.js) and
[offline water tests](../../../test/offline/reactive_water.test.js) for
the current rules. These readings cannot reconstruct the full trajectory.

## Reconstruct the four layouts

These are relative block placements from the recorded setup commands.
They describe the intended arena before fluid updates. Start with air.
Use inclusive ranges, water at Y=0 over smooth stone at Y=−1, and feet at
`(0.5,0,0.5)` unless specified. Each bank has a grass block at the given
height with short grass directly above it.

| Layout | Water X | Water Z | Bank and special conditions |
| --- | --- | --- | --- |
| No visible shore · T166–T167 | −3…8 | −8…8 | X=9…13, Y=0 across the same Z range. T166 used Z=−2…2 for both water and bank. T167 also set the starting view toward +X. |
| Stalled target · T168–T173 | −2…0 | −1…1 | Single grass blocks at `(2,-1,0)` and `(-3,0,0)`. A smooth stone wall at X=1, Y=0…4, Z=−1…1 blocks the nearer target. See variations below. |
| Surface float · T174–T176 | −3…2 | −5…5 | X=3…8, Y=0 across the same Z range. Hold the bot at `(0.5,1.05,0.5)` facing +X with repeated teleports until a surface stall or the 7 s limit. |
| Vegetated shore · T177–T178 | −2…1 | −2…2 | X=2…5, Y=0 across the same Z range. Check that the controller can select a landing in short grass. |

T168–T170 placed the alternate grass block one lower, at `(-3,-1,0)`.
T168 built the wall through Y=2, then cleared headroom from Y=1 upward.
The clear command removed six blocks, leaving a one-block step. T169–T173
cleared headroom first and then built the five-block wall.

## Read the records

Join `trace` to [the server summaries](../traces.csv). Each archive report
matched one row by scenario, elapsed milliseconds and all ten event counts.
The IDs group scenarios and do not indicate execution order.

- `wrapper_ok` is the runner verdict. `fixture_ok` and `failure` come from
  the fixture's terminal event. Failure text stops before embedded diagnostics.
- `dry_checks` counts stable dry readings among `escape_checks`. The three
  `dry_*` coordinates give the relative feet cell at those readings.
  `final_sample` distinguishes a saved arena reading from one taken after
  cleanup. T168's `final_dry` was false at the cleanup location.
- `returned_normal` records the transition out of `WATER_ESCAPE`.
  `tracking`, `null_targets`, `target_stalls`, `fallback_swims` and
  `surface_stalls` count logged events. Repeated events may describe one incident.
- Blank means unreported or inapplicable. T174 stopped after 23 surface
  hold ticks without a stall signal. It never entered the escape checks,
  so there is no sampled minimum health. A blank fallback count likewise
  differs from a measured zero.

From the repository root, run `node --test research/mineflayer/water/water.test.mjs`
to check the joins, verdicts and timer comparisons offline.
