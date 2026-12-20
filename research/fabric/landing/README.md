# Did the bot land before mining resumed?

A mining command still had 25 seconds left when the bot stopped. A creeper
had interrupted it. The bot jumped, the experiment removed the creeper,
and control returned while the bot was still in the air. The original
command checked its footing and failed with
`productive_band_recovery_not_grounded`.

These are three **selected, recorded Fabric trials** in a prepared stone
lane. Each used the original mining behavior. The way the experiment
observed it changed. Keep these trials separate from the
[fresh worlds and lane controls](../README.md).

| Trial | What the client saw | What the trial established |
| --- | --- | --- |
| A · original | The bot had cleared two blocks. At threat removal it had risen 0.70 blocks. The command failed 154 ms after jump input took effect. | Reproduced the failure with 25,223 ms left. No raw iron gained. |
| B · v3 | The bot rose 0.42 blocks. The same rejection appeared in the log. | The inventory check failed. The run could not qualify even though the symptom recurred. |
| C · v3 with server accounting | The bot rose 0.42 blocks and the command resumed on the ground. | The required rejection never appeared. A reader stopped the trial before the final server measurement. The proposed fix was never run in this comparison. |

## Read the movement evidence

In [observations.json](observations.json), zero is the instant the client
applied the jump. Times ending in `Ms` are offsets in milliseconds.
`spawnMs` and `removalMs` mark the observer's decision to issue each
change. `riseAtRemoval` is the change in the bottom of the player's
bounding box from launch to that removal check, rounded to 0.01 blocks.
The last client inventory sample has its own clock offset, `client.atMs`.
Null means unavailable. B has a logged rejection without a precise
rejection time in the export.

### Repeat the v3 measurement

1. Wait for mining to begin under its own command. Record the original
   expiry and introduce a single controlled threat. Keep the same player,
   world, command and recovery attempt throughout.
2. Match the first grounded jump applied by combat control to the physical
   jump input on the same client tick. A requested jump alone is insufficient.
3. On a later tick, observe airborne motion above the launch cell, clear
   dry body space and safe support. Check again before removing the threat.
   B and C each recorded motion one tick after the jump, 68 and 88 ms later.
   A predates this tick pairing.
4. Record the handoff separately. Did ordinary mining resume grounded, or
   did the same unexpired command reject the return? A later grounded
   inventory sample cannot answer that question.

In C all 29 setup changes and both threat changes had receipts. One
reader saw the spawn and removal receipts after 341 and 456 ms respectively
(`spawnReceiptMs - spawnMs` and `removalReceiptMs - removalMs`). The
independent reader reported `landing_mutation_receipt_late` against a
one-second limit. The records do not isolate the cause of that disagreement.

## Where did the 25th cobblestone go?

The lane started with 24 cobblestone and undamaged stone pickaxes.
In B the original check expected 25 carried after one break. It saw 24
and one point of tool damage. Inspection of the saved world **after
shutdown** found 24 carried, one on the ground and one stone mined.
That explains how the count could balance. It cannot establish where
the drop was at the earlier check.

For this lane, each verified stone break produces one cobblestone and
costs one durability point. Count successful stone-to-air changes at
distinct cells under the mining command, excluding repeated swings.
Read carried stacks, tool wear and dropped stacks on **one server tick**.
Scan the loaded area completely, count each drop once and sum stack sizes
so merged drops count correctly. Check that unrelated inventory stayed
unchanged and the cursor and crafting grid are empty.

```text
carried + dropped = 24 + stone mined
total pickaxe damage = stone mined
```

C has a complete initial server reading. Its client later showed 25
carried, but `terminalServer` is missing. Leave the balance unresolved.
The original decisions in `disposition` come from the trial reviews.
The reduced observations let you check the arithmetic and timing without
repeating those reviews or running Minecraft.

```sh
node --test research/fabric/landing/landing.test.mjs
```

## Separate control for iron armor

This **planned setup has no live result here**. It supplies exactly 27
iron ore blocks, enough for the four armor pieces (24 ingots) and one
iron pickaxe (3). It tests acquisition, smelting, crafting and equipping
after exploration has already been solved.

Use the player's starting feet as the origin of a 9 × 6 × 9 stone volume
(`x,z = -4..4`, `y = -2..3`). Clear `x,z = -2..2` at heights 0 and 1.
Place the crafting table one block west and the furnace one block east
at feet height. The table gives the offsets of the ore blocks.

| x | z | y | Blocks |
| --- | --- | --- | ---: |
| −2 through 2 | −3 and 3 | 0 and 1 | 20 |
| −3 | −2 and 2 | 0 and 1 | 4 |
| 3 | −2 | 0 and 1 | 2 |
| 3 | 2 | 0 | 1 |

The 26 setup commands fix daytime and weather, disable natural mob
spawning and allow drops. Start facing south with full health, at least
18 food, four stone pickaxes, a stone sword, 24 cobblestone, eight sticks,
20 oak logs, eight charcoal and 16 cooked beef. Verify all 486 cells,
safe dry footing and both workstations' visibility, reach and permission
before starting.

Check all four equipped pieces, exactly one iron pickaxe, no loose raw
iron or ingots and food above six in the same observation. Reconcile the
27 iron across mining, furnace contents, drops and crafted items. Record
the mission's terminal outcome separately. Equipment alone cannot establish
mission completion.
