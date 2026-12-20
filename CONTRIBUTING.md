# Contributing to Cairn

Start with the [offline replay](README.md#quick-start) to see how the
project checks an agent's decisions. For the headless Mineflayer bot, run
`npm ci` at the repository root. The [Fabric client](fabric-client/README.md#build-and-test)
has separate Node and Java tests.

## Where to make a change

| If you are changing… | Start with… | Check… |
| --- | --- | --- |
| What the advisor can request | [Skill schema](src/skills/schema.js) and [prompt](src/advisor/prompts.js) | [Advisor tests](test/offline/advisor_planner.test.js) |
| Whether a plan can run now | [Activation checks](src/advisor/plan_guard.js) | [Calibration cases](reports/README.md#advisor-calibration) |
| A skill's execution or recovery | [Skill registry](src/skills/index.js) and [queue](src/executor/queue.js) | [Interruption examples](research/state-machines.md) |
| Survival and movement | [Reactive controller](src/reactive/reactive.js) and [pathfinder owner](src/control/pathfinder.js) | `npm run test:grep` and the relevant [offline tests](test/offline/) |
| Crafting, detour scoring or voxel search | [Standalone libraries](README.md#standalone-libraries) | Test the change in its library and the integration in Cairn. |

Run `npm run check`, `npm run test:unit` and `npm run test:grep` for
Mineflayer changes. See [resource controls](docs/resource-controls.md)
if another run is active. In your PR, describe the behavior that changed,
how to reproduce it and which checks you ran. Distinguish simulated
inputs from recorded runs. Leave local settings, raw logs, credentials
and unrelated generated reports out of the diff.

## Architecture contract

The [architecture diagram](README.md#architecture) shows three loops.

- **Survival** runs every physics tick. It can preempt work to escape a
  hazard, eat, engage or flee, or disconnect on critical health. Keep it
  independent of model latency. A reflex can still fail in a difficult world.
- **Execution** runs one skill at a time. A normal result includes
  `ok`, `reason` and a snapshot in `state`. A preempted skill can save
  progress in `ctx.callState`. Verify the current world before repeating
  any action that may already have succeeded.
- **Advice** turns a goal and a compact [snapshot](src/state/snapshot.js)
  into a JSON object with a `plan` array. The [agent](src/advisor/agent.js)
  can ask for a new plan after a failure. Validate each proposal against
  the skill contract and recheck the world before activation. Keep direct
  movement, inventory access and survival decisions in code.

## Frozen skill vocabulary

The [schema](src/skills/schema.js) defines parameters, validates calls and
renders the skill list in the system prompt. The advisor can propose the
following skills when the current activation policy permits them.

| Purpose | Skills |
| --- | --- |
| Inspect and move | `observe`, `goto`, `flee` |
| Gather and handle items | `collect`, `deposit`, `equip`, `consume` |
| Craft and build | `craft`, `smelt`, `place`, `build_from_schematic` |
| Fish | `fish_until`, `fish_and_deposit` |
| Mine and upgrade tools | `mine_until`, `mine_and_return`, `mine_with_progression`, `excavate_shaft` |

- For `craft`, `params.count` counts recipe executions. A request for three runs of the
  oak plank recipe consumes three logs and produces twelve planks.
- [Schematic planning](src/skills/build_from_schematic.js) requires
  `dryRun: true`. It accepts inline blocks, local JSON or Sponge `.schem`
  files and checks material needs and placement order. Live schematic
  placement and Litematic parsing are unimplemented.
- The runtime alone schedules `place_workstation`, `recover_drops` and
  `logout`. Keep those skills out of model proposals.

When adding a skill, update its definition, register the executor in
[src/skills/index.js](src/skills/index.js) and test both an accepted call
and an invalid one. Check what the advisor can actually see with
`skillSchemaForPrompt()`.

## Account regimes

The [account resolver](src/account_regime.js) recognizes two modes.

| `account.regime` | Connection |
| --- | --- |
| `test` (default) | Offline authentication with the configured username, normally `MCBot`. |
| `production` | Microsoft authentication. Set `minecraft.username` to your account username and sign out of your regular client before starting Cairn. |

A duplicate-login kick in production triggers a reconnect cooldown of
60 seconds by default. Use Ctrl+C for a graceful shutdown. Keep account
details in local configuration. Both modes use the same
[remote server requirement](docs/resource-controls.md#phase-1-local-paper-boundary).

### Optional behavior shaping

The [bot constructor](src/bot.js) checks for a `private` regime before
installing the timing wrapper. The resolver maps that value to `test`.
Neither supported mode enables the wrapper. Treat
[behavior shaping](src/behavior_shaping/) as experimental code.

## Pathfinder ownership

Use [the pathfinder owner](src/control/pathfinder.js) for every change
to movement goals. Each bot shares one pathfinder.

- When the reactive controller takes ownership, it aborts the active
  skill's signal and stops the current path. A skill that tries to acquire
  ownership during this interval receives `null`. Return
  `{ preempted: true }` and let the executor wait for a quiet interval.
- Recheck the target when a skill resumes. A collector can exclude a
  repeatedly interrupted block and try another. A chest or crafting table
  can be tied to an earlier inventory operation. Preserve the chosen
  position and check access again.
- Release ownership through the returned handle. A stale release must
  leave the newer owner's movement intact.

## Known limits

The [reactive controller](src/reactive/reactive.js) can detect nearby
hazard blocks. The separate response to the player already being on fire
remains deferred. The [dig-time notes](docs/dig-time-corrections.md)
explain why some ore measurements need a local correction.

## Logging and observations

Use [the project logger](src/logger.js). Events include the time (`t`),
level (`lvl`), loop, event name (`evt`) and fields specific to the action.
Log the decision, interruption and result so someone can tell whether a
skill finished or only started. Follow the [data handling guidance](docs/authorized-use-and-scope.md)
when sharing evidence.
