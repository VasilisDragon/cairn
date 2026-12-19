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
blocks above** that landing. The shaft search couldn't find a safe entrance. The next
setup found the leftover block, zero walkable neighbors and no route to
the resource. It stopped before planning. I excluded both attempts from
shaft diagnosis. None of these Mineflayer runs appear in the Fabric CSV.

The optional `--setup-teleport` in the [advisor runner](../../scripts/advisor-live-plan.js)
and [iron verifier](../../scripts/iron-tier-verify-live.js) can still place
a grass block. In later experiments I removed that step and checked
neighboring terrain at the same height and one block up or down.
When testing natural terrain, check what the runner changes after preflight.
Record the settled position, supporting block, adjacent exits and a reachable
target before counting an attempt. Reset setup changes between runs.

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

In a separate May 30 check, two worlds completed two passes each, with
158 successes across 160 attempts. Three other worlds produced only 16, 5
and 0 cases before sampling failed. A result on completed worlds alone
hides how hard it was to generate the tasks. Those runs are outside the CSV.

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
