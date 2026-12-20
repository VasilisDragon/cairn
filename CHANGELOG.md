# Cairn release notes

## 0.1.0 — Research Preview (unreleased)

In two forest runs, the server recorded an iron pickaxe in the bot's
inventory. In one run the controller reported success. In the other
it gave up after seven replans. [Compare T100 and T101](research/README.md#start-with-these-two-runs)
to see what the bot observed, what it tried next and how each run ended.

### Try the preview

From a checkout with Node.js 22 or newer, run the scoring replay. It
needs no packages, game server or model key.

```sh
node research/strategy/replay.js
```

Look for `premature_end_entry`. Counting eight Eyes of Ender twice
turned a failed readiness check into a pass. Correcting the count flips
that [synthetic control](research/strategy/README.md#six-case-strategy-replay)
to a failure. All six saved model responses keep their original scores.

### What you can build on

- **[Mineflayer](README.md#architecture)** connects to a private Java Edition
  server. A model proposes skills, the executor checks and runs them, and
  the survival controller can interrupt movement while a reply is pending.
- **[Fabric](fabric-client/README.md)** controls a single-player client.
  Start with a camera turn, then try a survival mission with the built-in
  planner. Both examples work without a model.
- **[Standalone libraries](README.md#standalone-libraries)** let you plan
  crafting materials, weigh a detour or find a way out of water without
  adopting either client.

### How to read the results

The [Mineflayer iron trials](reports/overnight-phase2/iron-tier-reliability.md)
verified a pickaxe in five qualifying runs with prepared starts. The
[Fabric study](research/fabric/README.md) used 30 fresh worlds across six
development builds. The bot crafted an iron pickaxe in four attempts.
None completed the full mission, which also required the bot to wear a
full set of iron armor, stay alive and finish with food above 6 out of 20.
The clients had different tasks and starting conditions. These historical
runs cannot predict a new build's success rate.

For a reproducible comparison, record the exact commit, client, goal and
starting conditions. The [research index](research/README.md) links to
the data, offline checks and limitations of each study.
