# Why did the bot abandon a good route?

The bot had found a way around an obstacle to pick up a log. Halfway
there, the log looked close enough to walk straight toward. That shortcut
left the bot pushing against the obstacle until time ran out.

I tried keeping the detour in charge until the bot picked up the tracked
log, confirmed arrival, or found a reason to stop following the route.

## Controlled Fabric runs, August 2026

| Run | What I saw |
| --- | --- |
| Before the change | The bot left an eight-cell detour at waypoint index 3. Collection timed out after 8.049 seconds with 19 logs. |
| With the change | The bot reached waypoint index 7 and collected the tracked log before confirming the endpoint. Inventory rose from 19 to 20. |
| Unsafe edge | The bot rejected the route and handed control to the 3D planner once. This run measured the handoff only. |

These were development runs. Three intermediate attempts exposed a
backward jump in waypoint tracking, a stop short of the endpoint and a
stall. The successful case shows one way to recover an item. It gives
no estimate of how often that works in a new world.

## Run the synthetic cases

From the repository root with JDK 21, run both commands. The compiler
reads the same route policies the Fabric client uses. No game or Gradle
installation is required.

```sh
javac --release 21 -d research/route-commitment/build -sourcepath fabric-client/src/main/java research/route-commitment/RouteCommitmentDemo.java
java -cp research/route-commitment/build com.mcbot.fabricclient.RouteCommitmentDemo
```

The [demo](RouteCommitmentDemo.java) uses a five-cell detour. The
[route check](../../fabric-client/src/main/java/com/mcbot/fabricclient/StrictSuppliedRouteExecutionPolicy.java)
rejects an off-route position. The
[pickup controller](../../fabric-client/src/main/java/com/mcbot/fabricclient/GatherTreeOwnedDropSideRouteCommitmentState.java)
tracks progress and allows a single handoff. The demo also checks the
four-second stall threshold and the 300 ms wait after a stable arrival.

Compare the last two lines. Both cases reach 20 logs at eight seconds.
Only the one with a matching pickup signal succeeds. The controller
checks that signal before it checks elapsed time, so the first poll after
eight seconds can also succeed if the controller is still active.

The demo supplies the signal and simulates the player's position. It
doesn't infer which item moved, run the 3D planner or replay the recorded
worlds.

## What to check before following a 3D route

The [recorded pickup tests](../../fabric-client/src/test/java/com/mcbot/fabricclient/Nav3DCollectCorpusTest.java)
answer a separate question. Can the planner find a reachable place to stand?
Even when the answer is yes, check the space the player moves through.

In a two-column synthetic world with solid blocks only at `(0,0,0)`,
`(1,-1,0)` and `(1,2,0)`, the original search allowed a drop from
`(0,1,0)` to `(1,0,0)`. Both endpoints have headroom, but the player's
head would hit the overhang on entry. [VoxelAStar](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.2.0/src/main/java/io/github/vasilisdragon/voxel/VoxelAStar.java)
now checks the whole fall and the extra head space needed to step back up.
The [regression tests](https://github.com/VasilisDragon/voxel-pathfinding/blob/v0.2.0/src/test/java/io/github/vasilisdragon/voxel/VoxelAStarTest.java)
cover both directions and a hazard above a deeper landing.
