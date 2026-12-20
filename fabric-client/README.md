# MCBot Fabric Client

A Fabric **client** mod that lets an external Node "brain" drive a real
single-player Minecraft client to play autonomously — navigate, gather, craft,
smelt, and survive — through the vanilla input and interaction APIs. It is the
client-embodied counterpart to the headless mineflayer agent: the same planning
discipline, running inside the real game client.

It began as a bounded walking-forward spike
(`brain -> intent -> client input -> safe stop`) and has grown into the
capability set below.

## Design

```
   Node brain  ──(local HTTP, 127.0.0.1)──▶  Fabric mod  ──▶  Minecraft client
    (planning)        intent / snapshot        (this dir)       (vanilla play)
```

The mod runs inside the client and never opens its own server connection or
speaks the Minecraft protocol. It acts only through the client's
`interactionManager` (break / place / use / inventory) and the player's input
state, so it inherits vanilla reach, attack cooldowns, and turn-rate limits by
construction. Each intent carries an expiry; a stale or missing intent decays to
a safe stop. The mod releases inputs and refuses brain intent when not in
integrated singleplayer.

## Capabilities (implemented, JUnit-tested)

- **Navigation** — grid A* pathfinding, kinematics-aware following, walkability classification.
- **Gathering** — log/tree harvesting with reachable-target selection.
- **Crafting & smelting** — 2×2 and 3×3 recipes, furnace control, charcoal. See [17 workstation cases and 30 fresh-world attempts](../research/fabric/README.md).
- **Block interaction** — break / place with reach/occlusion handling and tool selection.
- **Survival reflex** — eat, surface when air runs low, then look for a connected route to dry land.
- **Combat reflex** — fight or flee based on health, equipment, the selected threat and group size. See the [survival and combat field notes](field-notes.md) for controlled runs and limits.
- **Motion authority** — a single writer for movement, look, and interaction, with smoothed route following and replay-pinned baselines.
- **Descent & recovery** — mine-through descent, controlled safe-fall, fluid-breach sealing, a mining-workspace lifecycle, and canonical surface return.
- **Spatial memory** — trajectory-retrace returns, a mined-region atlas, and per-world memory that survives across commands.
- **Opportunity layer** — bounded village and iron-golem detours that resume the interrupted objective.
- **Inventory management, look control, staircase descent.**

## Pinned stack

- Minecraft `1.21.1`, Yarn `1.21.1+build.3`
- Fabric Loader `0.19.2`, Fabric API `0.116.12+1.21.1`, Fabric Loom `1.13.4`
- Gradle wrapper `8.14.3`, Java `21`

Set `JAVA_HOME` to a JDK 21 installation before invoking the wrapper. The
repository deliberately does not track a machine-specific `org.gradle.java.home`.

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

Return to the game. The stub logs completion after it observes both angles.
An accepted command alone only means the stub queued it. Check the result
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

### Provider-free Phase-A descent lifetime

The provider-free mission entrypoint is `brain/fabric-brain-mission.js`.
For a full Phase-A mission, normal descent toward Y=16 declares its bounded
execution allowance when the command is issued: 15 seconds plus 12 seconds
per depth step, with at most 20 steps (255 seconds). Polling and combat/survival
interruptions do not renew that deadline. A completion must identify the held
command before its remaining allowance can be retired.

This is an explicit configuration, not a change to the defaults. Set both
existing transport caps in the environment inherited by the brain and client:

```powershell
$env:MCBOT_FABRIC_MISSION = '1'
$env:MCBOT_FABRIC_OPPORTUNITY_MODE = 'off'
$env:MCBOT_FABRIC_STRATEGY_MODE = 'off'
$env:MCBOT_FABRIC_DEEPSEEK_MAX_TTL_MS = '255000'
$env:MCBOT_FABRIC_BRAIN_MAX_TTL_MS = '255000'
```

To try the autonomous mission, first close the client and stop the stub.
Run `npm ci` at the repository root once for the mission brain's dependencies.
From `fabric-client/`, apply the settings above in **both** terminals. Start
`node brain/fabric-brain-mission.js` in the first and relaunch the client as
in step 2 in the second. This brain starts making its own decisions as soon
as it receives snapshots. Use a disposable world. The camera command and
`/status` example above are specific to the stub.

The brain's default maximum is 15,000 ms and the client's is 500 ms. A full-depth
descent cannot fit those defaults: the mission stops with
`mission:descent_lifetime_cap_insufficient` instead of silently raising either
cap. A shallower descent uses its smaller calculated allowance. Higher caps do
not increase the 255-second limit; non-Phase-A goals and other mission actions
retain their existing lifetime rules.

Check the **client JVM**, not just the shell environment: a nonblank
`-Dmcbot.brainMaxTtlMs` property takes precedence over
`MCBOT_FABRIC_BRAIN_MAX_TTL_MS`. Leave that override absent, or set it to the
same intended cap. A malformed or nonpositive property falls back to 500 ms,
not to the environment value; a blank property permits the environment lookup.
The brain cannot inspect the other process's JVM properties. A mismatched
override can therefore shorten the received command despite aligned brain
environment settings; the client's existing TTL clamp remains authoritative.

Configuration alone is not qualification. The policy changes no reach,
excavation, survival, route or retry authorization. It does not complete the
Phase-A gate or establish dragon readiness; `northStarEligible=false`.

### Do-not-touch regions

The live client can protect exact blocks or inclusive cuboids with
`MCBOT_FABRIC_DO_NOT_TOUCH_REGIONS`. Set it before starting the client.
Each entry is scoped to the opaque `world-v1-...` identity in the
`world_action.identity` startup log and an exact dimension. A point uses
`<world-id>|<dimension>@<x>,<y>,<z>`; a cuboid appends
`..<x>,<y>,<z>`. Replace the placeholder with your world's ID.

```powershell
$worldId = 'world-v1-<64 lowercase hex characters from the client snapshot>'
$env:MCBOT_FABRIC_DO_NOT_TOUCH_REGIONS = @(
  "$worldId|minecraft:overworld@248,68,428",
  "$worldId|minecraft:overworld@290,16,354..292,19,356"
) -join ';'
.\gradlew.bat runClient
```

The policy is parsed once at startup and held as an immutable snapshot; no
file I/O occurs on the render tick. The final interaction authority checks the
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

The Fabric client uses [voxel-pathfinding 0.3.0](https://github.com/VasilisDragon/voxel-pathfinding/releases/tag/v0.3.0).
Gradle downloads the pinned JAR, checks its SHA-256 and bundles it in the mod.
The Java 21 examples show how to [route around a low ceiling](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.3.0/examples/FindPath.java)
and [find a shore with a way out](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.3.0/examples/FindShore.java).
Cairn still reads the world, manages air, drives movement and confirms arrival.

The mission brain uses [opportunity-route-planner 0.1.0](https://github.com/VasilisDragon/opportunity-route-planner/releases/tag/v0.1.0)
to decide whether a detour is worth taking. By default a route must save at
least 45 seconds and 15% over the direct plan. Cairn checks actual inventory
before crediting a pickup. The [warehouse example](https://github.com/VasilisDragon/opportunity-route-planner/blob/v0.1.0/examples/warehouse.mjs)
shows the same decision outside Minecraft.

Run `npm ci` at the repository root once for the route tests. The lockfile
pins the release archive and its integrity hash.

Run these from `fabric-client/` without starting the client. The Java tests
need the Gradle dependencies available locally or a connection to fetch them.

* **3D navigation.** [Two recorded pickups](src/test/java/com/mcbot/fabricclient/Nav3DCollectCorpusTest.java)
  ask whether a player can reach a dropped item by walking, stepping or dropping.
  One route ends below the player's starting height. The other has no reachable
  pickup cell. Follow the search from [world observations](src/main/java/com/mcbot/fabricclient/WorldVoxelPerception.java)
  to [A*](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.3.0/src/main/java/io/github/vasilisdragon/voxel/VoxelAStar.java). The path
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

`McbotFabricClient` owns the tick loop and wires the components together; it is
a large class being progressively decomposed into the surrounding planners and
controllers (the capabilities above are the separated, individually-tested
pieces).
