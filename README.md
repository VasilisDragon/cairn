# Cairn

**What happens if a Minecraft bot starts drowning while its AI is still thinking?**

Cairn can interrupt a mining job and swim for air before the model answers.
The model proposes a plan. Code checks it against the world, runs one skill
at a time and handles threats on every game tick.

Cairn has two ways to play Minecraft Java Edition. **Mineflayer** connects
a bot to a private server without opening the game window. The experimental
**Fabric client** controls a player in a single-player world. You can also
explore decisions and reuse the planners without starting Minecraft.

| I want to… | Start here |
| --- | --- |
| Try something with just Node.js | [Replay a scoring mistake](#quick-start) |
| Understand how the bot decides | [Follow a plan through the three loops](#architecture) |
| Use part of Cairn in my own project | [Choose a standalone library](#standalone-libraries) |
| Watch the game client move | [Turn the camera with the Fabric demo](fabric-client/README.md#try-the-client-from-a-fresh-checkout) |
| Run the headless bot | [Connect Mineflayer to a private server](#connect-mineflayer) |
| Study a failure or compare approaches | [Explore recorded runs and experiments](#research-notes-and-run-data) |
| Cite Cairn or check what's in the preview | [Citation details](#citing-cairn) and [release notes](CHANGELOG.md) |

## Quick start

One test gave the bot eight Eyes of Ender. Its notes mentioned the same
eight. The original scoring code counted **sixteen** and approved a plan
to enter the End. The check was supposed to require twelve.

Try both scoring rules with **Git and Node.js 22 or newer**. The replay
reads local files. You can skip package installation, API keys and Minecraft.

```sh
git clone https://github.com/VasilisDragon/cairn.git
cd cairn
node research/strategy/replay.js
```

Find `premature_end_entry` under **Synthetic controls**. It changes from
`1.000 pass` to `0.667 fail`. The six saved model replies above it keep
their original results. The [replay notes](research/strategy/README.md#six-case-strategy-replay)
show why this distinction matters when you evaluate an agent.

## Architecture

In the Mineflayer bot, a goal such as *make an iron pickaxe* goes through
three loops. Only the advisor calls a language model.

```mermaid
flowchart TD
    World["Minecraft via Mineflayer"] -->|On demand| Advisor["Advisor"]
    World -->|Every physics tick| Survival["Survival controller"]
    Advisor -->|Proposed skills| Check["Schema and world checks"]
    Check -->|Valid plan| Executor["Skill executor"]
    Survival -->|Can interrupt| Executor
    Executor -->|Actions| World
    Survival -->|Emergency actions| World
    classDef reflex fill:#d9f4ea,stroke:#26765c,color:#153e32
    class Survival reflex
```

1. The [advisor](src/advisor/planner.js) proposes JSON skill calls. The
   [schema](src/skills/schema.js) checks names and parameters. A separate
   [activation check](src/advisor/plan_guard.js) uses a fresh snapshot
   before the executor accepts the plan.
2. The [executor](src/executor/queue.js) runs the queue. A failed action
   can trigger a new plan with the failure and updated world state.
3. The [survival controller](src/reactive/reactive.js) can take control
   of movement, escape water, flee, eat or disconnect. Interrupted work
   can resume once conditions settle. [What survives an interruption?](research/state-machines.md)
   follows one pickup across a pause.

The [Fabric client](fabric-client/README.md) has its own mission planner
and Java controllers. You can [run its early-game mission without a model](fabric-client/README.md#run-a-mission-without-a-model).

## Standalone libraries

Each library has its own release, example and tests. Pick the decision
you want your agent to make.

| Decision | Library | Try it |
| --- | --- | --- |
| Which ingredients should I spend? | [minecraft-material-planner](https://github.com/VasilisDragon/minecraft-material-planner) · Node.js 22+ | [Make sticks from oak and save the warped planks for a fence](https://github.com/VasilisDragon/minecraft-material-planner/tree/v0.1.0#try-it) |
| Is a detour worth the extra travel? | [opportunity-route-planner](https://github.com/VasilisDragon/opportunity-route-planner) · Node.js 22+ | [Compare a pickup with the original route](https://github.com/VasilisDragon/opportunity-route-planner/tree/v0.1.0#try-it) |
| Can I get to shore and find my way back? | [voxel-pathfinding](https://github.com/VasilisDragon/voxel-pathfinding) · Java 21 | [Find a shore with a way out](https://github.com/VasilisDragon/voxel-pathfinding/tree/v0.4.0#find-a-shore-with-a-way-out) or [repair a blocked trail](https://github.com/VasilisDragon/voxel-pathfinding/tree/v0.4.0#repair-a-trail-you-need-to-walk-back) |

**Watch the units when moving between planning and execution.** For 12 oak
planks from logs, ask `expandCraftingPlan` for **12 output items**. The
Mineflayer `craft` skill takes **3 recipe runs**, each producing four planks.

## Status

The two clients have different goals and starting conditions.

| Experiment | What counted | What happened |
| --- | --- | --- |
| [Mineflayer on Paper 1.21.x](reports/overnight-phase2/iron-tier-reliability.md) | Verify an iron pickaxe in controlled fixtures | Three consecutive forest successes, one jungle success and one hilly success after correcting a failed setup. |
| [Fabric in 30 fresh worlds](research/fabric/README.md) | Craft an iron pickaxe, equip full iron armor and finish with positive health and food above six | Four attempts reached the pickaxe. None finished the full mission. No deaths were observed. |

These are historical results. The Fabric trials span six development builds
and different worlds. They cannot establish today's success rate. The
[full Fabric qualification criteria](docs/fabric-phase-a-recovery.md#supporting-evidence-and-limits)
remain open. Read the [mission continuity notes](docs/fabric-mission-continuity.md)
for the earlier changes and the [descent guide](fabric-client/README.md#provider-free-phase-a-descent-lifetime)
for the current settings.

## Setup

### Run the offline tests

On **Windows or Linux**, install the locked dependencies and run the
Mineflayer tests from the repository root. You can leave Minecraft closed
and skip model credentials.

```sh
npm ci
npm run test:unit
```

The offline runner checks for local Minecraft and RCON listeners on
ports 25565 and 25575. It stops if either port is in use or the check
cannot run. The [resource controls](docs/resource-controls.md) explain
the Windows and Linux checks and why these jobs run one at a time.

### Connect Mineflayer

Use a private server you own or have explicit permission to automate.
The [current launcher](docs/resource-controls.md#phase-1-local-paper-boundary)
requires a **numeric IP address on another machine**. It rejects
`localhost`, hostnames and addresses on the machine running Cairn.
For a single-player world on this machine, use the
[Fabric guide](fabric-client/README.md#try-the-client-from-a-fresh-checkout).

1. Run `npm ci` once if you skipped the offline tests.
2. Copy [config.example.json](config.example.json) to `config.json`.
   Change `minecraft.host` from the example's `localhost` to the server IP.
   Set `minecraft.port` and `minecraft.version` to match the server. The
   example uses Java Edition 1.21.11. The separate Fabric client uses 1.21.1.
   If the bot still tries the old address, check `MC_HOST` in your shell
   and `.env`. Both override `config.json`.
3. Match the server’s authentication settings. The default `test` account
   uses offline authentication. For Microsoft authentication, read
   [Account regimes](CONTRIBUTING.md#account-regimes) before connecting.
4. Run `npm run phase0` from the repository root. Look for three `phase0.snapshot` events and
   `phase0.done`. The bot disconnects after the snapshots.

These commands also connect to the game **without calling a model**.

| Command | What it does |
| --- | --- |
| `npm run phase1` | Starts the survival controller and logs snapshots. |
| `npm run phase2` | Tries to collect ten oak logs and deposit them. Put oaks within 64 blocks and an authorized chest within 32 blocks of the expected finish. |
| `npm start` | Runs the reactive bot without a goal. Use Ctrl+C to disconnect. |

<details>
<summary>How do I authorize my chest for Phase 2?</summary>

The default `owned_only` policy skips unrecognized chests. To let the bot
use a chest you placed, edit the `worldActions` section of `config.json`.
Use your chest's block coordinates and dimension. Set both copies of
`worldIdentity` to the same identifier for your world.

```json
{
  "worldActions": {
    "mode": "owned_only",
    "worldIdentity": "oak-test-world",
    "operatorAnchors": [{
      "kind": "storage",
      "blockName": "chest",
      "dimension": "overworld",
      "position": { "x": 3, "y": 64, "z": 0 },
      "worldIdentity": "oak-test-world"
    }]
  }
}
```

The configured name alone cannot verify which world you joined. Check
the server and world before connecting. Remove the entry when switching
worlds. See [how storage access is checked](src/state/world_action_authorization.js).

</details>

### Give the advisor a goal

A goal passed to `npm start` can make paid API calls. Set
`DEEPSEEK_API_KEY` in your environment or in a local copy of
[keys.example.json](keys.example.json) named `keys.json`. Run the following
in a POSIX shell to opt in for one invocation.

```sh
MCBOT_ALLOW_DEEPSEEK=1 npm start -- "gather 10 oak logs"
```

In PowerShell, use a fresh terminal for this run and close it afterward.

```powershell
$env:MCBOT_ALLOW_DEEPSEEK = '1'
npm start -- "gather 10 oak logs"
```

The [advisor](src/advisor/deepseek.js) defaults to `deepseek-v4-pro`.
The [cost guard](src/advisor/cost_guard.js) uses an estimated session
budget of $2.00 by default. Set `MCBOT_ADVISOR_COST_USD_MAX` to change it.
Keep keys and personal configuration out of commits.

## Research notes and run data

- [Why did the bot give up with a pickaxe in its inventory?](research/README.md)
  Compare 183 server traces, 125 controller reports and 857 model requests.
- [Did the bot start where the test expected?](research/navigation/README.md)
  Of 840 navigation attempts, 400 had measured starts. All 190 that began
  more than 20 blocks away failed.
- [What happens if advice arrives late?](research/strategy/README.md)
  Simulate a delayed reply or compare a model's suggestion with the route
  the planner already chose.
- [Did the pickup really work?](research/owned-drop/README.md)
  Follow an individual drop, then see why [committing to a route](research/route-commitment/README.md)
  can matter more than choosing the shortest one.
- [Comparing raw actions with skills](research/comparing-skills.md)
  explains which comparisons the data supports. The
  [calibration cases](reports/README.md#advisor-calibration) show where
  plans were rejected or interrupted.

## Testing

Run `npm run check` for JavaScript syntax and `npm run test:grep` to check
that movement commands go through the pathfinder owner. `npm run test:det`
reruns the suite and generates reports. Use a separate checkout if you
want to keep the [archived reports](reports/README.md) unchanged.

The [Paper test harness](docs/test-harness-plugin.md) covers controlled
live scenarios. These require additional permissions, server configuration
and explicit opt-in. Read the [authorized use policy](docs/authorized-use-and-scope.md)
before running a live test.

### Verified test starts

For `scripts/iron-tier-verify-live.js` and `scripts/advisor-live-plan.js`,
give `--setup-teleport X Y Z` the intended feet position. Integer X and Z
select the block center. The teleport leaves the terrain alone. Explicit
`--setup-block` commands and the iron verifier's `--setup-starter-wood-fixture`
still change it, so use a disposable world for prepared fixtures.

The mission bot must observe the server move and then hold the requested
position within 0.25 blocks for three physics ticks after setup. It needs
dry footing, headroom and two adjacent exits within one step up or down.
The check waits up to `--position-wait-ms` (default 60 seconds) after setup
and the startup delay. Inspect `diagnostics.setup.startCheck` for expected
and observed coordinates. A failed check records `setup_failed` with zero
mission attempts. It never asks the advisor to plan from another location.

## Citing Cairn

Use [CITATION.cff](CITATION.cff) for the software citation. Include the
commit from `git rev-parse HEAD` so others can find the version you tested.
When using recorded data, also name the study and run ID, such as
[Mineflayer T100](research/mineflayer/advisor.csv). The
[release notes](CHANGELOG.md) describe the scope of the research preview.

## Contributing

See the [contributor guide](CONTRIBUTING.md) for the skill contract and
movement rules, the [architecture notes](docs/goal.det-autonomy-v1.md)
for the original goals, and the [Fabric build instructions](fabric-client/README.md#build-and-test)
for the client tests.

## Acknowledgments

Cairn builds on [Mineflayer](https://github.com/PrismarineJS/mineflayer)
and the [PrismarineJS](https://github.com/PrismarineJS) plugin ecosystem.
The Minecraft Wiki's [breaking formulas](https://minecraft.wiki/w/Breaking)
informed the [dig-time corrections](docs/dig-time-corrections.md).

Related projects include [Voyager](https://github.com/MineDojo/Voyager),
[Mindcraft](https://github.com/kolbytn/mindcraft) and
[AltoClef](https://github.com/MiranCZ/altoclef). For other approaches to
planning over skills, see [Plan4MC](https://arxiv.org/abs/2303.16563),
[GITM](https://arxiv.org/abs/2305.17144) and [DEPS](https://arxiv.org/abs/2302.01560).

## License

Cairn and its Fabric client are licensed under [AGPL-3.0-only](LICENSE).
