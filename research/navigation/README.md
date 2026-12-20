# Did the bot start where I put it?

I remembered the bot getting stranded on a single block in the air. When
I went back through my logs, I found the test that built the platform.
I also found a different problem. In one Fabric attempt, I asked the bot
to travel 4.3 blocks. The controller logged it starting 350 blocks from
where I expected it to be.

The [840 recorded attempts](attempts.csv) come from ten Fabric campaigns on
May 29, 2026. They used a scripted controller, damage resistance and water
breathing. The code and sampling rules changed between runs. They predate
the standalone voxel library.

## The single block was real

On May 28 I spotted the bot on an elevated 1×1 grass block after a failed
Mineflayer iron-pickaxe test. I repeated the same goal from a point about
three blocks away horizontally and six blocks lower, where I'd checked the
ground myself. The bot made the pickaxe. Both runs used the teleport
helper. The starting position changed and the bot made its own decisions,
so this pair alone can't tell us what caused the failure.

A separate shaft test caught the problem in the setup itself. The runner
checked a landing on oak leaves with four walkable neighbors and a path
to a log, then placed a grass block and teleported the player **seven
blocks above** that landing. The shaft search couldn't find a safe entrance.
The next setup found the leftover block, zero walkable neighbors and no
route to the resource. It stopped before planning. I excluded both attempts
from shaft diagnosis. None of these Mineflayer runs appear in the Fabric CSV.

The [current Mineflayer runners](../../README.md#verified-test-starts)
leave terrain alone on teleport and check the mission bot after setup.
The [Fabric navigation stub](../../fabric-client/README.md#checking-a-navigation-trials-starting-position)
checks the requested feet position before starting a trial. These changes
apply to new runs only. For natural terrain tests, also check for leftover
fixture blocks and record whether a route to the resource exists.

## Which shaft trials count?

The [Mineflayer controller table](../mineflayer/advisor.csv) records the
last failure. These notes from the May 28 shaft trials explain what
happened earlier. Join the [server observations](../mineflayer/traces.csv)
on `trace` to compare movement and block breaks.

- **T116 and T117** are the iron pickaxe pair above. T117 succeeded.
  The next trial, **T118**, failed while pursuing a diamond pickaxe.
  Both T117 and T118 predate the change to an exact descent goal.
  An earlier write-up cited them when evaluating that change, but the
  same reports were already in the archive before the fix.
- **T119** started on the artificial block. **T120** started on the
  canopy. Both ended with `no_shaft_start`. Neither tested a deep
  descent. Three more setups in this series stopped before the first
  model call and have no rows in the controller table.
- **T121–T123** reached the diamond mining plan. Each timed out waiting
  for ground contact while digging headroom. The controller later
  rejected a plan while the bot was falling, which explains the final
  `unsafe_snapshot` label. The [offline example](#when-ground-contact-fools-a-shaft-descent)
  illustrates one possible landing error. The logs do not establish
  that the bot stopped on a rim in those runs.

## A different problem in Fabric

I checked the recorded setup commands for all 840 rows. The first 600 used
`spreadplayers`. The last 240 used a surface-height teleport. None of those
commands placed a block. That doesn't rule out pre-existing world changes.
The controller waited for a settling interval and ground contact. A player
can be grounded in the wrong place.

The first two campaigns retained start logs. I joined each command ID to
one start observation, checked instance and order, then measured the
horizontal distance from the requested center. All 400 observations fell
within 3.54 blocks or more than 20 blocks away. I used 5 blocks to separate
those groups. It's a retrospective check, not a game rule.

| Run | All successes / attempts | Within 5 blocks | Farther away | Far starts within 0.01 blocks of previous end |
| --- | ---: | ---: | ---: | ---: |
| 01 | 18/300 | 18/120 | 0/180 | 170/179 with a previous row |
| 02 | 81/100 | 81/90 | 0/10 | 3/10 |

**All 190 distant starts failed.** Of those, 176 were labeled `no_path`
and 14 were labeled `in_water`. The logs show where the controller thought
the player was. They can't distinguish a failed relocation from a late
observation. I would not count these as evidence against a pathfinder.

The first 100 requested starts and goals matched between the runs. Only
two start observations matched exactly at log precision. At the 34 indices
where both starts were nearby, the results were 4/34 and 33/34. A gap
remains, but different starts, worlds and code make it impossible to
attribute that gap to one change. Runs 03 and 04 lack equivalent start logs.
Their 74/100 and 69/100 are recorded outcomes only.

## A narrower repeatability check

Filter to `cohort=baseline` and group by `case_index`. Runs 06, 07 and 08
repeated the same 40 requested cases in one world. Each recorded 27 successes
and 13 failures. **The same 13 cases failed every time.** Four always
reported `no_path`. Eight always reported `stuck`. Case 18 reported
`stuck` twice and `timeout` once. Count these as 40 cases with three
observations apiece. The harness screened candidates before scoring them.

Run 05 is a warmup (26/40). Its first requested route differed, and its
pre-movement probe for case 16 began one grid cell off. Runs 09 and 10 were
diagnostic repeats (27/40 each). The final diagnostic found nine stalls
near the 0.8-block waypoint threshold. Its sample windows had all reached
the 240-sample cap, so the earliest retained point cannot establish where
those attempts started.

## Which routes made it into the test?

On May 30, 2026, the Fabric client reached the goal on **158 of 160
attempts** in four complete passes. The sampler also rejected **446
candidates** during those passes. Only two of five worlds supplied a full set
of 40 routes. This separate check used restored single-player worlds
without a model. The figures come from an archived run summary and are
outside the [May 29 CSV](attempts.csv).

Each row gives counts **per pass**. Worlds A and B each produced the
same counts on two passes. The last four columns explain the exclusions.

| World | Goals reached / routes tried | Excluded | Blocked or unreachable | Water or hazard | Invalid start | Probe error |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| A (twice) | 40/40 | 93 | 82 | 6 | 5 | 0 |
| B (twice) | 39/40 | 130 | 106 | 17 | 7 | 0 |
| C | 16/16 | 197 | 152 | 41 | 1 | 3 |
| D | 5/5 | 56 | 39 | 13 | 3 | 1 |
| E | No routes | — | — | — | — | — |

For the complete passes, `2 × (40 + 39) = 158` goals reached and
`2 × (93 + 130) = 446` candidates excluded. Both failures were the
same route in B. On route 25 the bot stalled at the waypoint threshold
on a rise of at least two blocks, 1.8 blocks from the goal.

In C, D and E the sampler exhausted 40 tries to find the next eligible
route, stopping at cases 17, 6 and 1 respectively. The summary gives no
exclusion counts for E. The 158/160 result describes repeated attempts
on screened routes in A and B. It cannot tell us how often the bot
would reach a randomly chosen destination.

## Reading the file

- `run` and `case_index` identify a row. `kind`, `outcome` and `failure_mode`
  retain the recorded labels. A success has an empty failure label.
- `requested_span` measures the requested horizontal separation in blocks.
  `final_residual` is the controller's reported remaining distance. Neither
  measures travel. `duration_seconds` is elapsed scenario time.
  `retained_samples` is the length of the controller's rolling sample buffer,
  capped at 240. The original field was misleadingly named `ticks`.
- `start_evidence` distinguishes `near` and `far` observations in runs 01–02,
  `unobserved` in 03–04 and `probe_only` in 05–10. `start_offset` is the
  observed horizontal offset in blocks. `previous_end_within_0_01` marks
  whether the observed start was within 0.01 horizontal blocks of the
  previous attempt's last player snapshot in the same run.
- `probe_matches_cell` compares a separate validation probe's start cell
  with the requested cell. `probe_found_route` is the probe's verdict.
  A probe cannot verify the later movement start. Blank fields mean
  unavailable or inapplicable.

All ten files are represented in full, including failed and questionable
attempts. The export omits positions, seeds, identifiers, raw commands
and logs. You can compare reported outcomes, but you cannot recreate the
terrain from this file.

## When ground contact fools a shaft descent

A player can stop on the rim of a step with air under the center of
their feet. The edge of the player's collision box still touches stone,
so `onGround` stays true. The same thing can happen past the far edge.

Try this [offline example](shaft-physics.js) from the repository root
with Node.js 22 or newer. Run `npm ci` once to install the dependencies.

```sh
node research/navigation/shaft-physics.js
node research/navigation/shaft-physics.js 1.21.11
node --test research/navigation/shaft-physics.test.mjs
```

The example uses `prismarine-physics` and Minecraft 1.21.4 data by default.
The player starts at rest on a stone block facing a second block one
step down. Everything else is air. Each trial holds forward for the
specified ticks, then releases it. The table shows the state at tick 80.

| Forward ticks | Where the player ends up | Ground contact | Block under center |
| --- | --- | --- | --- |
| 3–4 | On the starting rim, one block too high | Yes | Air |
| 5–6 | On the requested step | Yes | Stone |
| 7 | Beyond the step at the right height | Yes | Air |
| 8 | Falling below the step | No | Air |

The [tests](shaft-physics.test.mjs) repeat the inputs in all four compass
directions with both versions. Try `simulateShaftStep({ forwardTicks: 7,
extendLanding: true })` to put stone beyond the step. The player now has
solid footing but still occupies the wrong cell.

This synthetic example runs scripted movement without a pathfinder or
server. The tick counts depend on the starting pose and geometry. In
[Cairn's shaft skill](../../src/skills/excavate_shaft.js), the bot waits
for stable ground contact in the intended cell with safe support before
recording the descent.
