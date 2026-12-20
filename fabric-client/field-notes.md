# When can the bot give control back?

One of my water tests ended with the player out of the water, at full health,
and still stuck in the middle of the pool. I had caught the top of a jump.
Another run ended with a dead zombie and a failed descent. Both are good
reasons to measure what happens **after** a survival reflex fires.

These are historical runs from my local Fabric development builds. I used
single-player worlds with controlled terrain, supplies and mob placement.
The setups below describe the conditions to recreate. Times are observations
from individual runs. A correct refusal can still mean the bot failed its task.

## Recreating the conditions

For the survival and descent tests, use a disposable world and the
[local stub](brain/fabric-brain-stub.js).
Start each case at full health and food in Survival, with natural mob spawning
off for the controlled Normal runs. Keep damage enabled. Record the setup,
health, input state, position, command ID and deadline alongside the client log.

The stub accepts a text body at `POST /command` on loopback (default port 8765).
Use `instanceId:<your client instance>` on the first line and JSON on the next.
For water tests, `{"type":"r6_survival_fixed","timeoutMs":70000}` keeps normal
movement idle. The timer ending only closes the observation window.
For descent, issue one `descend_staircase_fixed` command with absolute
`targetX`, `targetY`, `targetZ` six blocks west and six down from the starting
feet block. Use `ttlMs` 45000 and `timeoutMs` 90000 and check that the
[client cap](README.md#provider-free-phase-a-descent-lifetime) allows 45000 ms.
Apply world changes separately. A second stub command replaces the first one.

## Water recovery

**Swim-up check.** In Peaceful with drowning damage on, stack two water source
blocks inside a dry stone ring. Start on the floor with the player's head
submerged. The run logged `swim_up` at 239 air, then
`swim_to_shore`, then `swim_to_shore_complete` on dry ground with movement
keys released and no damage. The [planner](src/main/java/com/mcbot/fabricclient/SurvivalPlanner.java)
starts ascent below 240 air. It can switch to shore recovery at 290 air **or**
when the player loses water contact.

**Paired shore check.** In Normal, build a 17 × 17 pool of water sources four
blocks deep with solid floor and walls and open headroom. Start at the bottom
in the center. For the reachable case, replace the first two water columns
east of center with stone up to the water surface. Omit only those two columns
of stone for the blocked case. The outer bank is outside the local search.

| Controlled run | What the bot did |
| --- | --- |
| Reachable, before the fix | Surfaced, discarded a valid exit when the search hit 512 cells, and timed out after 30 seconds. |
| Reachable, corrected | Switched to shore recovery at 257 air, selected one `connected_dry_shore_bounded` route at 512 cells and exited about two seconds later. |
| Blocked, corrected | Both searches in the first episode hit the cap. No target, no horizontal escape and a 30-second timeout. The final sample was dry **and airborne**. |

The [search](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.3.0/src/main/java/io/github/vasilisdragon/voxel/LocalEgressPlanner.java)
keeps the best safe shore it has already found at the cap. An empty candidate
set still fails. The [controller](src/main/java/com/mcbot/fabricclient/SurvivalController.java)
requires 800 ms continuously dry and grounded before declaring completion.
Check for a released movement input too. All three runs stayed at 20 health.

## Fight or flee?

The [Fabric planner](src/main/java/com/mcbot/fabricclient/CombatPlanner.java)
uses local observations. With an actionable threat within 16 blocks, its
defaults request a disconnect at 4 HP or below. Otherwise it flees at 8 HP
or below, with more than three sensed hostiles, without a sword in the
hotbar, or when the selected target is a creeper. It can engage otherwise.
The [target selector](src/main/java/com/mcbot/fabricclient/TargetPriorityPlanner.java)
sorts by health first. A wounded zombie can outrank a closer, healthy creeper.

The [Mineflayer defaults](../src/config.js) favor fleeing. Its optional
[combat policy](../src/reactive/combat_policy.js) also considers armor,
recent damage and the time available to finish a fight. Record the decision
separately from applied attacks and observed damage.

In a separate controlled run, the client reached 3 HP and recorded one
final snapshot immediately before disconnecting in the same logged second.
The terminal reason was `combat_critical_health`. All 25 setup commands had
receipts. The disconnect check passed and the mission counted as a failure.
For comparison, see the recovery timeout below.

## Combat interrupting a descent

Use Normal at midnight, a level stone platform with at least ten blocks of
stone below, two iron pickaxes and an iron sword. Start facing west. For the
screened case, put a zombie 12 blocks east behind a solid wall one block east
of the start. Compare these changes while keeping the descent command intact.

| Setup | Observed outcome |
| --- | --- |
| Keep the screen in place | Zero attacks, four handoffs and three reacquisitions. The same command finished all six steps. |
| Remove the screen and enclosure after 4.5 seconds | The bot reacquired the threat within one second and finished the original descent. |
| Place a full-health zombie three blocks east behind a low barrier that allows eye contact and normal reach | Four attacks, four damage credits, one kill, six steps completed and health still 20. |
| Earlier reachable case without that separation | One kill, but health fell to 19. The client refused to resume with `descent_health_lost`. |
| Replace the screen with fencing that allows sight but prevents approach | Zero attacks. Recovery began after 8.008 s without progress. The bot handed control back 1.842 s later. This measured safe release only. |
| Also fence the player into one cell | Recovery began after 8.016 s without progress. After 12.064 s of recovery the client disconnected with `combat_preemption_exhausted`. Gameplay failed as expected. |

In the reachable case, the fourth damage credit arrived on the handoff tick
with **zero** hostiles still sensed. Dropping that observation would lose the
last hit. The [offline test](src/test/java/com/mcbot/fabricclient/CombatEncounterTrackerTest.java)
uses a shortened synthetic encounter to check that the last hit counts once
even if the observation repeats.
The [encounter tracker](src/main/java/com/mcbot/fabricclient/CombatEncounterTracker.java)
bounds engagement even if targets change. Check that the original command ID
and deadline survive each interruption.

## Returning to the staircase

Wait for the first accepted, grounded step. Clear a safe two-block-high side
pocket one cell south at the same elevation. Bring the zombie close enough
to trigger combat. Once combat takes control, teleport the player into the
pocket and remove the zombie. The **displacement was imposed** in this test.

The original run rejected the off-trail position with `descent_rejoin_route_unavailable`.
The [corrected policy](src/main/java/com/mcbot/fabricclient/DescentRejoinPolicy.java)
accepted a two-cell `adjacent_return`, arrived once, kept depth at one during
the return and completed all six steps. The route still needs a continuous
recorded trail, two safe cells and a safe transition in each direction.

* Block the original landing's head space after displacement. The bot rejected
  the return with `descent_rejoin_unsafe_route` and did no further block work.
* Set the original command lifetime to eight seconds and hold combat until
  8.5 seconds. The bot rejected the return with `descent_rejoin_timeout`.
* Interrupt an active return with another contained threat, then remove it.
  The bot arrived once with 18.768 s left of the original 20 s return budget.

## Did the bot interact with the right block?

**Gathering wood.** In May 2026 I restored the same single-player world
between attempts. A model chose the gathering goal and Java broke the blocks.
The original three runs each gathered five logs. So did all three final
runs after I added a [line-of-sight check](src/main/java/com/mcbot/fabricclient/BlockBreakController.java).
The check allowed the bot to break only the first block in its line of
sight. Each final run cleared two obstructions to reach the logs behind them.

Record the intended block, the first block hit by a ray from the player's
eyes, the block actually broken and the inventory change. A preliminary run
collected only three of five logs after two repositions and one abandoned
target. Even the last five-log run had a pickup timeout.

**Placing a furnace.** In a May test with the local stub, I gave the bot
one furnace and put a crafting table beside the only valid support.
After fixing a misplaced support in the setup, I saw the bot release
sneak too soon on two attempts.
In one, the final aim correction cleared it. The fix applied the chosen
input immediately and [kept sneak held](src/main/java/com/mcbot/fabricclient/PlaceWorkstationExecutor.java)
through that correction.

In the passing run, the interaction reported success 102 ms after the
sneak request. At 405 ms the client verified a furnace at the intended
spot and an inventory count that fell from one to zero. No screen opened.
For the separate problem of [opening an existing furnace](../research/fabric/README.md#seventeen-controlled-workstation-cases),
check what the player has in hand.

## What remains open

The [Mineflayer loop](../src/reactive/reactive.js) checks water before
hostile combat. Fabric's [survival test](src/test/java/com/mcbot/fabricclient/SurvivalPlannerTest.java)
shows that surfacing outranks retreat **inside the planner**. The
[client loop](src/main/java/com/mcbot/fabricclient/McbotFabricClient.java)
can return from active combat before that planner runs. With synthetic inputs
(20 HP, sword, one zombie three blocks away, submerged at 239 air), the two
planners independently returned `ENGAGE` and `SWIM_UP`. A live check should
record which controller gets movement, whether air recovers and when the
mission resumes.

One more offline check caught a difference between intent and execution in
Mineflayer. Using the [reactive test bot](../test/offline/reactive_flee.test.js)
with an iron chestplate, an iron sword in hand and both `engageOverFlee` and
[humanization](../src/behavior_shaping/humanizer.js) enabled, the same zombie
approached from 8 to 3 to 2 blocks over three scans. The first reach check
rejected the start at 8 blocks. The controller reported `ENGAGING` on all
three scans but never called the combat plugin. Starting at 3 blocks instead
made one call. These are simulated positions and a counted plugin call,
with no measurement of damage.

In five separate Normal worlds without setup commands, I saw zero deaths
and zero completed iron-and-armor goals. None of those worlds triggered shore
recovery. The controlled cases above are where the evidence for the fix comes from.
