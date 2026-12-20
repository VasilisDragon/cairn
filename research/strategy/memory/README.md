# Does restocking erase a blocked route?

The bot spots a portal room, finds the east passage blocked, then discovers
it has only eight Eyes of Ender. When it has twelve again, does it try the
same passage?

Run this **synthetic example** from the repository root with Node.js 22 or
newer. It uses a deterministic rule and five invented observations. It
needs no dependencies, model or Minecraft server.

```sh
node research/strategy/memory/replay.js
node --test research/strategy/memory/replay.test.mjs
```

| Observation | Proposed next step |
| --- | --- |
| Inventory shows twelve eyes | Locate the portal room |
| Room spotted | Check the east passage |
| East passage blocked | Find another approach |
| Inventory now shows eight | Restock the four missing eyes |
| Inventory back to twelve | Find another approach |

The fourth observation temporarily changes the priority. The fifth
changes the count again, but only a `passage_clear` observation can lift
the obstruction. Seeing the room twice cannot establish that the passage
is clear. These proposals say nothing about whether a route exists or a
bot can follow it.

The twelve-eye reserve comes from the [strategy replay](../README.md#six-case-strategy-replay).
It assumes no credit for eyes already in portal frames. Each inventory
observation supplies the **total** carried, including zero. The replay
stores `ender_eye`, `eye_of_ender`, `eyes_of_ender` and `ender_eyes` under
one key, `ender_eye`. It also accepts the `minecraft:` prefix.

## Change one observation

Try this from the repository root with `node --input-type=module`.

```js
import { example, replay, summarize } from './research/strategy/memory/replay.js';

const checkpoint = replay(example.slice(0, 4));
const saved = JSON.stringify(checkpoint);
const restocked = replay([example[4]], JSON.parse(saved));
const reopened = replay([{ type: 'passage_clear' }], restocked);
console.log(summarize(restocked).nextSubgoal);
console.log(summarize(reopened).nextSubgoal);
```

Keep one checkpoint per run. Each contains the current facts and the
newest 120 decisions in observation order. The summary shows the last ten.
Taking the first 120 would hide decision 121 and every later correction.
The [round-trip test](replay.test.mjs) also checks that the blockage
survives after its original entry leaves the journal.
