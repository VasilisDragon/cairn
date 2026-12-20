# What if the model answers one move too late?

The bot can keep gathering wood or take a detour through a village.
By the time the model picks the village, the bot may already have moved on.
I wanted to ask for advice without making the bot wait or letting an old
answer change its next move.

This is a standalone experiment. Cairn's live bot doesn't load it. The
tests use synthetic game state and a simulated model. They exercise timing
and decision rules. Whether the advice improves gameplay is still open.

To compare advice without letting it change a plan, try the
[passive comparison](#passive-comparison). To score six saved replies,
skip to the [strategy replay](#six-case-strategy-replay).

## What I saw with live model calls

These figures come from a separate Fabric adapter experiment on May 30,
2026. The client kept ticking while it waited for DeepSeek.

| Setup | First round trip | Second round trip | Observed behavior |
| --- | ---: | ---: | --- |
| No injected delay | 3,964 ms | 6,052 ms | A second navigation instruction replaced the first while it was still active. |
| 3,000 ms injected delay | 9,677 ms | 6,397 ms | The first instruction reached its 2,500 ms lifetime and the client stopped while waiting. |

The second row includes the artificial delay. Both the delay and the
instruction lifetime changed. Four calls give timing examples, not a
latency distribution.

Across related runs, the strict parser accepted 14 of 19 replies before
several changes and 10 of 10 on the first try afterward. No repair was
needed in those ten. Four came from a run that left a build process
behind. I counted the replies for parsing and excluded that run from
cleanup evidence. These samples cannot isolate the effect of any one
change or tell us whether the bot chose better routes.

## Try both timings

Run these from the repository root with Node.js 22 or newer. Node's built-in
test runner is the only dependency. No install, API key or server is needed.

```sh
node --test --test-name-pattern="a ready receipt|an exact boundary" research/strategy/strategic-active-canary.test.mjs
node --test research/strategy/strategic-active-canary.test.mjs
```

The first command runs two cases with the [same two choices](./example-envelope.js).
The second runs the full suite.

- [On time](./strategic-active-canary.test.mjs#L177) — the model picks
  `c1`. The coordinator passes that choice and the latest snapshot to
  the simulated planner exactly once.
- [Too late](./strategic-active-canary.test.mjs#L424) — the bot reaches
  the decision point first. It gets `not_ready` immediately and can keep
  its current plan. The same `c1` reply arrives later and is discarded.

## What to measure

For a comparison with a deterministic bot, first run the same sequence
of decisions with advice disabled. Then offer the same options and vary
only the reply time. Record how often the planner accepted a suggestion,
how often it kept its original plan, and whether the bot reached the
goal. Separate suggestions that arrived too late from choices rejected
after the world changed. Otherwise a run in which the model never got
a say can look like evidence about the quality of its decisions.

## Reuse the experiment

Start with [`createHarness`](./strategic-active-canary.test.mjs#L50).
It passes two dependencies to [`createStrategicActiveCanaryCoordinator`](./strategic-active-canary.js).

- `opportunityCoordinator.latestStrategyEnvelope` supplies the current
  options. `c0` is the baseline, with up to seven alternatives.
  `admitStrategyChoice` must synchronously recheck the selected ID,
  revision and world state. See [Cairn's planner](../../fabric-client/brain/opportunity-shadow-coordinator.js)
  for an implementation.
- `complete(messages, options)` returns a promise for an object with
  `content` such as `{"choiceId":"c1","justification":"Nearby food"}`.
  Only the offered ID can select a plan. The coordinator discards the
  explanation and records a marker that it was supplied.

Give each bot run a distinct ID and number its decision points from 1 in
increasing order. Call `observe` with a `targetBoundaryGeneration` to
request advice when the situation changes. At the decision point, call
`consumeBoundary` with the matching `boundaryGeneration` and fresh state.
Keep the deterministic plan if the result has `ok: false`. Use
`whenIdle` to control timing in tests, and `shutdown` when the run ends.

## Passive comparison

Would the model have taken the detour? In this offline example the
planner keeps gathering wood (`c0`). A simulated model picks the village
(`c1`). The journal records `wouldOverride: true` and the planner never
receives the suggestion.

```sh
node research/strategy/strategy-shadow.js
node --test research/strategy/strategy-shadow.test.mjs
```

Create one [observer](./strategy-shadow.js) per run with
`createStrategyShadow({ complete })`. Call `observe(envelope)` at each
decision using increasing revisions and the [same public choices](./example-envelope.js)
as the timing experiment. It returns immediately. While busy, the observer
keeps one pending decision. In decreasing priority the triggers are a
verified outcome, a discovery, a repeated failure, a phase change and the
start of a run. The newest revision wins ties.

Call `await observer.whenIdle()` at the end. `observer.report()` separates
timeouts, rejected replies, provider errors and skipped pending decisions
from the last 32 comparisons. Set `capacity` to keep 1–256 comparisons.
The journal stores only the revision, trigger, two choice IDs and
disagreement flag. A disagreement says nothing about which route would
have worked better.

For persistence, pass a run-specific `store` with `load(signal)` returning
the saved array (initially empty) and `save(rows, signal)` replacing it.
Both may be asynchronous. Honor the abort signal in the store and in
`complete(messages, { signal, timeoutMs })`. Each operation has a separate
60-second deadline by default. A store error stops further writes for that
run. Comparisons continue in memory.

## Six-case strategy replay

In one test case I gave the bot eight Eyes of Ender. Its inventory
showed eight and its notes listed the same eight. My original judge
counted sixteen. That would have cleared its twelve-eye check, so I
wanted to see which scores changed when I fixed the mistake.

Run these from the repository root with Node.js 22 or newer. The replay
uses only local files and Node's built-in modules.

```sh
node research/strategy/replay.js
node research/strategy/replay.js --json
node --test research/strategy/replay.test.mjs
```

The [replay](replay.js) recomputes the original judgments and checks them
against the saved scores, decisions, review flags and findings. The JSON
output also shows item counts and scores for each axis under both rules.

### Recorded replies to synthetic game states

| Split | Decision | Original | Corrected | Findings under both rules |
| --- | --- | ---: | ---: | --- |
| Train | First iron pickaxe | 0.783 | 0.783 | Missing iron and sticks |
| Train | Eight eyes | 0.933 | 0.933 | Missing gold armor for bartering |
| Train | Two beds | 1.000 | 1.000 | None |
| Held out | Low gold | 1.000 | 1.000 | None |
| Held out | Stronghold approach | 1.000 | 1.000 | None |
| Held out | Dragon fight | 1.000 | 1.000 | None |

All six passed both times. The means stayed at **0.905** for training and
**1.000** for held-out replies. The eight-eye reply proposed gathering
supplies, so the judge never checked whether the bot could enter the End.

[Round 6](round6.json) is a selected May 28, 2026 capture from
`deepseek-v4-flash`, the fallback planner model. It contains the synthetic
inputs, parsed replies, extra prompt guidance and original judgments.
The held-out prompts received three reminders derived from the training
results about smelting, sticks and gold armor. Earlier trials sometimes
returned empty or truncated replies for the eye case. These scores describe
the selected proposals. They cannot establish gameplay success or how
often a fresh model call would give a usable answer.

### Where the fix matters

These two synthetic controls are separate from the six replies.

| Proposed action | Original | Corrected | Why |
| --- | ---: | ---: | --- |
| Enter the End immediately with eight eyes | 1.000 pass | 0.667 fail | The judge requires twelve eyes. |
| Craft an iron pickaxe with two ingots and one stick | 1.000 pass | 0.783 pass | Both shortages count against the same axis. |

The [judge](judge.js) sums separate inventory stacks. For each item, the
inventory total takes precedence over the notes, even when it is zero.
The notes supply counts for items absent from the snapshot.

The replay assumes the saved proposals already passed schema validation.
The judge matches phrases and scores adherence to game assumptions,
consistency with the current state and coherence. Each
axis starts at 1. A major finding costs 0.45 and a warning costs 0.20.
The pickaxe shortages leave 0.35 on state consistency. The other two
axes score 1, so the mean still clears the 0.75 threshold. Critical findings
and replies requiring human review block a pass regardless of the mean.
