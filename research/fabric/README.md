# The bot made an iron pickaxe. Why did it go back to mining?

In F45 attempt 5 and F47 attempt 5, the bot reached the armor phase,
went back to mining and exhausted its iron search. Looking only at the
final objective would hide how far it got. Looking only at the pickaxe
would hide that it still failed the mission.

## Thirty fresh worlds

[campaigns.csv](campaigns.csv) contains five counted attempts from each
of six September 2026 Fabric development builds. The bot had to craft
an iron pickaxe and a full set of iron armor, then equip the armor.
The final checks also required positive health and a food level above 6.
Each attempt used a different freshly generated world, Normal difficulty
and Survival mode with a one-hour limit. The client recorded zero model
calls, target hints or setup commands in these attempts.

| Cohort | Change under study | Finished gathering wood | Chose iron mining | Crafted iron pickaxe | Finished mission |
| --- | --- | ---: | ---: | ---: | ---: |
| F42 | Interruptions during encounters | 5 | 1 | 0 | 0 |
| F43 | Freeing a hand for crafting | 4 | 1 | 1 | 0 |
| F44 | Rejoining a descent | 4 | 1 | 0 | 0 |
| F45 | Freeing a hand for the furnace | 3 | 2 | 2 | 0 |
| F46 | Finding a way back to shore | 4 | 1 | 0 | 0 |
| F47 | Returning from an adjacent cell | 5 | 2 | 1 | 0 |

Count each row once per milestone. A positive `wood_completions` or
`iron_selections` credits the corresponding milestone. F43 attempt 1
selected iron mining twice. A selection says nothing about ore yield.
`crafted_iron_pickaxe` records a craft event, which does not guarantee
the tool was still in inventory at the end.

Twelve attempts stopped during descent. Ten exhausted descent recovery
and two exhausted the allowance for combat interruptions. Five stopped
after exhausting iron search. Compare `highest_phase` with
`last_objective` and `failure` to distinguish those paths.

- The key is `cohort` plus `attempt`. Durations are elapsed seconds.
  The event flags `crafted_iron_pickaxe`, `mission_done` and
  `death_observed` use 1 for true and 0 for false.
- All 30 were recorded gameplay failures. No deaths were observed.
  The runs remain `north_star_uncertified` because an independent server
  audit could not verify the absence of deaths or interventions.
- These are the final complete cohorts for each change. They exclude
  pre-world startup problems, an earlier five-world crafting build
  superseded after a verification fix, and an incomplete descent campaign
  that included a critical-health failure. Both code and worlds varied.
  These rows cannot isolate a change's effect or estimate the current
  client's success rate.

## Seventeen controlled workstation cases

The bot sometimes had all the ingredients but couldn't open the table or
furnace because it needed an empty hand. [workstations.csv](workstations.csv)
compares four baseline timeouts with thirteen selected controls after
the [crafting](../../docs/fabric-mission-continuity.md) and
[furnace](../../docs/fabric-phase-a-recovery.md) changes. Each task had
its own before and after builds. These restored, scripted worlds are
separate from the fresh worlds above.

Ten tasks finished. The other three correctly refused an inventory change
when storage was full or every source was protected. The positive cases
recorded nine verified swaps. A refusal still means the task failed.
`applied_openings` counts furnace openings. `stall_ms` measures the
baseline wait. Blanks mean unavailable. The furnaces had a longer
observation window so the original 90-second timeout could expire.

### Recreate the conditions

Start in Normal Survival at full health and food, with natural spawns
off, a clear stone platform, the workstation one block east and main
storage empty unless specified. The hotbars below list slots 0 through 8.
Check inventory before and after each swap and count completions separately.

**Crafting.** Start with a stone pickaxe, 5 cobblestone, 4 sticks, 8 oak
planks, a wooden pickaxe, an iron sword, 16 cooked beef, 64 dirt and a
furnace. The later platform was raised to avoid incidental grass drops.

- `stone` crafts a second stone pickaxe. The later case continues through
  a stone sword and table retrieval. For `iron`, replace the planks with
  three ingots and craft an iron pickaxe.
- `empty` clears slot 7. `full` adds 1,728 cobblestone, occupying all 27 storage slots.
  Both request the second stone pickaxe.
- `continuity` replaces the dirt with one coal. Craft the pickaxe, sticks
  and stone sword, then retrieve the table. The two swaps belong to two
  distinct 3×3 commands with a 2×2 recipe between them.

**Furnace.** Start with a stone pickaxe, 32 cobblestone, 3 raw iron,
1 coal, a wooden pickaxe, an iron sword, 16 cooked beef, 64 dirt and a
crafting table. Check for three iron ingots or one charcoal.

- `iron` uses the starting inventory. `charcoal` substitutes one oak log
  for the raw iron. `empty` moves coal to main storage. `full` tops off
  the cobblestone stack and fills all storage slots with cobblestone.
- `protected` moves the raw iron and coal into storage and replaces them
  with a water bucket and shield. Expect no swap and no opening.
- `wait_output` starts from `empty`. Once cooking begins and the screen
  closes, fill slots 2 and 3 with a stick and coal. The first swap happens
  on reopening. `reopen` starts from `iron` and adds just the stick to
  slot 2. Another empty slot allows reopening without a second swap.
- `combat` introduces a zombie during the same wait. Check whether the
  original smelting command resumes without another swap.

These are selected observations, including reruns after a crafting setup
expired and a furnace observer missed a transition. They describe the
conditions for comparable tests. The original worlds and raw logs are omitted.
