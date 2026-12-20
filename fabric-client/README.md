# Cairn Fabric client

The Fabric mod drives a single-player Minecraft client. A local Node.js
process (the brain) picks actions from snapshots of the game. The mod
applies them through the player's controls and Minecraft's interaction APIs.
The key bindings and environment variables still use the name MCBot.

- [Turn the camera](#try-the-client-from-a-fresh-checkout) to check the connection.
- [Run a survival mission](#run-a-mission-without-a-model) with the deterministic planner.
- [Try the planners offline](#try-the-planners-offline) without starting Minecraft.

## Design

```
   Node.js brain  ◀── player snapshot ──  Fabric mod inside Minecraft
                  ── next action ──────▶
```

The client sends snapshots to the brain over loopback HTTP. The brain replies
with a time-limited instruction (an intent). Local survival reflexes can still
act when the brain is idle. Outside integrated single-player, the mod releases
controls and ignores brain commands.

## Capabilities

- **Navigation** — grid A* pathfinding, kinematics-aware following, walkability classification.
- **Gathering** — log/tree harvesting with reachable-target selection.
- **Crafting & smelting** — inventory management, 2×2 and 3×3 recipes, furnace control and charcoal.
- **Block interaction** — break / place with reach/occlusion handling and tool selection.
- **Survival reflex** — eat, surface when air runs low, then look for a connected route to dry land.
- **Combat reflex** — fight or flee based on health, equipment, the selected threat and group size. See the [survival and combat field notes](field-notes.md) for controlled runs and limits.
- **Motion authority** — a single writer for movement, look, and interaction, with smoothed route following and replay-pinned baselines.
- **Descent & recovery** — mine-through descent, controlled safe-fall, fluid-breach sealing, a mining-workspace lifecycle, and canonical surface return.
- **[Underground iron mining](#returning-to-the-tunnel-after-a-tool-change)** — find a short route out of the workspace and return to the saved tunnel end after replacing a pickaxe.
- **Spatial memory** — trajectory-retrace returns, a mined-region atlas, and per-world memory that survives across commands.
- **Optional detours** — [evaluate village and iron-golem opportunities](#optional-detours-and-world-memory) while pursuing a mission.

## Pinned stack

- Minecraft `1.21.1`, Yarn `1.21.1+build.3`
- Fabric Loader `0.19.2`, Fabric API `0.116.12+1.21.1`, Fabric Loom `1.13.4`
- Gradle wrapper `8.14.3`, Java `21`

Set `JAVA_HOME` to a JDK 21 installation before invoking the wrapper.

## Try the client from a fresh checkout

Start with a camera turn in a disposable single-player world. This uses the
[local stub](brain/fabric-brain-stub.js) and needs no model, API key, or npm
install. Use Node.js 22 or newer and JDK 21. Run the examples from
`fabric-client/`. The first Gradle run downloads the game and dependencies.

**1. Start the stub** in one terminal and leave it running.

```sh
node brain/fabric-brain-stub.js
```

**2. Launch Minecraft** in a second terminal. Set a fixed instance ID so the
stub can match your command to this client. Otherwise the mod picks a new
ID at startup.

```powershell
$env:MCBOT_FABRIC_INSTANCE_ID = 'fabric-dev'
.\gradlew.bat runClient
```

On macOS or Linux, use `MCBOT_FABRIC_INSTANCE_ID=fabric-dev ./gradlew runClient`.

Control starts **on**. Before opening a world, bind **Toggle Bot (start / stop)**
under Options → Controls → Key Binds → MCBot. You can also bind the cockpit
HUD and path overlay there. Create a new flat, peaceful test world and leave
the game unpaused. The client can react to danger even when the stub is idle.

**3. Check the connection** in a third terminal with PowerShell 7. The first
request checks the stub. The second should show a player snapshot once the
client is in the world.

```powershell
$base = 'http://127.0.0.1:8765'
Invoke-RestMethod "$base/health"
$statusUrl = "$base/status?instanceId=fabric-dev"
((Invoke-WebRequest $statusUrl).Content | ConvertFrom-Json).snapshot
```

If the snapshot is empty, check the instance ID and the brain URL in the
client log. The default endpoint is `http://127.0.0.1:8765/intent`.
Keep the stub on loopback.

**4. Ask the camera to turn** in that same PowerShell session. The first
line of the request identifies the client. The second line is JSON.

```powershell
$body = "instanceId:fabric-dev`n" + '{"type":"look_sequence","steps":[{"yaw":45,"pitch":0},{"yaw":-45,"pitch":0}]}'
Invoke-RestMethod -Method Post -Uri "$base/command" -ContentType 'text/plain' -Body $body
```

Return to the game. An accepted command means the stub queued it.
The stub logs completion after it observes both angles. Check the result
with `((Invoke-WebRequest $statusUrl).Content | ConvertFrom-Json).completed`.
Use Toggle Bot to take back control. The stub keeps pending commands while
you drive manually. Close the client and stop the stub with Ctrl+C to clear them.

### Checking a navigation trial's starting position

For `navigate_to_point`, `probe_navigation`, `navigate_test` and
`nav3d_drive_test`, include `expectedStart` in the command body to check
the player's feet. The stub requires it when setup uses `tp`, `teleport`
or `spreadplayers`. Use a known landing in a disposable world. A random
spread center alone cannot establish the intended feet position.

```json
{"type":"navigate_to_point","targetX":9,"targetZ":2,"expectedStart":{"x":4.5,"y":72,"z":-3.5}}
```

After `setupSettleMs`, two fresh snapshots must show the player dry and
grounded in the requested block, within 0.25 blocks of the start and
within 0.05 blocks of each other. Check `startCheck` in `/status` for the
observed position and reason. Keep setup batches to 24 commands or fewer.
If verification times out (`startTimeoutMs`, default and maximum 10,000 ms),
the stub reports `setup_failed` without starting the trial or recording
route samples. This checks placement only. A route may still be blocked.

## Run a mission without a model

The default mission (Phase A) asks the bot to obtain an iron pickaxe and
equip all four pieces of iron armor. The [planner](brain/mission-planner.js)
also requires food above 6 out of 20 to finish.

**1. Switch brains.** Close the client and stop the stub. Run `npm ci` once
at the repository root. From `fabric-client/`, apply these settings in
**both** PowerShell terminals. Clearing the goal selects the default mission.

```powershell
$env:MCBOT_FABRIC_MISSION = '1'
$env:MCBOT_FABRIC_MISSION_GOAL = $null
$env:MCBOT_FABRIC_OPPORTUNITY_MODE = 'off'
$env:MCBOT_FABRIC_STRATEGY_MODE = 'off'
$env:MCBOT_FABRIC_DEEPSEEK_MAX_TTL_MS = '255000'
$env:MCBOT_FABRIC_BRAIN_MAX_TTL_MS = '255000'
```

For a different goal, set `MCBOT_FABRIC_MISSION_GOAL` in the brain terminal
to `iron_pickaxe` or `diamond` before launch. These require the corresponding
pickaxe and food above 6. Both use the ordinary 45-second descent allowance.

**2. Start the mission.** Run `node brain/fabric-brain-mission.js` in the
first terminal and `.\gradlew.bat runClient` in the second. Bind Toggle Bot
before entering a new disposable Survival world with normal terrain.
The brain starts choosing actions as soon as it receives snapshots.

**3. Follow progress.** Watch the brain terminal for `mission.objective.chosen`.
Look for `mission.done` to confirm success or `mission.aborted` to see the
objective and reason for stopping. An aborted command can also carry
`missionDone: true`.

The mission brain exposes `/metrics`. The earlier `/status` and camera
examples are specific to the stub. To check model use, run this in a
third PowerShell terminal.

```powershell
$metrics = Invoke-RestMethod 'http://127.0.0.1:8765/metrics'
$metrics.config.providerEnabled
$metrics.providerAttemptCount
```

Expect `False` and `0` throughout this run.

In [30 historical attempts across six builds](../research/fabric/README.md),
four runs recorded an iron pickaxe craft and none finished the full mission.
The 17 controlled workstation cases on that page test individual actions
such as opening a furnace with a full hotbar.

### Returning to the tunnel after a tool change

During iron recovery at Y=13–16, the bot looks for a new lane on the
same level. Suppose it plans to mine 12 blocks east from the tunnel end
but needs a new stone pickaxe, so it walks back to the crafting table.
Measuring 12 blocks east from the table would send it somewhere else.
The mission keeps the original destination while the client makes the trip.

1. **Leave the workspace.** If the usual mining lane is blocked, the
   [connector planner](src/main/java/com/mcbot/fabricclient/IronWorkspacePlaneBootstrapPlanner.java)
   can search once from the verified work area. It expands at most 128
   search nodes and allows up to seven steps, two turns and eight block
   breaks on the same level.
   It checks travel in both directions and protects the return trail.
   A `no_safe_connector` result leaves the bot in place.
2. **Replace the pickaxe.** The client records the tunnel end, follows
   the saved route to the table and checks that it used the same table
   and gained a stone pickaxe. Opening a crafting screen alone cannot
   authorize the return.
3. **Resume at the saved block.** The [return checks](src/main/java/com/mcbot/fabricclient/MiningWorkspaceRecoveryFrontierResumePolicy.java)
   require the expected command, world and route, plus dry footing,
   headroom and stable support at the exact tunnel end. If crafting at
   a nearby table moved the bot and it has no verified route back, it
   rejects that recovery. A successful return uses the remaining mining
   budget and cannot start a new descent.

These steps run automatically during iron mining. To see the difference
between a controlled test and a complete mission, read the
[recorded return trip](../research/fabric/README.md#returning-to-the-mine-after-replacing-a-tool).
The [offline integration test](src/test/java/com/mcbot/fabricclient/MineNearbyIronExposureIntegrationTest.java)
checks the bot at the table and again at the tunnel end before it chooses
the next lane.

### Provider-free Phase-A descent lifetime

The two caps above let the brain issue a [descent toward Y=16](brain/descent-lifetime.js)
with 15 seconds plus 12 seconds per depth step, up to 20 steps (255 seconds).
Polling and survival interruptions preserve the original deadline.
Shallower descents get less time. Raising the caps further leaves the
255-second limit in place.

Without those settings the brain defaults to 15,000 ms and the client to
500 ms. If the required time exceeds either configured cap, the brain
logs `mission.aborted` with reason `descent_lifetime_cap_insufficient`.
If the client stops sooner, check the JVM property `-Dmcbot.brainMaxTtlMs`.
A nonblank value overrides the client environment variable. Invalid or
nonpositive values fall back to 500 ms. The brain cannot see the client's
JVM settings.

### Optional detours and world memory

Choose the same `MCBOT_FABRIC_OPPORTUNITY_MODE` in **both terminals**
before launch. Keep `MCBOT_FABRIC_STRATEGY_MODE` set to `off`.

| Mode | Behavior |
| --- | --- |
| `off` (default) | Skip opportunity scanning and ranking. |
| `shadow` | Observe and rank opportunities while the mission follows its original plan. |
| `active` | Allow a detour after the route and execution checks pass. |

Both `shadow` and `active` can save [memory](brain/mission-world-memory.js)
by world, dimension and mission under `~/.mcbot/fabric-world-memory`.
To isolate a trial from earlier observations, run this in the brain
terminal before starting Node. Reuse the same directory only when you
want the next run to see the saved observations.

```powershell
$env:MCBOT_FABRIC_WORLD_MEMORY_ROOT = Join-Path ([System.IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
```

Check `opportunity.memory.session_loaded` for persistence eligibility
and `opportunity.shadow.evaluated` for the planner's assessment.

### Do-not-touch regions

The live client can protect exact blocks or inclusive cuboids with
`MCBOT_FABRIC_DO_NOT_TOUCH_REGIONS`. Set it before starting the client.
Each entry is scoped to the opaque `world-v1-...` identity in the
`world_action.identity` startup log and an exact dimension. A point uses
`<world-id>|<dimension>@<x>,<y>,<z>`. A cuboid appends
`..<x>,<y>,<z>`. Replace the placeholder with your world's ID.

```powershell
$worldId = 'world-v1-<64 lowercase hex characters from the client snapshot>'
$env:MCBOT_FABRIC_DO_NOT_TOUCH_REGIONS = @(
  "$worldId|minecraft:overworld@248,68,428",
  "$worldId|minecraft:overworld@290,16,354..292,19,356"
) -join ';'
.\gradlew.bat runClient
```

The client reads the policy once at startup. The final interaction authority checks the
current world/dimension and actual target immediately before every block break
or block use. Placement checks both the clicked reference block and the
destination. Malformed/unreadable policy state, missing live geometry, or a
stale world binding denies the action. An absent/empty policy is an explicitly
loaded policy with zero protected regions.

Development-fixture server commands use an intentionally stricter rule because
their command text is not parsed into a trustworthy affected-block footprint.
They are allowed only while this policy is readable, bound to the current live
world/dimension, and explicitly empty. Configuring even one protected point or
cuboid disables **all** fixture commands, including `/setblock`, `/fill`,
`/clone`, and `/place`. A malformed/unreadable policy or stale/missing binding
also denies the whole batch. The client checks this before enqueueing and again
on the integrated-server thread before each command executes.

## Try the planners offline

Start with a [simulated full mission](brain/mission-orchestrator.test.mjs)
using Node.js alone. From `fabric-client/`, try the crafting and equipping
sequence with a mock planner.

```sh
node --test --test-name-pattern="a perfect planner drives the sim" brain/mission-orchestrator.test.mjs
```

The [simulation](brain/mission-sim.js) models inventory changes. It skips
physical movement, terrain and interaction timing.

The Fabric client uses [voxel-pathfinding 0.4.0](https://github.com/VasilisDragon/voxel-pathfinding/releases/tag/v0.4.0).
Gradle downloads the pinned JAR, checks its SHA-256 and bundles it in the mod.
The Java 21 examples show how to [route around a low ceiling](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.4.0/examples/FindPath.java)
and [find a shore with a way out](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.4.0/examples/FindShore.java).
Cairn still reads the world, manages air, drives movement and confirms arrival.

For mining and surface returns, [TrailRepairPlanner](https://github.com/VasilisDragon/voxel-pathfinding/tree/v0.4.0#repair-a-trail-you-need-to-walk-back)
fills gaps in a recorded trail and finds a way around a blocked waypoint.
Each step must work in both directions. Mining detours require known neighboring
columns. Surface detours protect workstations. Cairn checks the route revision
before saving a detour and keeps the original deadline. Try the
[side walkway example](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.4.0/examples/RepairTrail.java)
without launching Minecraft.

The mission brain uses [opportunity-route-planner 0.1.0](https://github.com/VasilisDragon/opportunity-route-planner/releases/tag/v0.1.0)
to decide whether a detour is worth taking. By default a route must save at
least 45 seconds and 15% over the direct plan. Cairn checks actual inventory
before crediting a pickup. The [warehouse example](https://github.com/VasilisDragon/opportunity-route-planner/blob/v0.1.0/examples/warehouse.mjs)
shows the same decision outside Minecraft.

Run the full Fabric brain suite from the **repository root** on Windows
or Linux. It uses local test servers and needs no Minecraft client or
model credentials. The runner uses the same [local port checks](../docs/resource-controls.md#phase-1-local-paper-boundary)
as the root offline suite.

```sh
npm ci
npm run test:brain
```

Run the individual examples below from `fabric-client/`. The Java tests
need the Gradle dependencies available locally or a connection to fetch them.

* **3D navigation.** [Two recorded pickups](src/test/java/com/mcbot/fabricclient/Nav3DCollectCorpusTest.java)
  ask whether a player can reach a dropped item by walking, stepping or dropping.
  One route ends below the player's starting height. The other has no reachable
  pickup cell. Follow the search from [world observations](src/main/java/com/mcbot/fabricclient/WorldVoxelPerception.java)
  to [A*](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.4.0/src/main/java/io/github/vasilisdragon/voxel/VoxelAStar.java). The path
  overlay draws the route at one height, so use the recorded
  coordinates to inspect vertical changes.
* **Camera, movement and interaction.** The controllers decide where to look,
  how to move, and which action to apply this tick. The [interaction controller](src/main/java/com/mcbot/fabricclient/FabricInteractionController.java)
  tracks whether the client actually applied a requested action. A held
  mining gesture can span many ticks without issuing two updates in one tick.
* **World memory.** [The memory tests](brain/mission-world-memory.test.mjs)
  show how to remember a container after restart, reject stale contents and
  distinguish nearby resources from inventory. These use Node alone.

```powershell
.\gradlew.bat test --tests '*Nav3DCollectCorpusTest' --tests '*FabricGazeControllerTest' --tests '*FabricLocomotionControllerTest' --tests '*FabricInteractionControllerTest'
node --test brain/mission-world-memory.test.mjs brain/opportunity-ledger.test.mjs
node --test brain/opportunity-route-planner.test.mjs brain/opportunity-shadow-coordinator.test.mjs
```

## Build and test

From `fabric-client/`, run the JUnit tests or build the mod in `build/libs/`.

```powershell
.\gradlew.bat test
.\gradlew.bat build
```

On macOS or Linux use `./gradlew` in place of `.\gradlew.bat`.

## Entrypoint

[McbotFabricClient](src/main/java/com/mcbot/fabricclient/McbotFabricClient.java)
runs the tick loop. The [mission brain](brain/mission-brain.js) connects
player snapshots to the [objective planner](brain/mission-orchestrator.js).
