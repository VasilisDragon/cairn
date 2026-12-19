# Did the planner choose badly, or did the skill get stuck?

A model asks for an iron pickaxe. The bot crafts one, keeps mining, gets
stuck, and asks the model what to do next. Counting model calls alone
makes this look like expensive planning. [T100](README.md) is the run that
made me start checking inventory, task success and skill termination
separately.

## What transfers to a comparison of raw actions and skills?

[HimahimaAgent's comparison design][design] describes a shared controller
with raw actions, Cairn skills, or both. The November 15 note says the
three matched live runs were still pending at that point. The examples
below are from Cairn. I don't know whether these cases occurred in the
competition or affected any scores.

- **Check which code ran.** The [competition runtime][dispatch] dispatches
  skills to its own HTTP implementations. The [shared loop][loop] executes
  one skill at a time with background reactive behavior disabled. A change
  to Cairn's Mineflayer planner or Fabric client won't automatically change
  that experiment. Record the adapter revision as well as the model.
- **Define what counts as done.** The [HTTP progression skill][progression]
  checks the craft, then starts the requested final mining step. The
  [pickaxe task][judge] checks ingots, crafting and final inventory.
  Stopping after the craft could save time when the tool is the entire goal.
  It could also discard a separate order to bring back ore. Test both
  requests. Record time to first goal satisfaction and time to termination.
- **Keep the pickup claim precise.** The [HTTP collection code][sweep]
  describes a drop left behind until a later dig. An inventory increase
  can satisfy a quantity goal. To evaluate recovery of a particular drop,
  compare against the [tracked item experiment](owned-drop/README.md).
  In one of my Fabric controls, a different log supplied the gain.
- **Account for information and cost.** The design notes that skill
  descriptions can supply recipe and tool knowledge. Count prompt tokens,
  observations, model requests, internal API actions and elapsed time.
  A single skill choice can trigger several movements and inventory checks.
  Keep the initial observations and evidence available to the judge equal
  across conditions. Separate any runs with different observation policies.

## Which old traces are worth inspecting?

Join [phase7.csv](mineflayer/phase7.csv) and [advisor.csv](mineflayer/advisor.csv)
on `trace`. Each row below compares individual development runs. Changes to
code, terrain, model output and logging overlap. These are useful cases for
building regression tests, with no estimate of average effect size.

| Traces | Recorded observation | Question to test |
| --- | --- | --- |
| T100 → T101 | Both snapshots have the pickaxe. The first controller gave up after seven replans. The second skipped the extra mining and finished with zero replans. | Does a skill acknowledge an already satisfied craft goal while preserving an explicit request for surplus ore? |
| T103 → T104 | Both completed. After adding an exit for a tree yielding no logs, recorded no-break events went from 25 to 3. | When a tree makes no progress, can the bot try another tree without asking the model? |
| T106 → T107 | The first run repeatedly tried a westward shaft that opened into air. The next build could rotate directions and finished with 3 advisor requests versus 13. The log does not confirm a rotation. | Does replanning replay the same failed action? Preserve the failed directions and stop after the bounded alternatives. |
| T107 → T108 | Both completed. An experiment that allowed manual log digging after a pathfinder refusal recorded 1 no-break event versus 31 before. T110 later had 26. | Does improving one collection route transfer to a different canopy? Track which route the bot actually used. |
| T109, T114, T115 | T109 finished with one advisor request, two clearing events, two placements and no recorded walk retry. T114 and T115 logged walk retries and failed later. | Did the new branch execute? Separate a successful build from demonstrated recovery. |
| T110 | Pickup wait totaled 1,109 ms and there were zero recorded no-drop events. There were still 26 no-break events. | Is the delay before breaking a block or after an item falls? Try a drop below the bot and another within reach. |

## Which implementation are you testing?

In [the Cairn revision these notes were checked against][base], three
collection paths called missing functions. A log that was still there
after collection, a log out of reach after walking, or a refusal from
the pathfinder could raise a `ReferenceError`. The first is in
[collect][collect] and the other two are in [the movement helper][pathing].
I reproduced all three offline. If a benchmark uses that code, track
executor exceptions separately from invalid model choices. The competition
adapter has its own dispatch path, so even a copy of those files in a
repository doesn't establish that a competition run executed them.

The historical experiments also include manual digging and clearing
policies that differ from public Cairn. When comparing versions, log which
actions were allowed and whether a recovery branch actually ran. Changing
the available actions can change the task.

## A small experiment I'd run next

1. Save the same starting inventory, local terrain and objective for each
   condition. Fix the model settings, time budget and judge. Repeat across
   several worlds and vary the order of the conditions.
2. Hold the skill implementation fixed while comparing action menus.
   Then hold the menu fixed while changing one recovery rule. Record the
   number of attempts where that rule was actually eligible and triggered.
3. Report successful, failed and unresolved runs, including timeouts.
   Keep the first observed goal time even if the controller later fails.
   If the server can't identify a specific drop, leave that attribution
   unknown.

A separate [state machine guide](state-machines.md) covers the harder case
where an earlier action finishes after another one has taken control.

[design]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/benchmarks/minecraft/docs/shared-controller-interfaces-2026-11-15.md#L3-L35
[dispatch]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/cairn-fork/src/competition/runtime.js#L117-L125
[loop]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/benchmarks/minecraft/src/action-interface.js#L65-L74
[progression]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/cairn-fork/src/competition/mining-skills.js#L311-L385
[judge]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/benchmarks/minecraft/docs/production-progression.md#L57-L84
[sweep]: https://github.com/koebiko/HimahimaAgent-release/blob/6895c1baf4ef048c57abfa872b640cdf5f123058/cairn-fork/src/competition/core-skills.js#L128-L180
[base]: https://github.com/VasilisDragon/cairn/tree/d3d437fec1896875962484806f19ef48401cb7a4
[collect]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/collect.js#L515-L529
[pathing]: https://github.com/VasilisDragon/cairn/blob/d3d437fec1896875962484806f19ef48401cb7a4/src/skills/_pathing.js#L687-L706
