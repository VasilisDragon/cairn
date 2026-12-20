# Cairn

A reliability-first AI Minecraft agent. An LLM plans strategy; deterministic
code handles survival, validates every plan, and executes the actions. The
LLM has no direct survival authority — reactive survival runs outside the
model path and preempts unsafe execution before advisor plans reach the
world. Plans are also bounded against unknown skills, stale snapshots, and
vanilla-limit violations before activation.

Built on Mineflayer for the Java Edition Minecraft protocol. Tested on
private 1.21.x Paper servers. Status: **iron-tier autonomous progression
live-proven** across forest, jungle, and hilly terrain (5 successful
close-out runs, ~$0.06 advisor cost, ~187s skill runtime; matrix at
[reports/overnight-phase2/iron-tier-reliability.md](reports/overnight-phase2/iron-tier-reliability.md)).
Higher-tier progression and the combat substrate are out of scope
for this public implementation. See [Status](#status) for the full maturity
breakdown.

A second, experimental embodiment lives under [`fabric-client/`](fabric-client/):
a **Fabric client mod** that runs the same planning discipline inside a real
single-player Minecraft client (through the vanilla input/interaction APIs, not
the headless protocol). It progresses autonomously from empty hands to iron
tools and first armor on unseen wild worlds, and has stayed deathless across
its measured wild runs. Layered survival reflexes (fluid-breach sealing,
controlled safe-falls, mine-through descent recovery), terrain-aware
exploration, and persistent spatial memory (trajectory-retrace returns, a
mined-region atlas) carry the wild-world play. A deterministic opportunity
layer lets it detour for value it can verify: a village harvested for bread
and beds, a lone iron golem converted to ingots, then the interrupted
objective resumed. It is **fair-play by construction** — inheriting
vanilla reach, cooldowns, and turn-rate limits because it acts only through
the client's own input.

[Try a camera turn in the Fabric client](fabric-client/README.md#try-the-client-from-a-fresh-checkout)
with the local Node stub, or [explore the planners offline](fabric-client/README.md#try-the-planners-offline).
Neither example needs a model account.

### Fresh-world qualification status

The Fabric runtime now preserves terminal survival evidence during a graceful
client stop and can reuse an already-open crafting table only when the exact
authorization epoch, world/player identity, handler kind and identity, and
sync ID still match. If any proof is missing, it closes and reopens the screen
through the normal authorized interaction path.

Private five-world, commandless and provider-free qualification campaigns
remain deathless, but the early-game Phase-A gate is still open. Two bounded
stone corrections are now present: an invalid zero-progress staircase entry is
retired and replanned locally, and an unchanged origin that reports the exact
`no_safe_method` failure is relocated through at most three distinct nearby
origins before terminating. Neither correction weakens stone admission,
excavation, reach, hazard, protected-block, or survival rules.

Wood gathering now uses the same bounded recovery principle after its
exploration allowance is exhausted. An exact search-exhaustion completion with
command provenance, no log gain, and an unchanged or wet/unsupported origin
can trigger up to three 12-block relocation attempts. Gathering resumes only
at a distinct, grounded, dry, settled origin; unsuccessful recovery ends at
`wood_origin_relocation_limit`. Water escape follows a connected route with
bounded planning, and workstation placement retains its support target across
verification ticks to prevent the observed null-target crash.

Combat now defers distant melee threats only when fresh visibility and survival
checks permit it, and bounds engagements that cannot make progress. Shared
3×3 crafting can prepare an empty hand with one authorized, verified inventory
swap. After combat or survival interrupts descent, the executor can rejoin its
recorded trail through bounded, read-only validation without extending the
command deadline. Reach, interaction authority, inventory protection, and
survival priority remain in force.

Furnace opening now has its own bounded empty-hand preparation, preserving
pending clicks, cooking waits, inventory integrity, and the original smelting
deadline. Water escape retains an already-admitted safe shore when its search
cap is reached. Descent can also return from one safe cardinal adjacent cell
at the same elevation to its accepted position, using the existing single
rejoin allowance and unchanged deadline. Neither recovery grants progress or
weakens its existing safety checks.

Provider-free Phase-A descent now declares its depth-based execution allowance
when a command is issued and retains that command and deadline across repeated
observations and reflex interruptions. The allowance is bounded at 255 seconds;
it is not a deadline extension on resume. This requires explicit alignment of
the existing brain/client timeout caps; defaults are unchanged. See
[descent lifetime configuration](fabric-client/README.md#provider-free-phase-a-descent-lifetime)
for the settings and client JVM override precedence. Iron-recovery handoff and
passive landing changes are not included in this port.

The latest supporting **private** five-world campaign used fresh, commandless,
provider-free Normal-survival worlds with no infrastructure replacements. It
recorded **5/5 wood exits, 2/5 `MINE_IRON` entries, 0/5 Phase-A completions,
zero observed deaths, zero authority violations, and clean cleanup**. These
are private supporting results, not a new public live campaign. The earlier
wood-recovery campaign and its authority failure remain recorded in PR #9;
they have not been reclassified.

Phase A remains open: the gate is 5/5 wood exits, at least 4/5 `MINE_IRON`
entries, at least 3/5 full completions, zero deaths, clean authority evidence,
and clean cleanup. Controlled private fixtures support the scoped corrections;
the latest campaign did not admit a descent rejoin. Cairn makes
no North-Star completion claim, and `northStarEligible=false` remains unchanged.
See [the recovery port notes](docs/fabric-phase-a-recovery.md) for the current
public source manifest, test contract, and scope, and
[the mission-continuity notes](docs/fabric-mission-continuity.md) for the
earlier port. Private world/evidence
corpora and machine-specific campaign orchestration are not published.

**Intended use:** private servers you own or are explicitly authorized
to automate on, plus single-player worlds opened to LAN. Not a
public-server cheating, griefing, or anti-cheat bypass tool. See
[Authorized use and scope](docs/authorized-use-and-scope.md).

## What's different about it

A prominent line of LLM-driven Minecraft agents (Voyager, Mindcraft,
JARVIS-1) let the language model author or call arbitrary code at
runtime. The model is in
the survival loop, the action loop, and the planning loop simultaneously.
Reliability suffers — bots hallucinate skills, get stuck in unproductive
loops, and die from slow or wrong model output.

Cairn takes the opposite architectural bet:

```
┌─────────────────────────────────────────────────────────────────────┐
│  Advisor (LLM)        — DeepSeek frontier model, planner only        │
│  ↓ emits validated JSON skill calls from a FROZEN vocabulary         │
├─────────────────────────────────────────────────────────────────────┤
│  Plan activation guard — re-validates every plan against a fresh     │
│                          world snapshot before the executor sees it  │
├─────────────────────────────────────────────────────────────────────┤
│  Skill executor       — runs one validated skill at a time, queue    │
│                          with preempt/resume, structured returns     │
├─────────────────────────────────────────────────────────────────────┤
│  Reactive loop        — DO NOT DIE. Hardcoded FSM, no LLM, every     │
│                          tick. Hard interrupt priority over all      │
│                          above layers. Auto-eat, flee, hazard abort, │
│                          emergency logout.                            │
├─────────────────────────────────────────────────────────────────────┤
│  Mineflayer + plugins — pathfinder, collectblock, auto-eat, pvp,     │
│                          tool, armor-manager                         │
└─────────────────────────────────────────────────────────────────────┘
```

Three properties are enforced as hard invariants by this architecture —
guaranteed by construction, not left to the model's good behavior:

1. **The LLM has no direct survival authority.** Reactive survival runs
   outside the model path on every physics tick with hard interrupt
   priority. If the LLM hangs, mis-plans, or issues an unsafe sequence,
   reactive overrides it before the plan reaches the world.
2. **The LLM cannot hallucinate skills.** Output is validated against a
   frozen vocabulary defined in `src/skills/schema.js`. Unknown skills
   or malformed parameters are rejected before activation.
3. **Stale plans cannot execute.** Every plan is re-validated against a
   fresh world snapshot at the executor boundary. A plan that became
   unsafe in the 200ms between proposal and execution is rejected.

The model is `deepseek-v4-pro` by default (configurable via
`DEEPSEEK_MODEL`), called as a chain-of-thought planner. Per-session API
cost is capped via `MCBOT_ADVISOR_COST_USD_MAX` with structured fallback
at 50%/90%/100% of the ceiling.

## Relationship to prior work

The core bet — keep the LLM out of the execution loop, let it plan over
a fixed skill set, and give deterministic code authority over execution
and survival — is not new. A line of 2023 research made the same bet:

- **Plan4MC** (arXiv 2303.16563) confines the LLM to building a skill
  graph *before* execution, explicitly to avoid "uncontrollable failures
  caused by the LLM," then plans over RL-trained skills.
- **GITM — Ghost in the Minecraft** (arXiv 2305.17144) has the LLM plan
  over a fixed set of *structured actions* with predefined semantics, so
  it cannot invent skills at runtime either.
- **DEPS** (arXiv 2302.01560) wraps LLM-generated plans in an
  explain-and-replan correction loop.

Cairn shares that thesis. What differs is the engineering, not the idea:

- **Deterministic, hand-coded skills** instead of RL-trained policies —
  every skill is auditable code behind a fixed `{ok, reason, state}`
  contract.
- **A hard real-time reactive survival layer** (subsumption-style, every
  physics tick, interrupt priority over planning and execution). Most
  LLM-agent projects don't foreground a reactive override that can
  preempt the model mid-action.
- **Pre-execution plan re-validation** against a fresh world snapshot at
  the executor boundary — a plan that went stale between proposal and
  execution is rejected, not corrected after it has already failed.
- **Measured on a live server, not a simulator.** Those papers benchmark
  in MineDojo/MineRL; Cairn reports survival, completion, runtime, and
  per-run advisor cost from reproducible runs on a real 1.21.x Paper
  server.

Read Cairn as a reliability-and-engineering instantiation of an
established architectural bet — not a new one.

## Architecture

Four loops, four trust levels:

| Loop | Frequency | Trust | Responsibility |
|---|---|---|---|
| Reactive | every tick | hardcoded | DO NOT DIE — auto-eat, flee, hazard abort, emergency logout |
| Executor | per-action | deterministic | run one skill at a time from validated queue |
| Advisor (LLM) | on demand / skill failure | validated output only | emit ordered JSON skill calls from frozen vocabulary |

The reactive loop has **hard interrupt priority** over everything else.
A reactive event aborts the active skill, preempts pathfinding, and is
the only path that can issue an emergency logout. The LLM is never in
this loop and never makes survival decisions.

The frozen skill vocabulary (full schema in `src/skills/schema.js`):

| Skill | Purpose |
|---|---|
| `observe` | Refresh and return a world-state snapshot. |
| `goto` | Pathfind to a coordinate, entity, or named block. |
| `collect` | Mine N of a target block (handles tool selection and pickup). |
| `deposit` | Deposit items into a target chest. |
| `craft` | Craft an item by recipe name and count. |
| `equip` | Equip an item into a slot. |
| `consume` | Eat food or drink a potion. |
| `flee` | Move away from a position or entity for a duration / distance. |
| `recover_drops` | Recover items from a death location. |
| `logout` | Disconnect cleanly. |
| `build_from_schematic` | Place blocks from a `.schem` file at an anchor. |
| `mining_with_progression` | Mining mission with tool progression and return planning. |
| `fish_and_deposit` | Timed fishing mission with deposit + return-by-deadline. |

Each skill returns `{ ok: boolean, reason: string, state: snapshot }`.
The advisor sees only this contract — never raw Mineflayer APIs.

### What if the model replies too late?

In this [standalone experiment](research/strategy/README.md), a bot can
stick to its plan or detour through a village. Try both reply timings
with a simulated model and see when a choice expires. The live bot
doesn't load this experiment.

## Status

Honest current state, by maturity tier:

**Live-proven on private 1.21.x Paper server (working today):**
- **Iron-tier autonomous progression**: from-empty inventory to
  `iron_pickaxe` via the `mine_with_progression` composer. 5 successful
  close-out runs across forest, jungle, and hilly fixtures (3/3 forest,
  1/1 jungle, 1/2 hilly after a fixture-coordinate retry); ~$0.06
  advisor spend per run. These were controlled setups. The current
  [start checks](#verified-test-starts) differ from the original harness.
  Matrix: [reports/overnight-phase2/iron-tier-reliability.md](reports/overnight-phase2/iron-tier-reliability.md)
- F1: real DeepSeek frontier-model call captured, validated, replayed
- F2: live `gather 10 oak logs` end-to-end with cost ceiling enforced
  and induced hostile flee survived
- J: hostile escalation fixture (1-3-4 fire-resistant zombie waves)
- K: PvM escalation decision (engage → flee transition on threat-set
  change)
- Mining soak fixture, supply-chest fishing, death recovery
- Calibration ladder: stale plan rejection, unsafe plan rejection,
  recovery handling, activation rejection cases
- Test harness Paper plugin v0 for repeatable scenario telemetry

**Offline-covered (passes ~100 tests, not yet live-proven):**
- Multi-hour mission reliability
- Plan activation guard, queue boundary, schema validation
- Account regime A (test) and B (production) selectors
- `!logout` chat command + SIGINT graceful shutdown
- World model snapshot pipeline
- Mission controllers (mining, fishing, deposit, return-by-deadline)

**Scaffolded / in progress:**
- **Fabric client mod** (experimental, single-player) under
  [`fabric-client/`](fabric-client/): the same planning discipline driving a
  real Minecraft client through the vanilla input/interaction APIs. It
  progresses autonomously from empty hands to iron tools and first armor —
  gather, craft, descend (bridging open-air cave gaps), mine, smelt, and return
  to the surface — driven by an external planner running a closed plan → execute
  → observe → re-plan loop, with a fair-play mob-combat reflex (multi-mob,
  ranged-kiting, flee, armor) and a deterministic opportunity layer (village
  harvest, iron-golem shortcut) layered in. Decomposed into individually-tested
  controllers and planners (JUnit + Node).
  See its [README](fabric-client/README.md). For an offline example, try
  [the pickup detour](research/route-commitment/README.md). It shows why
  the bot got stuck when it abandoned a good route for a shorter one.
- C4 combat heuristic extraction
- C5 Phase 1 prismarine-viewer integration
- Optional behavior-shaping refinements (see [Optional behavior shaping](#optional-behavior-shaping) below)

**Planned, not started:**
- C6 multi-hour live soak proofs
- C7 memory & social model
- C8 per-server observation + behavioral priors
- C9 anomaly detection + chat reply

See [`docs/goal.det-autonomy-v1.md`](docs/goal.det-autonomy-v1.md) for the
long-form architecture contract and acceptance criteria.

## Setup

Requires:
- Node.js 22+
- A private Minecraft server you own or are explicitly authorized to
  automate on (LAN offline-auth works for development; online-auth
  Microsoft accounts require explicit opt-in)
- A DeepSeek API key (or any OpenAI-compatible endpoint)

Install:

```bash
git clone https://github.com/VasilisDragon/cairn.git
cd cairn
npm install
```

Configure:

```bash
cp config.example.json config.json
cp keys.example.json keys.json
# Edit keys.json with your DEEPSEEK_API_KEY
# Edit config.json for your server (host, port, version)
```

Run an offline phase test (no DeepSeek calls):

```bash
npm run phase0   # connect + 3 snapshots
npm run phase1   # reactive FSM running
npm run phase2   # scripted collect 10 oak logs + deposit
```

Run the offline test suite (~1000 tests):

```bash
npm run test:unit
```

Run a live DeepSeek-driven plan (requires explicit opt-in via env):

```bash
MCBOT_ALLOW_DEEPSEEK=1 MCBOT_LIVE_TESTS=1 npm start -- "gather 10 oak logs"
```

The cost ceiling defaults to **$2.00/session**. Override with
`MCBOT_ADVISOR_COST_USD_MAX`.

## Project layout

```
src/
├── reactive/           Hardcoded survival FSM (no LLM)
├── executor/           Skill queue with preempt/resume
├── behavior_shaping/   Optional, gated, off-by-default action timing wrapper
├── advisor/            DeepSeek planner integration
├── skills/             Frozen skill vocabulary + schema
├── control/            Pathfinder ownership chokepoint, dig-time fallback
├── state/              World model + snapshot pipeline
├── runtime/            Process lifecycle, logout controls
├── goal/               Phase-shift gate, capability matrix
├── benchmarks/         Mission reliability + ladder
├── account_regime.js   Test/production account selector
└── bot.js              Mineflayer + plugin construction

test/
├── offline/            ~100 unit & integration tests (no live server)
├── live_*              Live fixtures gated behind MCBOT_LIVE_TESTS=1
└── phase[0-3]_*.js     Phased manual test scripts

docs/
├── goal.det-autonomy-v1.md   Long-form architecture contract and acceptance criteria
├── test-harness-plugin.md    Paper plugin setup and protocol
├── oversight-handoff.md      Viewer and handoff plans
├── awareness-and-chat.md     Anomaly detection + chat reply design
├── observation-and-priors.md Per-user behavioral priors design
├── handoff-architecture.md   Same-account handoff design (Fabric mod)
├── combat-heuristics-extracted.md   Combat tactic notes
├── authorized-use-and-scope.md   Authorized-use scope and risk notes
├── deepseek-model-verification.md   Model identifier verification
└── live-admin.md             Private RCON live-admin workflow

test-harness-plugin/    Local Paper plugin for repeatable private-server telemetry
scripts/                CLI entry points for each major subsystem
reports/                Generated artifacts from test runs (regenerated)
fabric-client/          Experimental Fabric client mod (single-player, external brain)
```

## Configuration

See [`config.example.json`](config.example.json) for the full surface.
Key sections:

- `account.regime` — `test` (LAN, offline `MCBot` account) or
  `production` (user's own Microsoft account, post-F4 only)
- `minecraft` — host, port, version, username, auth
- `reactive` — survival thresholds, flee/engage tuning, hazard sensitivity
- `executor` — task budgets, preempt/resume timing
- `advisor` — cost ceiling, prompt limits, retry behavior

Secrets (`DEEPSEEK_API_KEY`, etc.) go in `keys.json` (gitignored) or
environment variables.

## Safety and scope

The reactive layer remains hardcoded and outside LLM influence by
design. The frozen skill vocabulary is the only path through which the
LLM affects the world. Deterministic validators enforce vanilla physics
limits (rotation rate, action cadence, reach distance, jump kinematics)
so the executor cannot emit impossible action records — these protect
the bot's own state machine from logic bugs, not as a detection-evasion
mechanism.

This project is for **authorized private/LAN use only**. The default
`account.regime: 'test'` config prevents accidental production logins.

## Optional behavior shaping

The `src/behavior_shaping/` module is an opt-in deterministic wrapper
around action timing — aim curve interpolation, click-cadence floors,
reach validation, optional idle micro-behaviors when the executor is
genuinely idle. It exists for the operator to experiment with
plausibility on **servers they own** during personal testing.

It is **disabled by default**, and the install path in `src/bot.js`
gates it with two refusals:

- Requires `account.regime === 'private'`. The shipped default is
  `'test'`, so a fresh clone never loads it.
- Refuses to install on `auth: 'microsoft'` sessions outright. Behavior
  shaping never runs against a Mojang-authenticated account, regardless
  of regime.

If either gate fails, the install logs the reason and falls through to
the unwrapped action path. There is no override flag. Running this
module against a server you do not own or have explicit authorization
to automate on is outside the supported scope of this project.

## Research notes and run data

[Why did the bot give up with a pickaxe already in its inventory?](research/README.md)
Explore 183 server log summaries, 125 matching controller reports and
two forest run timelines. The [state machine notes](research/state-machines.md)
suggest ways to test what survives an interruption. For comparisons of
raw actions and skills, see [six cases to examine](research/comparing-skills.md)
and the [tracked item experiment](research/owned-drop/README.md).

When can the bot reject a valid plan? The [advisor calibration cases](reports/README.md#advisor-calibration)
show three plans stopped before the first skill ran and one interrupted by a fatal fall.

The [six-case strategy replay](research/strategy/README.md#six-case-strategy-replay)
shows how the original judge counted eight Eyes of Ender as sixteen.
Run both scoring rules offline on the same six replies.

## Testing

```bash
npm run check          # JS syntax / module check across all source files
npm run test:unit      # Offline test suite
npm run test:grep      # Pathfinder ownership chokepoint enforcement
npm run test:det       # Deterministic evaluation + capability matrix
npm run test:all       # Above, plus gated live phase2 fixture
```

Live fixtures (A–K scenarios) are gated behind `MCBOT_LIVE_TESTS=1` and
require RCON credentials. See [`docs/test-harness-plugin.md`](docs/test-harness-plugin.md)
for the plugin-backed scenario runner.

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

## Technology

- **Runtime:** Node.js 22+, ES modules
- **Bot:** [mineflayer](https://github.com/PrismarineJS/mineflayer)
  ^4.37
- **Movement:** mineflayer-pathfinder, with a defensive ownership
  chokepoint at `src/control/pathfinder.js`
- **Survival plugins:** mineflayer-auto-eat, mineflayer-pvp,
  mineflayer-tool, mineflayer-armor-manager
- **Tasks:** mineflayer-collectblock
- **Crafting and materials:** [minecraft-material-planner](https://github.com/VasilisDragon/minecraft-material-planner)
  handles recipe selection, ingredient costs, storage withdrawals, harvest tools
  and fuel estimates. Cairn manages inventory reads, mining progression and
  in-game actions.
- **LLM:** DeepSeek via OpenAI-compatible client (`openai` npm package);
  default model `deepseek-v4-pro`
- **Game data:** minecraft-data (with local dig-time corrections at
  `src/control/dig_time.js` for known registry errors on modern ores)
- **Server-side test harness:** Paper plugin (Java 21, Paper API for
  MC 1.21.x), source under `test-harness-plugin/`

## License

Licensed under the GNU Affero General Public License v3.0 (AGPL-3.0-only) —
see [`LICENSE`](LICENSE). The `fabric-client/` module is covered by the same
license.

## Acknowledgments

- The [PrismarineJS](https://github.com/PrismarineJS) ecosystem — Mineflayer
  and the plugin family this project builds on
- The Minecraft Wiki contributors for the [Breaking page](https://minecraft.wiki/w/Breaking)
  formulas referenced in `src/control/dig_time.js`
- Prior LLM-Minecraft work — [Voyager](https://github.com/MineDojo/Voyager),
  [Mindcraft](https://github.com/kolbytn/mindcraft), and the published
  research that established the patterns this project deliberately
  diverges from
- [AltoClef](https://github.com/MiranCZ/altoclef) — the first bot to
  autonomously beat Minecraft (2021), proving deterministic task
  decomposition can carry an agent end-to-end, which informed the
  decision to keep the LLM strictly as a planner rather than a code
  generator
