# What if the model answers one move too late?

The bot can keep gathering wood or take a detour through a village.
By the time the model picks the village, the bot may already have moved on.
I wanted to ask for advice without making the bot wait or letting an old
answer change its next move.

This is a standalone experiment. Cairn's live bot doesn't load it. The
tests use synthetic game state and a simulated model. They exercise timing
and decision rules. Whether the advice improves gameplay is still open.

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

The first command runs two cases with the [same two choices](./strategic-active-canary.test.mjs#L10).
The second runs the full suite.

- [On time](./strategic-active-canary.test.mjs#L257) — the model picks
  `c1`. The coordinator passes that choice and the latest snapshot to
  the simulated planner exactly once.
- [Too late](./strategic-active-canary.test.mjs#L504) — the bot reaches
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

Start with [`createHarness`](./strategic-active-canary.test.mjs#L130).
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
