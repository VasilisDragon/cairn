# When does a cave mining trial start?

T002 reported `goal complete`. The only skill that ran was `observe`.
The server recorded zero broken blocks. Three more attempts ended in
emergency logout after suffocation during setup. None reached mining.

[Read the seven recorded trials](trials.csv) or join them by `trace`
to [server counts](../traces.csv), [advisor outcomes](../advisor.csv)
and [call records](../advisor-calls.csv). Each archived report matched
one server trace by scenario, elapsed milliseconds and all ten event
counts. The outcomes here also use the controller reports and trial
notes. Empty fields mean unavailable or inapplicable.

## Four attempts at three ores

- **T002** had a truncated first reply. The repair passed validation
  with one observation. The controller reported completion
  (`mission_ok=1`), the wrapper recorded `live_plan_failed` and the
  three-ore objective was unmet. The wrapper still tracked logs.
- **T003, T004 and T005** recorded 25, 30 and 30 damage events
  respectively. Trial notes identify suffocation during staging.
  All three plans failed activation as the bot entered emergency mode.
  The fifth planned attempt was skipped after those repeated failures.
  It has no trace.

Count all four when assessing the full mission. None provides a test of
ore selection, travel to ore or pickup. Dividing mining successes by
four would hide the reason the trials stopped.

## Two dry controls and one separate hazard lane

T138 and T139 used prepared equipment and a single visible ore target.
Both rejected the requested feet cell and the cell one block below it
because the floor was air. The third candidate had deepslate support.
`selected_dy` is its height relative to the request.

| Observation | T138 | T139 |
| --- | ---: | ---: |
| Time to reach the pathing target | 2,987 ms | 2,991 ms |
| Mining phase | 6,488 ms | 5,796 ms |
| Break / pickup events during mining | 6 / 6 | 2 / 2 |
| Diamond ore blocks mined / diamonds gained | 1 / 1 | 1 / 1 |

At the three-second check, both runs showed the bot grounded and dry
at the selected center, with air at feet and head, health still at 20
and zero damage events during entry. The old stability
check logged grounded state and position without enforcing both. The
recordings cannot establish whether today's three-tick check would pass.
The pathing probe had its own destination. The mining counts exclude
other phases, while the server CSV spans the whole fixture. Other
blocks also broke, so count diamonds using the inventory change.

**T137** crossed a constructed lane in 1,822 ms. Fire sat over a magma
block. The bot entered an adjacent column and took no damage. Its
closest sampled distance to the hazard center was 1.62 blocks across
18 samples, above the 1.05 requirement. This was a movement test with
no mining goal. Natural lava routes remain untested here.

## Try the entry check offline

After `npm ci` at the repository root, run
`node --test research/mineflayer/cave/entry.test.mjs`. The
[synthetic layouts](entry.test.mjs) include an air gap, a blocked head
cell and a nearby lava block. They use Minecraft block shapes without
opening a game or contacting a model.

1. Before moving, call [`selectCaveStart(request, blockAt)`](entry.js)
   with the requested feet position and a loaded block snapshot.
   The search checks the column down six blocks, then up two, then
   repeats on two surrounding rings. It requires air at feet and head,
   a solid floor, two exits and a known 3×3×3 neighborhood
   clear of immediate hazards. A null result stops setup.
2. Use the selected center as the expected position. Arm
   [`waitForTestStart`](../../../src/runtime/test_start.js) before
   teleporting. It confirms the server move and checks the actual
   landing for three stable ticks. Keep the requested and selected
   positions separate when comparing starts.
3. Pass that result to `canStartCaveTrial` with the selected center,
   before/after health, damage delta and water reading. Reject missing
   evidence, health loss, damage or immersion. After setup passes,
   record separate durations for pathing and mining.

The example shares the [current terrain checks](../../../README.md#verified-test-starts)
and issues no commands. The live runners still require the exact
position you supply.
